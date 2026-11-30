package com.lixu.ceremony.event;

import com.lixu.ceremony.auth.AuthService;
import com.lixu.ceremony.common.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/platform")
public class PlatformController {
    private final AuthService authService;
    private final PlatformService platform;

    public PlatformController(AuthService authService, PlatformService platform) {
        this.authService = authService;
        this.platform = platform;
    }

    @GetMapping("/tenants")
    public ResponseEntity<Object> tenants() {
        return ResponseEntity.ok(ApiResponse.data(authService.platformTenants()));
    }

    @PostMapping("/tenants")
    public ResponseEntity<Object> createTenant(@RequestBody Map<String, Object> body) {
        return ResponseEntity.status(201).body(ApiResponse.data(platform.createTenant(body)));
    }

    @GetMapping("/tenants/{tenantId}/admins")
    public ResponseEntity<Object> tenantAdmins(@PathVariable String tenantId) {
        return ResponseEntity.ok(ApiResponse.data(platform.tenantAdmins(tenantId)));
    }

    @PostMapping("/tenants/{tenantId}/admins")
    public ResponseEntity<Object> createTenantAdmin(@PathVariable String tenantId, @RequestBody Map<String, Object> body) {
        return ResponseEntity.status(201).body(ApiResponse.data(platform.createTenantAdmin(tenantId, body)));
    }

    @PostMapping("/tenants/{tenantId}/admins/{userId}/reset-password")
    public ResponseEntity<Object> resetTenantAdminPassword(@PathVariable String tenantId,
                                                           @PathVariable String userId) {
        return ResponseEntity.ok(ApiResponse.data(platform.resetTenantAdminPassword(tenantId, userId)));
    }

    @DeleteMapping("/tenants/{tenantId}")
    public ResponseEntity<Object> deleteTenant(@PathVariable String tenantId) {
        return ResponseEntity.ok(ApiResponse.data(platform.deleteTenant(tenantId)));
    }

    @GetMapping("/audit")
    public ResponseEntity<Object> audit(@RequestParam(defaultValue = "100") int limit) {
        return ResponseEntity.ok(ApiResponse.data(platform.audit(limit)));
    }

    @GetMapping("/overview")
    public ResponseEntity<Object> overview() {
        return ResponseEntity.ok(ApiResponse.data(platform.overview()));
    }

    @GetMapping("/accounts")
    public ResponseEntity<Object> accounts() {
        return ResponseEntity.ok(ApiResponse.data(platform.platformAccounts()));
    }

    @PostMapping("/accounts")
    public ResponseEntity<Object> createAccount(@RequestBody Map<String, Object> body) {
        return ResponseEntity.status(201).body(ApiResponse.data(platform.createPlatformAccount(body)));
    }
}
