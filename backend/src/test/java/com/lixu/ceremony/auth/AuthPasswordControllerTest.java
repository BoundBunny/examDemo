package com.lixu.ceremony.auth;

import com.lixu.ceremony.config.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(AuthController.class)
@Import({SecurityConfig.class, AuthFilter.class})
class AuthPasswordControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean AuthService auth;
    @MockitoBean JwtService jwt;
    @MockitoBean AccountAccess access;
    private final CurrentUser student = new CurrentUser("student-a", "tenant-a", "student", "Student", "STUDENT", "USER", null);

    @BeforeEach
    void setup() {
        when(jwt.parse("student-token")).thenReturn(student);
        when(access.active(any())).thenReturn(true);
    }

    @Test
    void authenticatedStudentCanOmitCurrentPassword() throws Exception {
        mvc.perform(post("/api/auth/change-password").header("Authorization", "Bearer student-token")
                .contentType(MediaType.APPLICATION_JSON).content("{\"newPassword\":\"Changed456!\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.ok").value(true));
        verify(auth).changePassword(student, null, "Changed456!");
    }

    @Test
    void subsequentChangeStillForwardsCurrentPassword() throws Exception {
        mvc.perform(post("/api/auth/change-password").header("Authorization", "Bearer student-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"Initial123!\",\"newPassword\":\"Changed456!\"}"))
            .andExpect(status().isOk());
        verify(auth).changePassword(student, "Initial123!", "Changed456!");
    }

    @Test
    void blankNewPasswordIsRejectedBeforeService() throws Exception {
        mvc.perform(post("/api/auth/change-password").header("Authorization", "Bearer student-token")
                .contentType(MediaType.APPLICATION_JSON).content("{\"newPassword\":\" \"}"))
            .andExpect(status().isBadRequest());
        verifyNoInteractions(auth);
    }

    @Test
    void anonymousPasswordChangeRemainsForbidden() throws Exception {
        mvc.perform(post("/api/auth/change-password").contentType(MediaType.APPLICATION_JSON)
                .content("{\"newPassword\":\"Changed456!\"}"))
            .andExpect(status().isUnauthorized());
        verifyNoInteractions(auth);
    }
}
