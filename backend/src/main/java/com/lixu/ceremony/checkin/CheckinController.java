package com.lixu.ceremony.checkin;

import com.lixu.ceremony.common.ApiResponse;
import com.lixu.ceremony.common.CommandService;
import com.lixu.ceremony.event.Authz;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/events/{eventId}")
public class CheckinController {
    private static final Set<String> SCAN_ROLES = Set.of("ENTRY_STAFF", "QUEUE_STAFF", "STAGE_STAFF", "TENANT_ADMIN");
    private final Authz authz;
    private final CheckinService checkin;
    private final JdbcTemplate jdbc;

    public CheckinController(Authz authz, CheckinService checkin, JdbcTemplate jdbc) {
        this.authz = authz; this.checkin = checkin; this.jdbc = jdbc;
    }

    @PostMapping("/scan/lookup")
    public Map<String, Object> lookup(@PathVariable String eventId, @RequestBody Map<String, Object> body) {
        Authz.EventInfo e = authz.requireAnyEventRole(eventId, SCAN_ROLES);
        String token = body.get("token") == null ? null : String.valueOf(body.get("token"));
        String code = body.get("code") == null ? null : String.valueOf(body.get("code"));
        return ApiResponse.data(checkin.lookup(e, token, code));
    }

    @PostMapping("/scan/checkin")
    public ResponseEntity<Object> checkin(@PathVariable String eventId,
                                          @RequestHeader(value = "Idempotency-Key", required = false) String idemKey,
                                          @RequestBody Map<String, Object> body) {
        Authz.EventInfo e = authz.requireAnyEventRole(eventId, Set.of("ENTRY_STAFF", "TENANT_ADMIN"));
        String method = body.get("method") == null ? null : String.valueOf(body.get("method"));
        String token = body.get("token") == null ? null : String.valueOf(body.get("token"));
        String code = body.get("code") == null ? null : String.valueOf(body.get("code"));
        String requestId = body.get("requestId") == null ? null : String.valueOf(body.get("requestId"));
        CommandService.Outcome outcome = checkin.checkin(e, idemKey, token, code, method, requestId);
        return ResponseEntity.status(outcome.httpStatus()).body(outcome.body());
    }

    @GetMapping("/checkin/records")
    public Map<String, Object> records(@PathVariable String eventId,
                                       @RequestParam(defaultValue = "20") int limit) {
        Authz.EventInfo e = authz.requireAnyEventRole(eventId, SCAN_ROLES);
        int size = Math.max(1, Math.min(limit, 100));
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT c.id,c.checked_in_at,c.method,p.id AS participant_id,p.code,p.name,p.college,
                   u.display_name AS operator_name
            FROM checkin_record c
            JOIN participant p ON p.tenant_id=c.tenant_id AND p.event_id=c.event_id AND p.id=c.participant_id
            LEFT JOIN sys_user u ON u.id=c.checked_in_by
            WHERE c.tenant_id=? AND c.event_id=? AND c.status='VALID'
            ORDER BY c.checked_in_at DESC LIMIT ?
            """, e.tenantId(), e.id(), size);
        return ApiResponse.data(Map.of("items", rows));
    }
}
