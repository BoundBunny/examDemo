package com.lixu.ceremony.student;

import com.lixu.ceremony.auth.CurrentUser;
import com.lixu.ceremony.common.ApiException;
import com.lixu.ceremony.common.AuditService;
import com.lixu.ceremony.common.CommandService;
import com.lixu.ceremony.event.Authz;
import com.lixu.ceremony.participant.QrService;
import com.lixu.ceremony.realtime.OutboxService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class StudentAccountIssuanceTest {
    final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    final Authz authz = mock(Authz.class);
    final PasswordEncoder encoder = mock(PasswordEncoder.class);
    final QrService qr = mock(QrService.class);
    final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    final StudentAccountService service = new StudentAccountService(jdbc, authz,
        mock(CommandService.class), encoder, mock(AuditService.class), mock(OutboxService.class), qr, transactions);
    final Authz.EventInfo event = new Authz.EventInfo("event-a", "tenant-a", "Graduation", "GRAD",
        "DRAFT", "{}", 0, 0, 0, "Hall", null, null);

    @BeforeEach void setup() {
        var actor = new CurrentUser("admin-a", "tenant-a", "admin", "Admin", "TENANT_ADMIN", "USER", null);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(actor, null));
        when(authz.requireTenantAdmin("event-a")).thenReturn(event);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(encoder.encode(anyString())).thenReturn("password-hash");
        when(jdbc.queryForObject(contains("FROM sys_role"), eq(String.class))).thenReturn("student-role");
        when(jdbc.queryForObject(contains("FROM tenant"), eq(String.class), eq("tenant-a"))).thenReturn("demo");
    }

    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    void participant(String code) {
        when(jdbc.queryForList(contains("SELECT id,name,code FROM participant"), eq("tenant-a"), eq("event-a"), eq("p-a")))
            .thenReturn(List.of(Map.of("id", "p-a", "code", code, "name", "Student")));
        when(jdbc.queryForList(contains("SELECT p.id,p.code,p.name FROM participant"), eq("tenant-a"), eq("event-a")))
            .thenReturn(List.of(Map.of("id", "p-a", "code", code, "name", "Student")));
    }

    void insertedUsername(String username) {
        verify(jdbc).update(startsWith("INSERT INTO sys_user"), anyString(), eq("tenant-a"),
            eq("student-role"), eq(username), eq("password-hash"), eq("Student"));
        verify(qr).ensureActive(event, "p-a");
    }

    @ParameterizedTest @ValueSource(strings={"2212402040224", "00123456"})
    void newParticipantUsesCodeWithoutPrefixAndPreservesLeadingZeros(String code) {
        participant(code);
        var result = service.issueForNewParticipant(event, "p-a", "InitialPassword123!");
        assertEquals(code, result.get("username"));
        insertedUsername(code);
    }

    @ParameterizedTest @ValueSource(strings={"2212402040224", "00123456"})
    void bulkIssuanceReturnsAndStoresCodeWithoutPrefix(String code) {
        participant(code);
        var result = service.bulkIssue("event-a", List.of());
        assertEquals(1, result.get("created"));
        var accounts = (List<?>) result.get("accounts");
        assertEquals(code, ((Map<?, ?>) accounts.get(0)).get("username"));
        insertedUsername(code);
        verify(transactions).commit(any());
    }

    @Test void existingUsernameStillGetsUniqueSuffix() {
        participant("00123456");
        when(jdbc.queryForObject(contains("COUNT(*) FROM sys_user"), eq(Integer.class), eq("tenant-a"), eq("00123456")))
            .thenReturn(1);
        var result = service.issueForNewParticipant(event, "p-a", "InitialPassword123!");
        assertEquals("00123456-2", result.get("username"));
        insertedUsername("00123456-2");
    }

    void existingAccount() {
        when(jdbc.queryForList(contains("FROM student_participant sp"), eq("tenant-a"), eq("event-a"), eq("p-a")))
            .thenReturn(List.of(Map.of("id", "user-a", "username", "student-00123456",
                "status", 1, "must_change_password", 1, "tenant_code", "demo")));
    }

    @Test void bulkDoesNotRenameOrReissueExistingAccount() {
        participant("00123456");
        existingAccount();
        var result = service.bulkIssue("event-a", List.of());
        assertEquals(0, result.get("created"));
        assertEquals(1, result.get("skipped"));
        verifyNoInteractions(encoder, qr, transactions);
        assertEquals("student-00123456", service.status("event-a", "p-a").get("username"));
    }

    @Test void newParticipantIssuanceRejectsExistingAccount() {
        participant("00123456");
        existingAccount();
        assertEquals("STUDENT_ACCOUNT_EXISTS", assertThrows(ApiException.class,
            () -> service.issueForNewParticipant(event, "p-a", "InitialPassword123!")).code());
        verifyNoInteractions(encoder, qr, transactions);
    }
}
