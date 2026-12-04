package com.lixu.ceremony.auth;

import com.lixu.ceremony.common.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.sql.ResultSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AuthPasswordChangeTest {
    private static final String INITIAL = "Initial123!";
    private static final String NEXT = "Changed456!";
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final AuthService service = new AuthService(jdbc, encoder, mock(JwtService.class), 604800);
    private final CurrentUser student = user("STUDENT");
    private final AtomicReference<String> hash = new AtomicReference<>();
    private final AtomicBoolean initial = new AtomicBoolean(true);
    private String persistedRole = "STUDENT";

    private static CurrentUser user(String role) {
        return new CurrentUser("student-a", "tenant-a", "student", "Student", role, "USER", null);
    }

    @BeforeEach
    void setup() {
        hash.set(encoder.encode(INITIAL));
        when(jdbc.queryForObject(anyString(), org.mockito.ArgumentMatchers.<RowMapper<Object>>any(), eq("student-a")))
            .thenAnswer(invocation -> {
                assertTrue(invocation.<String>getArgument(0).contains("FOR UPDATE"));
                ResultSet rs = mock(ResultSet.class);
                when(rs.getString("password_hash")).thenReturn(hash.get());
                when(rs.getBoolean("must_change_password")).thenReturn(initial.get());
                when(rs.getString("role_code")).thenReturn(persistedRole);
                return invocation.<RowMapper<?>>getArgument(1).mapRow(rs, 0);
            });
        when(jdbc.update(startsWith("UPDATE sys_user SET password_hash="), anyString(), eq("student-a")))
            .thenAnswer(invocation -> {
                hash.set(invocation.getArgument(1));
                initial.set(false);
                return 1;
            });
    }

    private void rejected(CurrentUser principal, String current, String next, String code) {
        ApiException ex = assertThrows(ApiException.class, () -> service.changePassword(principal, current, next));
        assertEquals(code, ex.code());
        verify(jdbc, never()).update(startsWith("UPDATE sys_user SET password_hash="), anyString(), anyString());
        verify(jdbc, never()).update(startsWith("UPDATE sys_refresh_token"), anyString());
    }

    @Test
    void initialStudentCanSetPasswordWithoutCurrentPassword() {
        service.changePassword(student, null, NEXT);
        assertTrue(encoder.matches(NEXT, hash.get()));
        assertFalse(initial.get());
        verify(jdbc).update(contains("must_change_password=0"), anyString(), eq("student-a"));
        verify(jdbc).update(startsWith("UPDATE sys_refresh_token"), eq("student-a"));
    }

    @Test
    void initialPasswordCannotBeReusedWhenCurrentPasswordIsOmitted() {
        rejected(student, null, INITIAL, "VALIDATION_ERROR");
    }

    @Test
    void changedStudentMustSupplyCurrentPassword() {
        initial.set(false);
        rejected(student, null, NEXT, "INVALID_CURRENT_PASSWORD");
    }

    @Test
    void changedStudentCannotSupplyBlankCurrentPassword() {
        initial.set(false);
        rejected(student, " ", NEXT, "INVALID_CURRENT_PASSWORD");
    }

    @Test
    void changedStudentCannotSupplyWrongCurrentPassword() {
        initial.set(false);
        rejected(student, "Incorrect123!", NEXT, "INVALID_CURRENT_PASSWORD");
    }

    @Test
    void subsequentChangeAcceptsCorrectCurrentPassword() {
        initial.set(false);
        service.changePassword(student, INITIAL, NEXT);
        assertTrue(encoder.matches(NEXT, hash.get()));
    }

    @Test
    void administratorCannotSkipVerificationEvenWithInitialFlag() {
        persistedRole = "TENANT_ADMIN";
        rejected(user("TENANT_ADMIN"), null, NEXT, "INVALID_CURRENT_PASSWORD");
    }

    @Test
    void studentTokenDoesNotOverridePersistedRole() {
        persistedRole = "TENANT_ADMIN";
        rejected(student, null, NEXT, "INVALID_CURRENT_PASSWORD");
    }

    @Test
    void firstChangeExemptionCannotBeUsedTwice() {
        service.changePassword(student, null, NEXT);
        ApiException ex = assertThrows(ApiException.class, () -> service.changePassword(student, null, "Another789!"));
        assertEquals("INVALID_CURRENT_PASSWORD", ex.code());
        assertTrue(encoder.matches(NEXT, hash.get()));
        verify(jdbc, times(1)).update(startsWith("UPDATE sys_user SET password_hash="), anyString(), anyString());
    }

    @Test
    void deletedOrDisabledAccountIsRejected() {
        when(jdbc.queryForObject(anyString(), org.mockito.ArgumentMatchers.<RowMapper<Object>>any(), eq("student-a")))
            .thenThrow(new EmptyResultDataAccessException(1));
        ApiException ex = assertThrows(ApiException.class, () -> service.changePassword(student, null, NEXT));
        assertEquals(401, ex.status().value());
    }

    @Test
    void newPasswordBoundsRemainEnforced() {
        rejected(student, null, "short", "VALIDATION_ERROR");
        rejected(student, null, "a".repeat(73), "VALIDATION_ERROR");
        rejected(student, null, "密".repeat(25), "VALIDATION_ERROR");
    }
}
