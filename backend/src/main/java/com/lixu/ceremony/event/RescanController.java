package com.lixu.ceremony.event;

import com.lixu.ceremony.auth.SecurityUtils;
import com.lixu.ceremony.common.ApiException;
import com.lixu.ceremony.common.ApiResponse;
import com.lixu.ceremony.common.Crypto;
import com.lixu.ceremony.common.Times;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/events/{eventId}")
public class RescanController {
    private static final Set<String> READ = Set.of("ENTRY_STAFF", "QUEUE_STAFF", "STAGE_STAFF", "TENANT_ADMIN");
    private final Authz authz;
    private final JdbcTemplate jdbc;

    public RescanController(Authz authz, JdbcTemplate jdbc) {
        this.authz = authz;
        this.jdbc = jdbc;
    }

    public record CreateRequest(String scope, String reason) {}

    @GetMapping("/rescan-requests")
    public Map<String, Object> list(@PathVariable String eventId,
                                    @RequestParam(required = false) String status) {
        Authz.EventInfo e = authz.requireAnyEventRole(eventId, READ);
        StringBuilder sql = new StringBuilder("""
            SELECT r.*, p.name AS participant_name, p.code AS participant_code
            FROM scan_reentry_request r
            JOIN participant p ON p.tenant_id=r.tenant_id AND p.event_id=r.event_id AND p.id=r.participant_id
            WHERE r.tenant_id=? AND r.event_id=?
            """);
        List<Object> args = new ArrayList<>(List.of(e.tenantId(), e.id()));
        if (status != null && !status.isBlank()) {
            sql.append(" AND r.status=?");
            args.add(status);
        }
        sql.append(" ORDER BY r.created_at DESC LIMIT 200");
        List<Map<String, Object>> rows = jdbc.queryForList(sql.toString(), args.toArray());
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : rows) out.add(view(r));
        return ApiResponse.data(out);
    }

    @PostMapping("/participants/{participantId}/rescan-requests")
    public Map<String, Object> create(@PathVariable String eventId, @PathVariable String participantId,
                                      @RequestBody CreateRequest req) {
        Authz.EventInfo e = authz.requireAnyEventRole(eventId,
            Set.of("ENTRY_STAFF", "QUEUE_STAFF", "STAGE_STAFF", "TENANT_ADMIN"));
        if (req.scope() == null || req.scope().isBlank()) {
            throw ApiException.badRequest("VALIDATION_ERROR", "scope 必填");
        }
        String scope = "STAGE".equalsIgnoreCase(req.scope()) || "STAGE_QUEUE".equalsIgnoreCase(req.scope())
            ? "STAGE_QUEUE" : "CHECKIN";
        List<Map<String, Object>> ps = jdbc.queryForList("""
            SELECT id,checkin_round,stage_round FROM participant
            WHERE tenant_id=? AND event_id=? AND id=? AND deleted=0
            """, e.tenantId(), e.id(), participantId);
        if (ps.isEmpty()) throw ApiException.notFound("PARTICIPANT_NOT_FOUND", "找不到该参与者");
        Map<String, Object> p = ps.get(0);
        String id = Crypto.uuid7();
        Timestamp now = Timestamp.valueOf(Times.now());
        Timestamp expires = Timestamp.valueOf(Times.now().plusMinutes(15));
        try {
            jdbc.update("""
                INSERT INTO scan_reentry_request(id,tenant_id,event_id,participant_id,scope,status,request_reason,
                  base_checkin_round,base_stage_round,requested_by,expires_at)
                VALUES(?,?,?,?,?, 'PENDING', ?,?,?,?,?)
                """, id, e.tenantId(), e.id(), participantId, scope, req.reason(),
                ((Number) p.get("checkin_round")).intValue(), ((Number) p.get("stage_round")).intValue(),
                SecurityUtils.current().id(), expires);
        } catch (DuplicateKeyException ex) {
            throw ApiException.conflict("OPEN_REQUEST_EXISTS", "该参与者已有待处理的同类重扫申请");
        }
        return ApiResponse.data(load(e, id));
    }

    @PostMapping("/rescan-requests/{requestId}/approve")
    public Map<String, Object> approve(@PathVariable String eventId, @PathVariable String requestId) {
        Authz.EventInfo e = authz.requireTenantAdmin(eventId);
        Timestamp now = Timestamp.valueOf(Times.now());
        int changed = jdbc.update("""
            UPDATE scan_reentry_request
            SET status='APPROVED', approved_by=?, approved_at=?, decided_by=?, decided_at=?, expires_at=?
            WHERE tenant_id=? AND event_id=? AND id=? AND status='PENDING'
            """, SecurityUtils.current().id(), now, SecurityUtils.current().id(), now,
            Timestamp.valueOf(Times.now().plusMinutes(15)), e.tenantId(), e.id(), requestId);
        if (changed == 0) throw ApiException.conflict("NOT_PENDING", "只能审批待处理的重扫申请");
        return ApiResponse.data(load(e, requestId));
    }

    @PostMapping("/rescan-requests/{requestId}/reject")
    public Map<String, Object> reject(@PathVariable String eventId, @PathVariable String requestId) {
        Authz.EventInfo e = authz.requireTenantAdmin(eventId);
        Timestamp now = Timestamp.valueOf(Times.now());
        int changed = jdbc.update("""
            UPDATE scan_reentry_request
            SET status='REJECTED', decided_by=?, decided_at=?
            WHERE tenant_id=? AND event_id=? AND id=? AND status='PENDING'
            """, SecurityUtils.current().id(), now, e.tenantId(), e.id(), requestId);
        if (changed == 0) throw ApiException.conflict("NOT_PENDING", "只能驳回待处理的重扫申请");
        return ApiResponse.data(load(e, requestId));
    }

    @PostMapping("/rescan-requests/{requestId}/revoke")
    public Map<String, Object> revoke(@PathVariable String eventId, @PathVariable String requestId) {
        Authz.EventInfo e = authz.requireTenantAdmin(eventId);
        Timestamp now = Timestamp.valueOf(Times.now());
        int changed = jdbc.update("""
            UPDATE scan_reentry_request
            SET status='REVOKED', decided_by=?, decided_at=?
            WHERE tenant_id=? AND event_id=? AND id=? AND status='APPROVED'
            """, SecurityUtils.current().id(), now, e.tenantId(), e.id(), requestId);
        if (changed == 0) throw ApiException.conflict("NOT_APPROVED", "只能撤销已批准的重扫申请");
        return ApiResponse.data(load(e, requestId));
    }

    private Map<String, Object> load(Authz.EventInfo e, String requestId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT r.*, p.name AS participant_name, p.code AS participant_code
            FROM scan_reentry_request r
            JOIN participant p ON p.tenant_id=r.tenant_id AND p.event_id=r.event_id AND p.id=r.participant_id
            WHERE r.tenant_id=? AND r.event_id=? AND r.id=?
            """, e.tenantId(), e.id(), requestId);
        if (rows.isEmpty()) throw ApiException.notFound("REQUEST_NOT_FOUND", "找不到该重扫申请");
        return view(rows.get(0));
    }

    private Map<String, Object> view(Map<String, Object> r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.get("id"));
        m.put("participantId", r.get("participant_id"));
        m.put("participantName", r.get("participant_name"));
        m.put("participantCode", r.get("participant_code"));
        m.put("scope", r.get("scope"));
        m.put("status", r.get("status"));
        m.put("reason", r.get("request_reason"));
        m.put("baseCheckinRound", r.get("base_checkin_round"));
        m.put("baseStageRound", r.get("base_stage_round"));
        m.put("expiresAt", iso(r.get("expires_at")));
        m.put("createdAt", iso(r.get("created_at")));
        m.put("approvedAt", iso(r.get("approved_at")));
        return m;
    }

    private static String iso(Object ts) {
        if (ts == null) return null;
        if (ts instanceof Timestamp t) return Times.iso(t.toLocalDateTime());
        return ts.toString();
    }
}
