package com.lixu.ceremony.event;

import com.lixu.ceremony.auth.CurrentUser;
import com.lixu.ceremony.common.ApiException;
import com.lixu.ceremony.common.AuditService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EventCreationTest {
    final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    final Authz authz = mock(Authz.class);
    final AuditService audit = mock(AuditService.class);
    final EventCreationService service = new EventCreationService(jdbc, authz, audit);

    @BeforeEach void authenticate() { login("TENANT_ADMIN", "tenant-a", "USER"); }
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }
    void login(String role, String tenant, String type) {
        var actor = new CurrentUser("admin-a", tenant, "admin", "Admin", role, type, null);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(actor, null));
    }
    EventCreationService.CreateRequest request(String code, String name, String venue, String start, String end) {
        return new EventCreationService.CreateRequest(code, name, venue,
            start == null ? null : OffsetDateTime.parse(start), end == null ? null : OffsetDateTime.parse(end));
    }
    void reject(EventCreationService.CreateRequest request, String code) {
        assertEquals(code, assertThrows(ApiException.class, () -> service.create(request)).code());
        verifyNoInteractions(jdbc, authz, audit);
    }

    @Test void createsWithinAuthenticatedTenantWithUtcDatesAndAudit() {
        var event = new Authz.EventInfo("created", "tenant-a", "Graduation", "GRAD-2027", "DRAFT", "{}", 0, 0, 0, "Hall", null, null);
        when(authz.requireTenantAdmin(anyString())).thenReturn(event);
        when(authz.eventView(event)).thenReturn(Map.of("id", "created", "status", "DRAFT"));
        var result = service.create(request(" GRAD-2027 ", " Graduation ", " Hall ", "2027-06-01T09:00:00+08:00", "2027-06-01T11:00:00+08:00"));
        assertEquals("DRAFT", result.get("status"));
        verify(jdbc).update(contains("INSERT INTO event"), anyString(), eq("tenant-a"), eq("GRAD-2027"),
            eq("Graduation"), eq("Hall"), eq(Timestamp.valueOf("2027-06-01 01:00:00")),
            eq(Timestamp.valueOf("2027-06-01 03:00:00")), eq("admin-a"), eq("admin-a"));
        verify(audit).success(eq(event), eq("EVENT_CREATE"), eq("EVENT"), anyString(), isNull(), eq("CREATED"), eq(Map.of("code", "GRAD-2027", "name", "Graduation")));
    }

    @Test void optionalFieldsMayBeEmptyAndSchemaDefaultsAreUsed() {
        service.create(request("A", "Activity", "  ", null, null));
        verify(jdbc).update(contains("created_by,updated_by)"), anyString(), eq("tenant-a"), eq("A"), eq("Activity"),
            isNull(), isNull(), isNull(), eq("admin-a"), eq("admin-a"));
    }

    @ParameterizedTest @ValueSource(strings={"PLATFORM_ADMIN", "EVENT_STAFF", "STUDENT", "DISPLAY"})
    void nonTenantAdminsCannotCreate(String role) {
        login(role, "tenant-a", "USER");
        reject(request("A", "Activity", null, null, null), "FORBIDDEN");
    }
    @Test void missingTenantIsForbidden() {
        login("TENANT_ADMIN", null, "USER");
        reject(request("A", "Activity", null, null, null), "FORBIDDEN");
    }
    @Test void displayTokenCannotCreateEvenWithAdminRole() {
        login("TENANT_ADMIN", "tenant-a", "DISPLAY");
        reject(request("A", "Activity", null, null, null), "FORBIDDEN");
    }
    @Test void unauthenticatedRequestsAreRejected() {
        SecurityContextHolder.clearContext();
        reject(request("A", "Activity", null, null, null), "UNAUTHORIZED");
    }
    @ParameterizedTest @ValueSource(strings={"", "a/b", "../admin", "a?b", "-code", "a b", "a%20b"})
    void invalidCodesCannotBecomeRoutes(String code) { reject(request(code, "Activity", null, null, null), "VALIDATION_ERROR"); }
    @Test void fieldsAreRequiredAndBounded() {
        reject(null, "VALIDATION_ERROR");
        reject(request("a".repeat(65), "Activity", null, null, null), "VALIDATION_ERROR");
        reject(request("A", " ", null, null, null), "VALIDATION_ERROR");
        reject(request("A", "n".repeat(129), null, null, null), "VALIDATION_ERROR");
        reject(request("A", "Activity", "v".repeat(256), null, null), "VALIDATION_ERROR");
    }
    @Test void endingBeforeStartIsRejectedByInstant() {
        reject(request("A", "Activity", null, "2027-06-01T09:00:00+08:00", "2027-06-01T00:00:00Z"), "VALIDATION_ERROR");
    }
    @Test void outOfDatabaseDateRangeIsRejected() {
        reject(request("A", "Activity", null, "0999-01-01T00:00:00Z", null), "VALIDATION_ERROR");
    }
    @Test void duplicateCodeProducesConflictWithoutWritingAudit() {
        when(jdbc.update(anyString(), any(Object[].class))).thenThrow(new DuplicateKeyException("uk_event_code"));
        assertEquals("EVENT_CODE_EXISTS", assertThrows(ApiException.class,
            () -> service.create(request("A", "Activity", null, null, null))).code());
        verifyNoInteractions(authz, audit);
    }
}
