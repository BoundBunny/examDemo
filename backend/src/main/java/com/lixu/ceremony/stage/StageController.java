package com.lixu.ceremony.stage;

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
public class StageController {
    private static final Set<String> READ = Set.of("STAGE_STAFF", "QUEUE_STAFF", "TENANT_ADMIN", "DISPLAY");
    private final Authz authz;
    private final StageService stage;
    private final JdbcTemplate jdbc;

    public StageController(Authz authz, StageService stage, JdbcTemplate jdbc) {
        this.authz = authz; this.stage = stage; this.jdbc = jdbc;
    }

    @GetMapping("/stage/state")
    public Map<String, Object> state(@PathVariable String eventId) {
        Authz.EventInfo e = authz.requireAnyEventRole(eventId, READ);
        return ApiResponse.data(stage.snapshot(e));
    }

    /** Read-only display snapshot; event membership or an event-bound DISPLAY token is required. */
    @GetMapping("/stage/current")
    public Map<String, Object> current(@PathVariable String eventId) {
        Authz.EventInfo e = authz.requireAnyEventRole(eventId, Set.of("ENTRY_STAFF","QUEUE_STAFF","STAGE_STAFF","TENANT_ADMIN","DISPLAY"));
        return ApiResponse.data(stage.snapshot(e));
    }

    @GetMapping("/stage/queue")
    public Map<String, Object> queue(@PathVariable String eventId) {
        Authz.EventInfo e = authz.requireAnyEventRole(eventId, READ);
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT q.id,q.participant_id,q.queue_position,q.queued_at,p.name,p.code,p.college,p.program
            FROM stage_queue q JOIN participant p
              ON p.tenant_id=q.tenant_id AND p.event_id=q.event_id AND p.id=q.participant_id
            WHERE q.tenant_id=? AND q.event_id=? AND q.status='WAITING' AND q.deleted=0
            ORDER BY q.queue_position ASC, q.id ASC
            """, e.tenantId(), e.id());
        return ApiResponse.data(Map.of("items", rows));
    }

    @PostMapping("/stage/queue")
    public ResponseEntity<Object> enqueue(@PathVariable String eventId,
                                          @RequestHeader(value = "Idempotency-Key", required = false) String idem,
                                          @RequestBody Map<String, Object> body) {
        Authz.EventInfo e = authz.requireAnyEventRole(eventId, Set.of("QUEUE_STAFF", "ENTRY_STAFF", "TENANT_ADMIN"));
        String token = body.get("token") == null ? null : String.valueOf(body.get("token"));
        String code = body.get("code") == null ? null : String.valueOf(body.get("code"));
        String requestId = body.get("requestId") == null ? null : String.valueOf(body.get("requestId"));
        CommandService.Outcome o = stage.enqueue(e, idem, token, code, requestId);
        return ResponseEntity.status(o.httpStatus()).body(o.body());
    }

    @GetMapping("/stage/skipped")
    public Map<String,Object> skipped(@PathVariable String eventId) {
        var event=authz.requireAnyEventRole(eventId,READ);
        return ApiResponse.data(jdbc.query("""
            SELECT q.id,q.participant_id,p.name,p.code FROM stage_queue q JOIN participant p
              ON p.id=q.participant_id AND p.tenant_id=q.tenant_id AND p.event_id=q.event_id
            WHERE q.tenant_id=? AND q.event_id=? AND q.status='SKIPPED' AND q.deleted=0
            ORDER BY q.skipped_at DESC LIMIT 200
            """,(rs,i)->Map.of("queueItemId",rs.getString("id"),"participantId",rs.getString("participant_id"),
                "name",rs.getString("name"),"code",rs.getString("code"),"status","SKIPPED"),event.tenantId(),event.id()));
    }

    @PostMapping("/stage/call-next")
    public ResponseEntity<Object> callNext(@PathVariable String eventId,
                                           @RequestHeader(value = "Idempotency-Key", required = false) String idem) {
        Authz.EventInfo e = authz.requireAnyEventRole(eventId, Set.of("STAGE_STAFF", "TENANT_ADMIN"));
        CommandService.Outcome o = stage.callNext(e, idem);
        return ResponseEntity.status(o.httpStatus()).body(o.body());
    }

    @PostMapping("/stage/{queueItemId}/complete")
    public ResponseEntity<Object> complete(@PathVariable String eventId, @PathVariable String queueItemId,
                                           @RequestHeader(value = "Idempotency-Key", required = false) String idem) {
        Authz.EventInfo e = authz.requireAnyEventRole(eventId, Set.of("STAGE_STAFF", "TENANT_ADMIN"));
        CommandService.Outcome o = stage.complete(e, idem, queueItemId);
        return ResponseEntity.status(o.httpStatus()).body(o.body());
    }

    @PostMapping("/stage/{queueItemId}/skip")
    public ResponseEntity<Object> skip(@PathVariable String eventId, @PathVariable String queueItemId,
                                       @RequestHeader(value = "Idempotency-Key", required = false) String idem) {
        Authz.EventInfo e = authz.requireAnyEventRole(eventId, Set.of("QUEUE_STAFF", "STAGE_STAFF", "TENANT_ADMIN"));
        CommandService.Outcome o = stage.skip(e, idem, queueItemId);
        return ResponseEntity.status(o.httpStatus()).body(o.body());
    }

    @PostMapping("/stage/{queueItemId}/cancel")
    public ResponseEntity<Object> cancel(@PathVariable String eventId, @PathVariable String queueItemId,
                                        @RequestHeader(value="Idempotency-Key",required=false) String key) {
        var event=authz.requireAnyEventRole(eventId,Set.of("STAGE_STAFF","TENANT_ADMIN"));
        var outcome=stage.cancelCurrent(event,key,queueItemId);
        return ResponseEntity.status(outcome.httpStatus()).body(outcome.body());
    }

    @PostMapping("/stage/{queueItemId}/resume")
    public ResponseEntity<Object> resume(@PathVariable String eventId, @PathVariable String queueItemId,
                                         @RequestHeader(value = "Idempotency-Key", required = false) String idem) {
        Authz.EventInfo e = authz.requireAnyEventRole(eventId, Set.of("QUEUE_STAFF", "STAGE_STAFF", "TENANT_ADMIN"));
        CommandService.Outcome o = stage.resume(e, idem, queueItemId);
        return ResponseEntity.status(o.httpStatus()).body(o.body());
    }

    @PostMapping("/stage/{queueItemId}/move")
    public ResponseEntity<Object> move(@PathVariable String eventId, @PathVariable String queueItemId,
                                       @RequestHeader(value = "Idempotency-Key", required = false) String idem,
                                       @RequestBody Map<String, Object> body) {
        Authz.EventInfo e = authz.requireAnyEventRole(eventId, Set.of("QUEUE_STAFF", "STAGE_STAFF", "TENANT_ADMIN"));
        String direction = body.get("direction") == null ? null : String.valueOf(body.get("direction"));
        CommandService.Outcome o = stage.move(e, idem, queueItemId, direction);
        return ResponseEntity.status(o.httpStatus()).body(o.body());
    }

    @PostMapping("/stage/{queueItemId}/dequeue")
    public ResponseEntity<Object> dequeue(@PathVariable String eventId, @PathVariable String queueItemId,
                                          @RequestHeader(value = "Idempotency-Key", required = false) String idem) {
        Authz.EventInfo e = authz.requireAnyEventRole(eventId, Set.of("QUEUE_STAFF", "TENANT_ADMIN"));
        CommandService.Outcome o = stage.dequeue(e, idem, queueItemId);
        return ResponseEntity.status(o.httpStatus()).body(o.body());
    }
}
