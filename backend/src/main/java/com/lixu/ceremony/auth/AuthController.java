package com.lixu.ceremony.auth;

import com.lixu.ceremony.common.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private static final String RT_COOKIE = "lixu_rt";
    private static final String CSRF_COOKIE = "lixu_csrf";
    private final AuthService authService;

    public AuthController(AuthService authService) { this.authService = authService; }

    public record LoginRequest(@NotBlank String username, @NotBlank String password, String tenantCode) {}
    public record ChangePasswordRequest(@NotBlank String currentPassword, @NotBlank String newPassword) {}

    @PostMapping("/login")
    public ResponseEntity<Object> login(@Valid @RequestBody LoginRequest req, HttpServletRequest request, HttpServletResponse response) {
        AuthService.LoginResult result = authService.login(req.username(), req.password(), req.tenantCode(), clientIp(request), request.getHeader("User-Agent"));
        response.addHeader(HttpHeaders.SET_COOKIE, refreshCookie(result.refreshToken()).toString());
        response.addHeader(HttpHeaders.SET_COOKIE, csrfCookie(result.csrfToken()).toString());
        return ResponseEntity.ok(ApiResponse.data(result.body()));
    }

    @PostMapping("/student/login")
    public ResponseEntity<Object> studentLogin(@Valid @RequestBody LoginRequest req,
                                               HttpServletRequest request, HttpServletResponse response) {
        AuthService.LoginResult result = authService.loginStudent(req.username(), req.password(), req.tenantCode(),
                clientIp(request), request.getHeader("User-Agent"));
        response.addHeader(HttpHeaders.SET_COOKIE, refreshCookie(result.refreshToken()).toString());
        response.addHeader(HttpHeaders.SET_COOKIE, csrfCookie(result.csrfToken()).toString());
        return ResponseEntity.ok(ApiResponse.data(result.body()));
    }

    @PostMapping("/refresh")
    public ResponseEntity<Object> refresh(@CookieValue(value = RT_COOKIE, required = false) String refreshToken,
                                          @CookieValue(value = CSRF_COOKIE, required = false) String csrfCookie,
                                          @RequestHeader(value = "X-CSRF-Token", required = false) String csrfHeader,
                                          HttpServletRequest request, HttpServletResponse response) {
        if (csrfCookie == null || csrfHeader == null || !csrfCookie.equals(csrfHeader)) {
            throw com.lixu.ceremony.common.ApiException.forbidden("CSRF 校验失败");
        }
        com.lixu.ceremony.auth.AuthService.MapWithRefresh result = authService.refresh(refreshToken, clientIp(request), request.getHeader("User-Agent"));
        response.addHeader(HttpHeaders.SET_COOKIE, refreshCookie(result.refreshToken).toString());
        response.addHeader(HttpHeaders.SET_COOKIE, csrfCookie(result.csrfToken).toString());
        return ResponseEntity.ok(ApiResponse.data(result));
    }

    @PostMapping("/logout")
    public ResponseEntity<Object> logout(@CookieValue(value = RT_COOKIE, required = false) String refreshToken, HttpServletResponse response) {
        authService.logout(refreshToken);
        response.addHeader(HttpHeaders.SET_COOKIE, clearCookie(RT_COOKIE, "/api/auth").toString());
        response.addHeader(HttpHeaders.SET_COOKIE, clearCookie(CSRF_COOKIE, "/").toString());
        return ResponseEntity.ok(ApiResponse.data(Map.of("ok", true)));
    }

    @PostMapping("/change-password")
    public ResponseEntity<Object> changePassword(@Valid @RequestBody ChangePasswordRequest req, HttpServletResponse response) {
        authService.changePassword(SecurityUtils.current(), req.currentPassword(), req.newPassword());
        response.addHeader(HttpHeaders.SET_COOKIE, clearCookie(RT_COOKIE, "/api/auth").toString());
        response.addHeader(HttpHeaders.SET_COOKIE, clearCookie(CSRF_COOKIE, "/").toString());
        return ResponseEntity.ok(ApiResponse.data(Map.of("ok", true)));
    }

    @GetMapping("/me")
    public ResponseEntity<Object> me() {
        return ResponseEntity.ok(ApiResponse.data(authService.me(SecurityUtils.current())));
    }

    @GetMapping("/platform/tenants")
    public ResponseEntity<Object> platformTenants() {
        CurrentUser cu = SecurityUtils.current();
        if (!cu.platformAdmin()) throw com.lixu.ceremony.common.ApiException.forbidden("仅平台管理员可访问");
        return ResponseEntity.ok(ApiResponse.data(authService.platformTenants()));
    }

    private static String clientIp(HttpServletRequest req) {
        String xff = req.getHeader("X-Forwarded-For");
        return xff != null && !xff.isBlank() ? xff.split(",")[0].trim() : req.getRemoteAddr();
    }

    private static ResponseCookie refreshCookie(String value) {
        return ResponseCookie.from(RT_COOKIE, value).httpOnly(true).sameSite("Lax").path("/api/auth")
                .maxAge(Duration.ofDays(7)).secure(false).build();
    }
    private static ResponseCookie csrfCookie(String value) {
        return ResponseCookie.from(CSRF_COOKIE, value).httpOnly(false).sameSite("Lax").path("/")
                .maxAge(Duration.ofDays(7)).secure(false).build();
    }
    private static ResponseCookie clearCookie(String name, String path) {
        return ResponseCookie.from(name, "").httpOnly(true).sameSite("Lax").path(path).maxAge(Duration.ZERO).build();
    }
}
