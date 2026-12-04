package com.lixu.ceremony.event;

import com.lixu.ceremony.auth.CurrentUser;
import com.lixu.ceremony.auth.SecurityUtils;
import com.lixu.ceremony.common.ApiException;
import com.lixu.ceremony.common.ApiResponse;
import com.lixu.ceremony.common.Times;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.sql.Timestamp;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class EventController {
    private final JdbcTemplate jdbc;
    private final Authz authz;
    private final StaffService staff;

    public EventController(JdbcTemplate jdbc, Authz authz, StaffService staff) {
        this.jdbc = jdbc;
        this.authz = authz;
        this.staff = staff;
    }

    @GetMapping("/me/events")
    public ResponseEntity<Object> myEvents() {
        CurrentUser cu = SecurityUtils.current();
        if (cu.platformAdmin()) {
            // Platform administrators manage tenants and tenant administrators only; tenant event
            // operations stay inside the tenant boundary.
            return ResponseEntity.ok(ApiResponse.data(List.of()));
        }
        String sql;
        Object[] args;
        if (cu.tenantAdmin()) {
            sql = """
                SELECT e.id,e.tenant_id,e.code,e.name,e.venue,e.starts_at,e.ends_at,e.status,'TENANT_ADMIN' AS role_code,t.name tenant_name
                FROM event e JOIN tenant t ON t.id=e.tenant_id
                WHERE e.tenant_id=? AND e.deleted=0 ORDER BY e.starts_at DESC
                """;
            args = new Object[]{cu.tenantId()};
        } else {
            sql = """
                SELECT e.id,e.tenant_id,e.code,e.name,e.venue,e.starts_at,e.ends_at,e.status,
                       MIN(em.role_code) AS role_code,t.name tenant_name
                FROM event e JOIN tenant t ON t.id=e.tenant_id
                JOIN event_member em ON em.event_id=e.id AND em.tenant_id=e.tenant_id AND em.user_id=? AND em.enabled=1
                WHERE e.tenant_id=? AND e.deleted=0
                GROUP BY e.id,e.tenant_id,e.code,e.name,e.venue,e.starts_at,e.ends_at,e.status,t.name
                ORDER BY e.starts_at DESC
                """;
            args = new Object[]{cu.id(), cu.tenantId()};
        }
        List<Map<String, Object>> items = jdbc.query(sql, (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            String eventId = rs.getString("id");
            m.put("id", eventId);
            m.put("tenantId", rs.getString("tenant_id"));
            m.put("tenantName", rs.getString("tenant_name"));
            m.put("code", rs.getString("code"));
            m.put("name", rs.getString("name"));
            m.put("venue", rs.getString("venue"));
            Timestamp st = rs.getTimestamp("starts_at");
            Timestamp en = rs.getTimestamp("ends_at");
            m.put("startsAt", st == null ? null : Times.iso(st.toLocalDateTime()));
            m.put("endsAt", en == null ? null : Times.iso(en.toLocalDateTime()));
            m.put("status", rs.getString("status"));
            m.put("roleCode", rs.getString("role_code"));
            Map<String, Object> stats = new LinkedHashMap<>();
            stats.put("total", jdbc.queryForObject("SELECT COUNT(*) FROM participant WHERE event_id=? AND deleted=0", Long.class, eventId));
            stats.put("checkedIn", jdbc.queryForObject("SELECT COUNT(*) FROM participant WHERE event_id=? AND deleted=0 AND checked_in=1", Long.class, eventId));
            m.put("stats", stats);
            return m;
        }, args);
        return ResponseEntity.ok(ApiResponse.data(items));
    }

    @GetMapping("/me/active-event")
    public ResponseEntity<Object> activeEvent() {
        CurrentUser cu = SecurityUtils.current();
        if (cu.platformAdmin()) {
            throw ApiException.forbidden("平台管理员不直接操作租户现场业务");
        }
        if (cu.student()) {
            throw ApiException.forbidden("学生账号仅可查看本人二维码与状态");
        }
        String activeId = jdbc.query("""
            SELECT e.id FROM event e
            WHERE e.tenant_id=? AND e.deleted=0
            ORDER BY e.starts_at DESC LIMIT 1
            """, (rs, i) -> rs.getString("id"), cu.tenantId()).stream().findFirst().orElse(null);
        if (activeId == null) {
            throw ApiException.badRequest("NO_ACTIVE_EVENT", "尚未创建活动，请先前往「活动管理」创建或选择一个活动");
        }
        Authz.EventInfo e = authz.requireEventAccess(activeId);
        return ResponseEntity.ok(ApiResponse.data(authz.eventView(e)));
    }

    @GetMapping("/events/{eventId}")
    public ResponseEntity<Object> getEvent(@PathVariable String eventId) {
        Authz.EventInfo e = authz.requireEventAccess(eventId);
        return ResponseEntity.ok(ApiResponse.data(authz.eventView(e)));
    }

    @GetMapping("/events/{eventId}/members")
    public ResponseEntity<Object> members(@PathVariable String eventId) {
        Authz.EventInfo e = authz.requireTenantAdmin(eventId);
        List<Map<String, Object>> rows = jdbc.query("""
            SELECT em.user_id, em.role_code, em.enabled, em.updated_at, u.display_name, u.username
            FROM event_member em JOIN sys_user u ON u.id=em.user_id
            WHERE em.event_id=? ORDER BY em.role_code, u.display_name
            """, (rs, i) -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("userId", rs.getString("user_id"));
                m.put("displayName", rs.getString("display_name"));
                m.put("username", rs.getString("username"));
                m.put("roleCode", rs.getString("role_code"));
                m.put("enabled", rs.getInt("enabled") == 1);
                Timestamp ts = rs.getTimestamp("updated_at");
                m.put("grantedAt", ts == null ? null : Times.iso(ts.toLocalDateTime()));
                return m;
            }, e.id());
        return ResponseEntity.ok(ApiResponse.data(rows));
    }

    public record MemberRequest(String userId, String roleCode) {}
    public record StaffCreateRequest(String displayName, String username, String password, String roleCode) {}

    @GetMapping("/events/{eventId}/members/candidates")
    public ResponseEntity<Object> memberCandidates(@PathVariable String eventId,
                                                   @RequestParam(defaultValue = "") String search) {
        return ResponseEntity.ok(ApiResponse.data(staff.candidates(eventId, search)));
    }

    @GetMapping("/events/{eventId}/staff")
    public ResponseEntity<Object> tenantStaff(@PathVariable String eventId) {
        return ResponseEntity.ok(ApiResponse.data(staff.tenantStaff(eventId)));
    }

    @PostMapping("/events/{eventId}/members/staff")
    public ResponseEntity<Object> createStaff(@PathVariable String eventId, @RequestBody StaffCreateRequest req) {
        Map<String, Object> result = staff.createStaff(eventId, req.displayName(), req.username(), req.password(), req.roleCode());
        return ResponseEntity.status(201).body(ApiResponse.data(result));
    }

    @PostMapping("/events/{eventId}/members")
    public ResponseEntity<Object> addMember(@PathVariable String eventId, @RequestBody MemberRequest req) {
        Authz.EventInfo e = authz.requireTenantAdmin(eventId);
        if (req.userId() == null || req.roleCode() == null) throw ApiException.badRequest("VALIDATION_ERROR", "userId 与 roleCode 必填");
        if (!List.of("ENTRY_STAFF", "QUEUE_STAFF", "STAGE_STAFF").contains(req.roleCode())) {
            throw ApiException.badRequest("VALIDATION_ERROR", "角色不合法");
        }
        Integer cnt = jdbc.queryForObject("""
            SELECT COUNT(*) FROM sys_user u JOIN sys_role r ON r.id=u.role_id
            WHERE u.id=? AND u.tenant_id=? AND u.deleted=0 AND u.status=1 AND r.code='EVENT_STAFF' AND r.deleted=0
            """, Integer.class, req.userId(), e.tenantId());
        if (cnt == null || cnt == 0) throw ApiException.badRequest("VALIDATION_ERROR", "用户不属于该租户");
        jdbc.update("""
            INSERT INTO event_member(tenant_id,event_id,user_id,role_code,enabled,granted_by)
            VALUES(?,?,?,?,1,?)
            ON DUPLICATE KEY UPDATE enabled=1, granted_by=VALUES(granted_by)
            """, e.tenantId(), e.id(), req.userId(), req.roleCode(), SecurityUtils.current().id());
        return ResponseEntity.ok(ApiResponse.data(Map.of("ok", true)));
    }

    @DeleteMapping("/events/{eventId}/members/{userId}/{roleCode}")
    public ResponseEntity<Object> removeMember(@PathVariable String eventId, @PathVariable String userId, @PathVariable String roleCode) {
        Authz.EventInfo e = authz.requireTenantAdmin(eventId);
        jdbc.update("UPDATE event_member SET enabled=0 WHERE tenant_id=? AND event_id=? AND user_id=? AND role_code=?", e.tenantId(), e.id(), userId, roleCode);
        return ResponseEntity.ok(ApiResponse.data(Map.of("ok", true)));
    }
}
