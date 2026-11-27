package com.lixu.ceremony.student;

import com.lixu.ceremony.auth.CurrentUser;
import com.lixu.ceremony.common.ApiException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class StudentServiceTest {
    private JdbcTemplate jdbc;
    private StudentService service;

    @BeforeEach void setup() {
        jdbc=mock(JdbcTemplate.class); service=new StudentService(jdbc);
        login("STUDENT");
        when(jdbc.queryForObject(anyString(),eq(Integer.class),eq("student-a"),eq("tenant-a"))).thenReturn(1);
    }

    private void login(String role) {
        CurrentUser user=new CurrentUser("student-a","tenant-a","student-a","甲",role,"USER",null);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user,null,List.of()));
    }

    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    @Test void readsOnlyAuthenticatedBindingAndWhitelistsOutput() {
        when(jdbc.queryForList(anyString(),eq("student-a"),eq("tenant-a"))).thenReturn(List.of(Map.of(
                "participant_id","p-a","event_id","event-a","name","甲","code","A001",
                "checked_in",1,"stage_status","WAITING","note","PRIVATE-ADMIN-NOTE")));
        var events=service.events();
        assertEquals(1,events.size());
        assertEquals("p-a",events.get(0).get("participantId"));
        assertEquals(true,events.get(0).get("checkedIn"));
        assertFalse(events.get(0).containsKey("note"));
        assertFalse(events.get(0).containsKey("checkedInByName"));
        verify(jdbc).queryForList(contains("sp.user_id=? AND sp.tenant_id=?"),eq("student-a"),eq("tenant-a"));
        verify(jdbc,never()).update(anyString(),any(Object[].class));
    }

    @Test void anotherStudentsEventIsInvisible() {
        when(jdbc.queryForList(anyString(),eq("student-a"),eq("tenant-a"),eq("other-event"))).thenReturn(List.of());
        ApiException error=assertThrows(ApiException.class,()->service.event("other-event"));
        assertEquals(404,error.status().value());
    }

    @Test void disabledStudentIsRejectedBeforeReadingBindings() {
        when(jdbc.queryForObject(anyString(),eq(Integer.class),eq("student-a"),eq("tenant-a"))).thenReturn(0);
        assertEquals(401,assertThrows(ApiException.class,()->service.events()).status().value());
        verify(jdbc,never()).queryForList(anyString(),eq("student-a"),eq("tenant-a"));
    }

    @Test void staffCannotUseStudentService() {
        login("EVENT_STAFF");
        assertEquals(403,assertThrows(ApiException.class,()->service.events()).status().value());
        verifyNoInteractions(jdbc);
    }

    @Test void mysqlLocalDateTimeIsRenderedAsUtcIso() {
        var start=java.time.LocalDateTime.of(2026,11,27,12,30);
        when(jdbc.queryForList(anyString(),eq("student-a"),eq("tenant-a"))).thenReturn(List.of(Map.of(
                "participant_id","p-a","event_id","event-a","starts_at",start,"checked_in_at",start)));
        var result=service.events().get(0);
        assertEquals(java.time.Instant.parse("2026-11-27T12:30:00Z"),java.time.Instant.parse((String)result.get("startsAt")));
        assertEquals(java.time.Instant.parse("2026-11-27T12:30:00Z"),java.time.Instant.parse((String)result.get("checkedInAt")));
    }
}
