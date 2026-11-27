package com.lixu.ceremony.student;

import com.lixu.ceremony.common.ApiResponse;
import com.lixu.ceremony.common.CommandService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/events/{eventId}/participants/{participantId}/student-account")
public class StudentAccountController {
    private final StudentAccountService accounts;

    public StudentAccountController(StudentAccountService accounts) { this.accounts=accounts; }

    public record IssueRequest(@NotBlank @Pattern(regexp="[A-Za-z0-9_.@-]{3,64}") String username,
                               @NotBlank @Size(min=12,max=64) String password) {
        @Override public String toString() { return "IssueRequest[username="+username+",password=<redacted>]"; }
    }

    @GetMapping
    public ResponseEntity<Object> status(@PathVariable String eventId,@PathVariable String participantId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.data(accounts.status(eventId,participantId)));
    }

    @PostMapping
    public ResponseEntity<Object> issue(@PathVariable String eventId,@PathVariable String participantId,
            @Valid @RequestBody IssueRequest request,@RequestHeader(value="Idempotency-Key",required=false) String key) {
        CommandService.Outcome result=accounts.issue(eventId,participantId,request.username(),request.password(),key);
        return ResponseEntity.status(result.httpStatus()).cacheControl(CacheControl.noStore()).body(result.body());
    }
}
