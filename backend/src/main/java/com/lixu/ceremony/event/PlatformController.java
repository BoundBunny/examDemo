package com.lixu.ceremony.event;

import com.lixu.ceremony.auth.AuthService;
import com.lixu.ceremony.auth.SecurityUtils;
import com.lixu.ceremony.common.ApiException;
import com.lixu.ceremony.common.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/platform")
public class PlatformController {
    private final AuthService authService;

    public PlatformController(AuthService authService) { this.authService = authService; }

    @GetMapping("/tenants")
    public ResponseEntity<Object> tenants() {
        if (!SecurityUtils.current().platformAdmin()) throw ApiException.forbidden("仅平台管理员可访问");
        return ResponseEntity.ok(ApiResponse.data(authService.platformTenants()));
    }
}
