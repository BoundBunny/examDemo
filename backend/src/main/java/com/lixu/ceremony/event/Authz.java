package com.lixu.ceremony.event;

import com.lixu.ceremony.auth.CurrentUser;
import com.lixu.ceremony.auth.SecurityUtils;
import com.lixu.ceremony.common.ApiException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class Authz {
    private final JdbcTemplate jdbc;

    public Authz(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record EventInfo(String id, String tenantId, String name, String code, String status,
                            String settingsJson, long stateVersion, long queueVersion, long stageVersion,
                            String venue, java.sql.Timestamp startsAt, java.sql.Timestamp endsAt) {}

    public EventInfo loadEvent(String eventKey) {
        return loadEvent(eventKey, null);
    }

    private EventInfo loadEvent(String eventKey, String tenantId) {
        String tenantFilter = tenantId == null ? "" : " AND tenant_id=?";
        Object[] args = tenantId == null ? new Object[]{eventKey, eventKey} : new Object[]{eventKey, eventKey, tenantId};
        List<EventInfo> rows = jdbc.query("""
            SELECT id,tenant_id,name,code,status,settings,state_version,queue_version,stage_version,venue,starts_at,ends_at
            FROM event WHERE deleted=0 AND (id=? OR code=?)
            """ + tenantFilter, (rs, i) -> new EventInfo(rs.getString("id"), rs.getString("tenant_id"), rs.getString("name"),
                rs.getString("code"), rs.getString("status"), rs.getString("settings"),
                rs.getLong("state_version"), rs.getLong("queue_version"), rs.getLong("stage_version"),
                rs.getString("venue"), rs.getTimestamp("starts_at"), rs.getTimestamp("ends_at")), args);
        if (rows.isEmpty()) throw ApiException.notFound("活动不存在");
        if (rows.size() > 1) throw ApiException.badRequest("EVENT_CODE_AMBIGUOUS", "活动编码不唯一，请使用活动 ID 访问");
        return rows.get(0);
    }

    /** A tenant user may only touch their own tenant; platform admins are filtered out of business APIs. */
    public EventInfo requireEventAccess(String eventId) {
        CurrentUser cu = SecurityUtils.current();
        if (cu.student()) throw ApiException.forbidden("学生账号仅可查看本人二维码与状态");
        if (cu.platformAdmin()) throw ApiException.forbidden("平台管理员不直接操作租户现场业务");
        EventInfo e = loadEvent(eventId, cu.tenantId());
        if (cu.display()) {
            if (!e.id().equals(cu.eventId())) throw ApiException.forbidden("大屏凭证不匹配该活动");
            return e;
        }
        if (cu.platformAdmin()) throw ApiException.forbidden("平台管理员不直接操作租户现场业务");
        if (cu.tenantId() == null || !cu.tenantId().equals(e.tenantId())) throw ApiException.notFound("活动不存在");
        return e;
    }

    public List<String> eventRoles(String eventId, String userId) {
        return jdbc.query("SELECT role_code FROM event_member WHERE event_id=? AND user_id=? AND enabled=1",
                (rs, i) -> rs.getString(1), eventId, userId);
    }

    public EventInfo requireAnyEventRole(String eventId, Set<String> allowedRoles) {
        EventInfo e = requireEventAccess(eventId);
        CurrentUser cu = SecurityUtils.current();
        if (cu.tenantAdmin()) return e;
        if (cu.display()) {
            if (allowedRoles.contains("DISPLAY")) return e;
            throw ApiException.forbidden("大屏凭证仅可读取展示数据");
        }
        List<String> roles = eventRoles(e.id(), cu.id());
        if (roles.stream().noneMatch(allowedRoles::contains)) {
            throw ApiException.forbidden("当前账号在该活动没有所需角色权限");
        }
        return e;
    }

    public EventInfo requireTenantAdmin(String eventId) {
        EventInfo e = requireEventAccess(eventId);
        if (!SecurityUtils.current().tenantAdmin()) throw ApiException.forbidden("仅租户管理员可执行该操作");
        return e;
    }

    public Map<String, Object> eventView(EventInfo e) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("id", e.id()); m.put("tenantId", e.tenantId()); m.put("name", e.name()); m.put("code", e.code());
        m.put("status", e.status()); m.put("settings", e.settingsJson());
        CurrentUser cu = SecurityUtils.current();
        String roleCode = null;
        if (cu.tenantAdmin()) roleCode = "TENANT_ADMIN";
        else if (cu.platformAdmin()) roleCode = "PLATFORM_ADMIN";
        else {
            List<String> roles = eventRoles(e.id(), cu.id());
            roleCode = roles.isEmpty() ? null : roles.get(0);
        }
        m.put("roleCode", roleCode);
        m.put("venue", e.venue());
        m.put("startsAt", e.startsAt() == null ? null : com.lixu.ceremony.common.Times.iso(e.startsAt().toLocalDateTime()));
        m.put("endsAt", e.endsAt() == null ? null : com.lixu.ceremony.common.Times.iso(e.endsAt().toLocalDateTime()));
        m.put("stateVersion", e.stateVersion()); m.put("queueVersion", e.queueVersion()); m.put("stageVersion", e.stageVersion());
        Map<String, Object> stats = new java.util.LinkedHashMap<>();
        stats.put("total", jdbc.queryForObject("SELECT COUNT(*) FROM participant WHERE event_id=? AND deleted=0", Long.class, e.id()));
        stats.put("checkedIn", jdbc.queryForObject("SELECT COUNT(*) FROM participant WHERE event_id=? AND deleted=0 AND checked_in=1", Long.class, e.id()));
        m.put("stats", stats);
        return m;
    }
}
