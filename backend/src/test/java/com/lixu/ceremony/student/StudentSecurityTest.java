package com.lixu.ceremony.student;

import com.lixu.ceremony.auth.AuthFilter;
import com.lixu.ceremony.auth.AccountAccess;
import com.lixu.ceremony.auth.CurrentUser;
import com.lixu.ceremony.auth.JwtService;
import com.lixu.ceremony.config.SecurityConfig;
import com.lixu.ceremony.event.Authz;
import com.lixu.ceremony.participant.QrService;
import com.lixu.ceremony.common.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers={StudentController.class,StudentAccountController.class})
@Import({SecurityConfig.class,AuthFilter.class})
class StudentSecurityTest {
    @Autowired MockMvc mvc;
    @MockitoBean JwtService jwt;
    @MockitoBean AccountAccess accountAccess;
    @MockitoBean StudentService students;
    @MockitoBean StudentAccountService accounts;
    @MockitoBean Authz authz;
    @MockitoBean QrService qr;

    @BeforeEach void setup() {
        when(accountAccess.active(any())).thenReturn(true);
        when(jwt.parse("student-token")).thenReturn(new CurrentUser("s-a","t-a","student","甲","STUDENT","USER",null));
        when(jwt.parse("staff-token")).thenReturn(new CurrentUser("staff","t-a","staff","乙","EVENT_STAFF","USER",null));
    }

    @Test void ownReadUsesStudentEndpointWithNoStore() throws Exception {
        when(students.events()).thenReturn(List.of(Map.of("participantId","p-a")));
        mvc.perform(get("/api/student/events").header("Authorization","Bearer student-token"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.data[0].participantId").value("p-a"));
    }

    @Test void anonymousCannotReadStudentData() throws Exception {
        mvc.perform(get("/api/student/events")).andExpect(status().isUnauthorized());
        verifyNoInteractions(students);
    }

    @Test void staffCannotReadStudentEndpoints() throws Exception {
        mvc.perform(get("/api/student/events").header("Authorization","Bearer staff-token")).andExpect(status().isForbidden());
        verifyNoInteractions(students);
    }

    @Test void studentCannotReadAdminOrEventWideData() throws Exception {
        for(String path:List.of("/api/events/e/participants","/api/events/e/stage/current","/api/events/e/audit","/api/events/e/participants/p/qrcode.png","/ws")) {
            mvc.perform(get(path).header("Authorization","Bearer student-token")).andExpect(status().isForbidden());
        }
    }

    @Test void studentCannotMutateOrRequestRescan() throws Exception {
        for(String path:List.of("/api/student/events/e","/api/events/e/scan/checkin","/api/events/e/stage/queue",
                "/api/events/e/stage/call-next","/api/events/e/participants/p/rescan-requests","/api/events/e/participants/p/student-account")) {
            mvc.perform(post(path).header("Authorization","Bearer student-token").contentType("application/json").content("{}"))
                    .andExpect(status().isForbidden());
        }
    }

    @Test void unownedQrIsRejectedBeforeAnyCredentialAccess() throws Exception {
        when(students.ownedRow("other-event")).thenThrow(ApiException.notFound("未找到您在该活动中的档案"));
        mvc.perform(get("/api/student/events/other-event/qrcode.png").header("Authorization","Bearer student-token"))
                .andExpect(status().isNotFound());
        verifyNoInteractions(qr,authz);
    }
}
