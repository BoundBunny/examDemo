package com.lixu.ceremony.stats;

import com.lixu.ceremony.common.ApiResponse;
import com.lixu.ceremony.event.Authz;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.sql.Timestamp;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/events/{eventId}")
public class StatsController {
    private static final Set<String> ROLES = Set.of("ENTRY_STAFF", "QUEUE_STAFF", "STAGE_STAFF", "TENANT_ADMIN", "DISPLAY");
    private final Authz authz;
    private final JdbcTemplate jdbc;

    public StatsController(Authz authz, JdbcTemplate jdbc) { this.authz = authz; this.jdbc = jdbc; }

    @GetMapping("/stats/overview")
    public Map<String, Object> overview(@PathVariable String eventId) {
        Authz.EventInfo e = authz.requireAnyEventRole(eventId, ROLES);
        Map<String, Object> row = jdbc.queryForMap("""
            SELECT COUNT(*) AS total,
                   COALESCE(SUM(checked_in=1),0) AS checked_in,
                   COALESCE(SUM(stage_status='WAITING'),0) AS waiting,
                   COALESCE(SUM(stage_status='ON_STAGE'),0) AS on_stage,
                   COALESCE(SUM(stage_status='DONE'),0) AS done,
                   COALESCE(SUM(stage_status='SKIPPED'),0) AS skipped
            FROM participant WHERE tenant_id=? AND event_id=? AND deleted=0
            """, e.tenantId(), e.id());
        int total = ((Number) row.get("total")).intValue();
        int checkedIn = ((Number) row.get("checked_in")).intValue();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", total);
        out.put("checkedIn", checkedIn);
        out.put("notCheckedIn", total - checkedIn);
        out.put("waiting", ((Number) row.get("waiting")).intValue());
        out.put("onStage", ((Number) row.get("on_stage")).intValue());
        out.put("done", ((Number) row.get("done")).intValue());
        out.put("skipped", ((Number) row.get("skipped")).intValue());
        double rate = total == 0 ? 0 : Math.round(checkedIn * 1000.0 / total) / 10.0;
        out.put("checkedInRate", rate);
        out.put("checkinRate", rate);

        List<Map<String, Object>> trend = jdbc.queryForList("""
            SELECT DATE_FORMAT(checked_in_at, '%H:00') AS hour, COUNT(*) AS count
            FROM checkin_record
            WHERE tenant_id=? AND event_id=? AND status='VALID'
              AND checked_in_at >= DATE_SUB(?, INTERVAL 8 HOUR)
            GROUP BY DATE_FORMAT(checked_in_at, '%H:00')
            ORDER BY MIN(checked_in_at)
            """, e.tenantId(), e.id(), Timestamp.valueOf(com.lixu.ceremony.common.Times.now()));
        out.put("trend", trend);

        List<Map<String, Object>> recent = jdbc.queryForList("""
            SELECT a.action, a.actor_name, p.name AS participant_name,
                   a.created_at, a.outcome
            FROM audit_log a
            LEFT JOIN participant p ON p.tenant_id=a.tenant_id AND p.event_id=a.event_id AND p.id=a.participant_id
            WHERE a.tenant_id=? AND a.event_id=?
            ORDER BY a.created_at DESC LIMIT 6
            """, e.tenantId(), e.id());
        List<Map<String, Object>> recentView = new java.util.ArrayList<>();
        for (Map<String, Object> r : recent) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("action", r.get("action"));
            m.put("actorName", r.get("actor_name"));
            m.put("participantName", r.get("participant_name"));
            Object ca = r.get("created_at");
            m.put("createdAt", ca instanceof Timestamp t
                ? com.lixu.ceremony.common.Times.iso(t.toLocalDateTime())
                : (ca instanceof java.time.LocalDateTime ldt ? com.lixu.ceremony.common.Times.iso(ldt) : ca));
            m.put("outcome", r.get("outcome"));
            recentView.add(m);
        }
        out.put("recent", recentView);
        return ApiResponse.data(out);
    }

    @GetMapping("/stats/activity")
    public Map<String, Object> activity(@PathVariable String eventId,
                                        @RequestParam(defaultValue = "12") int limit) {
        Authz.EventInfo e = authz.requireAnyEventRole(eventId, ROLES);
        int size = Math.max(1, Math.min(limit, 50));
        List<Map<String, Object>> items = jdbc.queryForList("""
            SELECT a.id,a.created_at,a.action,a.outcome,a.result_code,a.actor_name,
                   p.name AS target_name, p.code AS participant_code
            FROM audit_log a
            LEFT JOIN participant p ON p.tenant_id=a.tenant_id AND p.event_id=a.event_id AND p.id=a.participant_id
            WHERE a.tenant_id=? AND a.event_id=?
            ORDER BY a.created_at DESC LIMIT ?
            """, e.tenantId(), e.id(), size);
        return ApiResponse.data(Map.of("items", items));
    }

    @GetMapping("/audit")
    public Map<String, Object> audit(@PathVariable String eventId,
                                     @RequestParam(defaultValue = "100") int limit,
                                     @RequestParam(defaultValue = "") String action) {
        Authz.EventInfo e = authz.requireAnyEventRole(eventId, Set.of("TENANT_ADMIN", "ENTRY_STAFF", "STAGE_STAFF", "QUEUE_STAFF"));
        int size = Math.max(1, Math.min(limit, 200));
        String where = " WHERE a.tenant_id=? AND a.event_id=?";
        List<Object> args = new java.util.ArrayList<>(List.of(e.tenantId(), e.id()));
        if (action != null && !action.isBlank()) { where += " AND a.action=?"; args.add(action); }
        args.add(size);
        List<Map<String, Object>> items = jdbc.queryForList("""
            SELECT a.id,a.created_at,a.action,a.outcome,a.result_code,a.actor_name,a.role_code,a.trace_id,
                   p.name AS participant_name,p.code AS participant_code,a.target_type,a.detail
            FROM audit_log a
            LEFT JOIN participant p ON p.tenant_id=a.tenant_id AND p.event_id=a.event_id AND p.id=a.participant_id
            """ + where + " ORDER BY a.created_at DESC LIMIT ?", args.toArray());
        List<Map<String, Object>> view = new java.util.ArrayList<>();
        for (Map<String, Object> r : items) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.get("id"));
            m.put("action", r.get("action"));
            m.put("actorName", r.get("actor_name"));
            m.put("roleCode", r.get("role_code"));
            m.put("participantName", r.get("participant_name"));
            m.put("targetType", r.get("target_type"));
            m.put("outcome", r.get("outcome"));
            m.put("resultCode", r.get("result_code"));
            Object ca = r.get("created_at");
            m.put("createdAt", ca instanceof Timestamp t
                ? com.lixu.ceremony.common.Times.iso(t.toLocalDateTime())
                : (ca instanceof java.time.LocalDateTime ldt ? com.lixu.ceremony.common.Times.iso(ldt) : ca));
            view.add(m);
        }
        return ApiResponse.data(view);
    }
}
