package com.lixu.ceremony.student;

import com.lixu.ceremony.common.ApiResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Bulk student-account issuance directly from the participant roster. */
@RestController
@RequestMapping("/api/events/{eventId}")
public class StudentAccountBulkController {
    private final StudentAccountService accounts;

    public StudentAccountBulkController(StudentAccountService accounts) { this.accounts = accounts; }

    public record BulkIssueRequest(List<String> participantIds) {}

    @PostMapping("/participants/student-accounts/bulk")
    public ResponseEntity<Object> bulkIssue(@PathVariable String eventId,
                                            @RequestBody(required = false) BulkIssueRequest request) {
        List<String> ids = request == null || request.participantIds() == null ? List.of() : request.participantIds();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.data(accounts.bulkIssue(eventId, ids)));
    }
}
