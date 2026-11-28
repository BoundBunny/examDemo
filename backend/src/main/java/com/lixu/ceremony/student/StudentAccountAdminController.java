package com.lixu.ceremony.student;

import com.lixu.ceremony.common.ApiResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Tenant-admin student account directory and lifecycle controls. */
@RestController
@RequestMapping("/api/events/{eventId}/student-accounts")
public class StudentAccountAdminController {
    private final StudentAccountService accounts;

    public StudentAccountAdminController(StudentAccountService accounts) { this.accounts = accounts; }

    public record ResetRequest(String password) {}

    @GetMapping
    public ResponseEntity<Object> list(@PathVariable String eventId,
                                       @RequestParam(defaultValue = "") String search,
                                       @RequestParam(defaultValue = "1") int page,
                                       @RequestParam(defaultValue = "20") int pageSize) {
        return ResponseEntity.ok(ApiResponse.data(accounts.list(eventId, search, page, pageSize)));
    }

    @PostMapping("/{participantId}/reset-password")
    public ResponseEntity<Object> reset(@PathVariable String eventId, @PathVariable String participantId,
                                        @RequestBody(required = false) ResetRequest request) {
        String password = request == null ? null : request.password();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.data(accounts.resetPassword(eventId, participantId, password)));
    }

    @PostMapping("/{participantId}/disable")
    public ResponseEntity<Object> disable(@PathVariable String eventId, @PathVariable String participantId) {
        return ResponseEntity.ok(ApiResponse.data(accounts.setStatus(eventId, participantId, false)));
    }

    @PostMapping("/{participantId}/enable")
    public ResponseEntity<Object> enable(@PathVariable String eventId, @PathVariable String participantId) {
        return ResponseEntity.ok(ApiResponse.data(accounts.setStatus(eventId, participantId, true)));
    }
}
