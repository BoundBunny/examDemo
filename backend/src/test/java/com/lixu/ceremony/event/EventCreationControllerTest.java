package com.lixu.ceremony.event;

import com.lixu.ceremony.auth.AccountAccess;
import com.lixu.ceremony.auth.AuthFilter;
import com.lixu.ceremony.auth.CurrentUser;
import com.lixu.ceremony.auth.JwtService;
import com.lixu.ceremony.common.AuditService;
import com.lixu.ceremony.config.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(EventCreationController.class)
@Import({SecurityConfig.class, AuthFilter.class, EventCreationService.class})
class EventCreationControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean JwtService jwt;
    @MockitoBean AccountAccess access;
    @MockitoBean JdbcTemplate jdbc;
    @MockitoBean Authz authz;
    @MockitoBean AuditService audit;

    @BeforeEach void setup() {
        when(access.active(any())).thenReturn(true);
        for (String role : new String[]{"TENANT_ADMIN", "PLATFORM_ADMIN", "EVENT_STAFF", "STUDENT", "DISPLAY"}) {
            when(jwt.parse(role)).thenReturn(new CurrentUser("admin-a", "tenant-a", "admin", "Admin", role,
                role.equals("DISPLAY") ? "DISPLAY" : "USER", null));
        }
        var event = new Authz.EventInfo("created", "tenant-a", "Activity", "A", "DRAFT", "{}", 0, 0, 0, null, null, null);
        when(authz.requireTenantAdmin(anyString())).thenReturn(event);
        when(authz.eventView(event)).thenReturn(Map.of("id", "created", "tenantId", "tenant-a", "status", "DRAFT"));
    }
    @Test void returnsCreatedAndIgnoresForgedTenantAndStatus() throws Exception {
        mvc.perform(post("/api/events").header("Authorization", "Bearer TENANT_ADMIN").contentType("application/json")
            .content("{\"code\":\"A\",\"name\":\"Activity\",\"tenantId\":\"other-tenant\",\"status\":\"ONGOING\"}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.data.tenantId").value("tenant-a"))
            .andExpect(jsonPath("$.data.status").value("DRAFT"));
        verify(jdbc).update(anyString(), anyString(), eq("tenant-a"), eq("A"), eq("Activity"), isNull(), isNull(), isNull(), eq("admin-a"), eq("admin-a"));
    }
    @ParameterizedTest @ValueSource(strings={"PLATFORM_ADMIN", "EVENT_STAFF", "STUDENT", "DISPLAY"})
    void forbidsNonAdministrators(String role) throws Exception {
        mvc.perform(post("/api/events").header("Authorization", "Bearer " + role).contentType("application/json")
            .content("{\"code\":\"A\",\"name\":\"Activity\"}"))
            .andExpect(status().isForbidden());
        verifyNoInteractions(jdbc, authz, audit);
    }
    @Test void anonymousRequestsAreUnauthorized() throws Exception {
        mvc.perform(post("/api/events").contentType("application/json").content("{\"code\":\"A\",\"name\":\"Activity\"}"))
            .andExpect(status().isUnauthorized());
        verifyNoInteractions(jdbc, authz, audit);
    }
    @ParameterizedTest @ValueSource(strings={"{", "{\"code\":\"A\",\"name\":\"Activity\",\"startsAt\":\"invalid\"}", "{\"code\":\"A\",\"name\":\"Activity\",\"startsAt\":\"2027-06-01T09:00:00\"}"})
    void rejectsMalformedRequests(String body) throws Exception {
        mvc.perform(post("/api/events").header("Authorization", "Bearer TENANT_ADMIN").contentType("application/json").content(body))
            .andExpect(status().isBadRequest());
        verifyNoInteractions(jdbc, authz, audit);
    }
}
