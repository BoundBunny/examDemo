package com.lixu.ceremony.event;

import com.lixu.ceremony.auth.SecurityUtils;
import com.lixu.ceremony.common.ApiException;
import com.lixu.ceremony.common.Crypto;
import com.lixu.ceremony.common.Times;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Tenant staff accounts and event-role assignment. */
@Service
public class StaffService {
    private static final List<String> EVENT_ROLES = List.of("ENTRY_STAFF", "QUEUE_STAFF", "STAGE_STAFF");
    private final JdbcTemplate jdbc;
    private final Authz authz;
    private final PasswordEncoder encoder;

    public StaffService(JdbcTemplate jdbc, Authz authz, PasswordEncoder encoder) {
        this.jdbc = jdbc; this.authz = authz; this.encoder = encoder;
    }

    /** Existing EVENT_STAFF accounts in this tenant, with roles already granted on this event. */
    public List<Map<String, Object>> candidates(String eventId, String search) {
        Authz.EventInfo event = authz.requireTenantAdmin(eventId);
        String q = search == null ? "" : search.trim();
        String like = "%" + q + "%";
        return jdbc.query("""
                SELECT u.id,u.username,u.display_name,u.status,
                       GROUP_CONCAT(CASE WHEN em.enabled=1 THEN em.role_code END) AS roles
                FROM sys_user u JOIN sys_role r ON r.id=u.role_id
                LEFT JOIN event_member em ON em.user_id=u.id AND em.tenant_id=u.tenant_id AND em.event_id=?
                WHERE u.tenant_id=? AND u.deleted=0 AND r.code='EVENT_STAFF' AND r.deleted=0
                  AND (?='' OR u.username LIKE ? OR u.display_name LIKE ?)
                GROUP BY u.id,u.username,u.display_name,u.status
                ORDER BY u.display_name LIMIT 50
                """, (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("userId", rs.getString("id"));
            m.put("username", rs.getString("username"));
            m.put("displayName", rs.getString("display_name"));
            m.put("status", rs.getInt("status"));
            String roles = rs.getString("roles");
            m.put("roles", roles == null || roles.isBlank() ? List.of() : List.of(roles.split(",")));
            return m;
        }, eventId, event.tenantId(), q, like, like);
    }

    /** Creates an EVENT_STAFF login and grants it one event role in a single transaction. */
    @Transactional
    public Map<String, Object> createStaff(String eventId, String displayName, String username, String password, String roleCode) {
        Authz.EventInfo event = authz.requireTenantAdmin(eventId);
        requireEventRole(roleCode);
        String name = displayName == null ? "" : displayName.trim();
        if (name.isBlank() || name.length() > 80) {
            throw ApiException.badRequest("VALIDATION_ERROR", "请填写工作人员姓名（不超过 80 字）");
        }
        String login = username == null ? "" : username.trim();
        if (login.isBlank()) login = "staff-" + System.currentTimeMillis() % 100000;
        if (!login.matches("[A-Za-z0-9_.@-]{3,64}")) {
            throw ApiException.badRequest("VALIDATION_ERROR", "登录名需为 3-64 位字母、数字或 _ . @ -");
        }
        Integer duplicate = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_user WHERE tenant_id=? AND username=? AND deleted=0",
                Integer.class, event.tenantId(), login);
        if (duplicate != null && duplicate > 0) throw ApiException.conflict("USERNAME_EXISTS", "该院校下登录名已存在");
        boolean generated = password == null || password.isBlank();
        String pass = generated ? Crypto.randomToken(12) : password;
        if (pass.length() < 8 || pass.length() > 72) {
            throw ApiException.badRequest("VALIDATION_ERROR", "密码长度需为 8-72 位");
        }
        String roleId = jdbc.queryForObject("SELECT id FROM sys_role WHERE code='EVENT_STAFF' AND deleted=0", String.class);
        String userId = Crypto.uuid7();
        jdbc.update("""
                INSERT INTO sys_user(id,tenant_id,role_id,username,password_hash,must_change_password,display_name)
                VALUES(?,?,?,?,?,1,?)
                """, userId, event.tenantId(), roleId, login, encoder.encode(pass), name);
        jdbc.update("""
                INSERT INTO event_member(tenant_id,event_id,user_id,role_code,enabled,granted_by)
                VALUES(?,?,?,?,1,?)
                ON DUPLICATE KEY UPDATE enabled=1, granted_by=VALUES(granted_by)
                """, event.tenantId(), event.id(), userId, roleCode, SecurityUtils.current().id());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("userId", userId);
        out.put("username", login);
        out.put("displayName", name);
        out.put("password", pass);
        out.put("generatedPassword", generated);
        out.put("roleCode", roleCode);
        out.put("mustChangePassword", true);
        return out;
    }

    /** Tenant staff directory (used by the member picker when an account already exists). */
    public List<Map<String, Object>> tenantStaff(String eventId) {
        Authz.EventInfo event = authz.requireTenantAdmin(eventId);
        return jdbc.query("""
                SELECT u.id,u.username,u.display_name,u.status,u.last_login_at
                FROM sys_user u JOIN sys_role r ON r.id=u.role_id
                WHERE u.tenant_id=? AND u.deleted=0 AND r.code='EVENT_STAFF' AND r.deleted=0
                ORDER BY u.display_name
                """, (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("userId", rs.getString("id"));
            m.put("username", rs.getString("username"));
            m.put("displayName", rs.getString("display_name"));
            m.put("status", rs.getInt("status"));
            Timestamp last = rs.getTimestamp("last_login_at");
            m.put("lastLoginAt", last == null ? null : Times.iso(last.toLocalDateTime()));
            return m;
        }, event.tenantId());
    }

    private static void requireEventRole(String roleCode) {
        if (roleCode == null || !EVENT_ROLES.contains(roleCode)) {
            throw ApiException.badRequest("VALIDATION_ERROR", "角色只能是 ENTRY_STAFF、QUEUE_STAFF 或 STAGE_STAFF");
        }
    }
}
