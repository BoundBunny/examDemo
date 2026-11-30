package com.lixu.ceremony.event;

import com.lixu.ceremony.auth.SecurityUtils;
import com.lixu.ceremony.common.ApiException;
import com.lixu.ceremony.common.Crypto;
import com.lixu.ceremony.common.PasswordVault;
import com.lixu.ceremony.common.Times;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Platform administration: tenants, their tenant administrators, and platform audit. */
@Service
public class PlatformService {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final ObjectMapper objectMapper;
    private final PasswordVault vault;

    public PlatformService(JdbcTemplate jdbc, PasswordEncoder encoder, ObjectMapper objectMapper,
                           PasswordVault vault) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.objectMapper = objectMapper;
        this.vault = vault;
    }

    @Transactional
    public Map<String, Object> createTenant(Map<String, Object> body) {
        requirePlatform();
        String code = text(body.get("code"));
        String name = text(body.get("name"));
        String contactName = text(body.get("contactName"));
        String contactEmail = text(body.get("contactEmail"));
        String contactPhone = text(body.get("contactPhone"));
        String plan = text(body.get("plan"));
        if (plan.isBlank()) plan = "STANDARD";
        if (!code.matches("[A-Za-z0-9_-]{2,64}")) {
            throw ApiException.badRequest("VALIDATION_ERROR", "院校编码需为 2-64 位字母、数字、下划线或短横线");
        }
        if (name.isBlank() || name.length() > 128) {
            throw ApiException.badRequest("VALIDATION_ERROR", "院校名称必填且不超过 128 字");
        }
        if (!List.of("STANDARD", "PRO", "ENTERPRISE", "BASIC", "FREE").contains(plan)) {
            throw ApiException.badRequest("VALIDATION_ERROR", "套餐类型不合法");
        }
        Integer duplicate = jdbc.queryForObject(
                "SELECT COUNT(*) FROM tenant WHERE code=? AND deleted=0", Integer.class, code);
        if (duplicate != null && duplicate > 0) {
            throw ApiException.conflict("TENANT_CODE_EXISTS", "院校编码已存在");
        }
        String id = Crypto.uuid7();
        String actor = SecurityUtils.current().id();
        jdbc.update("""
                INSERT INTO tenant(id,code,name,contact_name,contact_email,contact_phone,plan,status,created_by,updated_by)
                VALUES(?,?,?,?,?,?,?, 'ACTIVE', ?,?)
                """, id, code, name, blankToNull(contactName), blankToNull(contactEmail), blankToNull(contactPhone),
                plan, actor, actor);
        auditPlatform(null, "TENANT_CREATED", "TENANT", id, Map.of("code", code, "name", name, "plan", plan));
        return tenantView(id);
    }

    public List<Map<String, Object>> tenantAdmins(String tenantId) {
        requirePlatform();
        requireTenant(tenantId);
        return jdbc.query("""
                SELECT u.id,u.username,u.display_name,u.status,u.last_login_at,u.created_at,
                       u.must_change_password,u.initial_password_cipher
                FROM sys_user u JOIN sys_role r ON r.id=u.role_id
                WHERE u.tenant_id=? AND r.code='TENANT_ADMIN' AND u.deleted=0
                ORDER BY u.created_at
                """, (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", rs.getString("id"));
            m.put("username", rs.getString("username"));
            m.put("displayName", rs.getString("display_name"));
            m.put("status", rs.getInt("status"));
            m.put("mustChangePassword", rs.getBoolean("must_change_password"));
            m.put("password", vault.decrypt(rs.getString("initial_password_cipher")));
            Timestamp last = rs.getTimestamp("last_login_at");
            m.put("lastLoginAt", last == null ? null : Times.iso(last.toLocalDateTime()));
            Timestamp created = rs.getTimestamp("created_at");
            m.put("createdAt", created == null ? null : Times.iso(created.toLocalDateTime()));
            return m;
        }, tenantId);
    }

    /** Creates a tenant administrator and stores the initial password in the encrypted vault. */
    @Transactional
    public Map<String, Object> createTenantAdmin(String tenantId, Map<String, Object> body) {
        requirePlatform();
        Map<String, Object> tenant = requireTenant(tenantId);
        String username = text(body.get("username"));
        String displayName = text(body.get("displayName"));
        String password = text(body.get("password"));
        if (username.isBlank()) username = "admin@" + tenant.get("code");
        if (!username.matches("[A-Za-z0-9_.@-]{3,64}")) {
            throw ApiException.badRequest("VALIDATION_ERROR", "登录名需为 3-64 位字母、数字或 _ . @ -");
        }
        if (displayName.isBlank()) displayName = "租户管理员";
        if (displayName.length() > 80) throw ApiException.badRequest("VALIDATION_ERROR", "姓名不能超过 80 字");
        boolean generated = password.isBlank();
        if (generated) password = Crypto.randomToken(12);
        if (password.length() < 8 || password.length() > 72) {
            throw ApiException.badRequest("VALIDATION_ERROR", "密码长度需为 8-72 位");
        }
        Integer duplicate = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_user WHERE tenant_id=? AND username=? AND deleted=0",
                Integer.class, tenantId, username);
        if (duplicate != null && duplicate > 0) {
            throw ApiException.conflict("USERNAME_EXISTS", "该院校下登录名已存在");
        }
        String roleId = jdbc.queryForObject("SELECT id FROM sys_role WHERE code='TENANT_ADMIN' AND deleted=0", String.class);
        String userId = Crypto.uuid7();
        jdbc.update("""
                INSERT INTO sys_user(id,tenant_id,role_id,username,password_hash,must_change_password,
                                    initial_password_cipher,display_name)
                VALUES(?,?,?,?,?,1,?,?)
                """, userId, tenantId, roleId, username, encoder.encode(password),
                vault.encrypt(password), displayName);
        auditPlatform(tenantId, "TENANT_ADMIN_CREATED", "USER", userId,
                Map.of("username", username, "tenantId", tenantId, "generatedPassword", generated));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("userId", userId);
        out.put("tenantId", tenantId);
        out.put("username", username);
        out.put("displayName", displayName);
        out.put("password", password);
        out.put("generatedPassword", generated);
        out.put("mustChangePassword", true);
        return out;
    }

    /**
     * Soft-deletes a tenant and disables all of its accounts and events. The row
     * remains in the database (and in platform audit) so a mis-click can still be
     * investigated and restored offline.
     */
    @Transactional
    public Map<String, Object> deleteTenant(String tenantId) {
        requirePlatform();
        Map<String, Object> tenant = requireTenant(tenantId);
        Integer platformUsers = jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys_user u JOIN sys_role r ON r.id=u.role_id
                WHERE u.tenant_id=? AND r.code='PLATFORM_ADMIN' AND u.deleted=0
                """, Integer.class, tenantId);
        if (platformUsers != null && platformUsers > 0) {
            throw ApiException.conflict("TENANT_PROTECTED", "平台管理员所属租户不可删除");
        }
        Timestamp now = Timestamp.valueOf(Times.now());
        String actor = SecurityUtils.current().id();
        int users = jdbc.update("""
                UPDATE sys_user SET status=0,deleted=1,deleted_at=?,deleted_by=?
                WHERE tenant_id=? AND deleted=0
                """, now, actor, tenantId);
        jdbc.update("""
                UPDATE sys_refresh_token SET revoked=1, revoked_at=?
                WHERE revoked=0 AND user_id IN (SELECT id FROM sys_user WHERE tenant_id=?)
                """, now, tenantId);
        int events = jdbc.update("""
                UPDATE event SET deleted=1,deleted_at=?,deleted_by=?,status='ARCHIVED'
                WHERE tenant_id=? AND deleted=0
                """, now, actor, tenantId);
        jdbc.update("""
                UPDATE tenant SET deleted=1,deleted_at=?,deleted_by=?,status='CLOSED'
                WHERE id=? AND deleted=0
                """, now, actor, tenantId);
        auditPlatform(tenantId, "TENANT_DELETED", "TENANT", tenantId,
                Map.of("code", tenant.get("code"), "name", tenant.get("name"),
                        "disabledUsers", users, "archivedEvents", events));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("tenantId", tenantId);
        out.put("deleted", true);
        out.put("disabledUsers", users);
        out.put("archivedEvents", events);
        return out;
    }

    /** Generates a new visible initial password for a tenant administrator. */
    @Transactional
    public Map<String, Object> resetTenantAdminPassword(String tenantId, String userId) {
        requirePlatform();
        requireTenant(tenantId);
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT u.id,u.username,u.display_name FROM sys_user u JOIN sys_role r ON r.id=u.role_id
                WHERE u.id=? AND u.tenant_id=? AND r.code='TENANT_ADMIN' AND u.deleted=0
                """, userId, tenantId);
        if (rows.isEmpty()) throw ApiException.notFound("租户管理员不存在");
        Map<String, Object> row = rows.get(0);
        String password = Crypto.randomToken(12);
        jdbc.update("""
                UPDATE sys_user SET password_hash=?, initial_password_cipher=?, must_change_password=1,
                    password_updated_at=?, failed_attempts=0, locked_until=NULL, status=1
                WHERE id=?
                """, encoder.encode(password), vault.encrypt(password),
                Timestamp.valueOf(Times.now()), userId);
        jdbc.update("UPDATE sys_refresh_token SET revoked=1, revoked_at=? WHERE user_id=? AND revoked=0",
                Timestamp.valueOf(Times.now()), userId);
        auditPlatform(tenantId, "TENANT_ADMIN_PASSWORD_RESET", "USER", userId,
                Map.of("username", row.get("username"), "generatedPassword", true));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("userId", userId);
        out.put("tenantId", tenantId);
        out.put("username", row.get("username"));
        out.put("displayName", row.get("display_name"));
        out.put("password", password);
        out.put("generatedPassword", true);
        out.put("mustChangePassword", true);
        return out;
    }

    /** 平台运营看板：跨租户的聚合概览。 */
    public Map<String, Object> overview() {
        requirePlatform();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("tenants", jdbc.queryForObject("SELECT COUNT(*) FROM tenant WHERE deleted=0", Long.class));
        out.put("activeTenants", jdbc.queryForObject(
                "SELECT COUNT(*) FROM tenant WHERE deleted=0 AND status='ACTIVE'", Long.class));
        out.put("events", jdbc.queryForObject("SELECT COUNT(*) FROM event WHERE deleted=0", Long.class));
        out.put("users", jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_user WHERE deleted=0 AND tenant_id IS NOT NULL", Long.class));
        out.put("participants", jdbc.queryForObject(
                "SELECT COUNT(*) FROM participant WHERE deleted=0", Long.class));
        out.put("checkedIn", jdbc.queryForObject(
                "SELECT COUNT(*) FROM participant WHERE deleted=0 AND checked_in=1", Long.class));
        // 各租户概览（租户数上限很少，直接聚合）
        List<Map<String, Object>> rows = jdbc.query("""
            SELECT t.id,t.code,t.name,t.plan,t.status,
                   (SELECT COUNT(*) FROM event e WHERE e.tenant_id=t.id AND e.deleted=0) AS event_count,
                   (SELECT COUNT(*) FROM sys_user u WHERE u.tenant_id=t.id AND u.deleted=0) AS user_count,
                   (SELECT COUNT(*) FROM participant p JOIN event e2 ON e2.id=p.event_id
                        WHERE e2.tenant_id=t.id AND p.deleted=0) AS participant_count,
                   (SELECT COUNT(*) FROM participant p JOIN event e3 ON e3.id=p.event_id
                        WHERE e3.tenant_id=t.id AND p.deleted=0 AND p.checked_in=1) AS checked_in_count
            FROM tenant t WHERE t.deleted=0 ORDER BY t.created_at
            """, (rs, i) -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", rs.getString("id"));
                m.put("code", rs.getString("code"));
                m.put("name", rs.getString("name"));
                m.put("plan", rs.getString("plan"));
                m.put("status", rs.getString("status"));
                m.put("eventCount", rs.getLong("event_count"));
                m.put("userCount", rs.getLong("user_count"));
                m.put("participantCount", rs.getLong("participant_count"));
                m.put("checkedInCount", rs.getLong("checked_in_count"));
                return m;
            });
        out.put("byTenant", rows);
        return out;
    }

    /** 平台账号：列出平台自身的管理员账号。 */
    public List<Map<String, Object>> platformAccounts() {
        requirePlatform();
        return jdbc.query("""
            SELECT u.id,u.username,u.display_name,u.status,u.last_login_at,u.created_at
            FROM sys_user u JOIN sys_role r ON r.id=u.role_id
            WHERE r.code='PLATFORM_ADMIN' AND u.deleted=0
            ORDER BY u.created_at
            """, (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", rs.getString("id"));
            m.put("username", rs.getString("username"));
            m.put("displayName", rs.getString("display_name"));
            m.put("status", rs.getInt("status"));
            Timestamp last = rs.getTimestamp("last_login_at");
            m.put("lastLoginAt", last == null ? null : Times.iso(last.toLocalDateTime()));
            Timestamp created = rs.getTimestamp("created_at");
            m.put("createdAt", created == null ? null : Times.iso(created.toLocalDateTime()));
            return m;
        });
    }

    /** 新建一个平台管理员账号（tenant_id 为空）。 */
    @Transactional
    public Map<String, Object> createPlatformAccount(Map<String, Object> body) {
        requirePlatform();
        String username = text(body.get("username"));
        String displayName = text(body.get("displayName"));
        String password = text(body.get("password"));
        if (!username.matches("[A-Za-z0-9_.@-]{3,64}")) {
            throw ApiException.badRequest("VALIDATION_ERROR", "登录名需为 3-64 位字母、数字或 _ . @ -");
        }
        if (displayName.isBlank()) displayName = "平台管理员";
        if (displayName.length() > 80) throw ApiException.badRequest("VALIDATION_ERROR", "姓名不能超过 80 字");
        boolean generated = password.isBlank();
        if (generated) password = Crypto.randomToken(12);
        if (password.length() < 8 || password.length() > 72) {
            throw ApiException.badRequest("VALIDATION_ERROR", "密码长度需为 8-72 位");
        }
        Integer duplicate = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_user WHERE tenant_id IS NULL AND username=? AND deleted=0",
                Integer.class, username);
        if (duplicate != null && duplicate > 0) {
            throw ApiException.conflict("USERNAME_EXISTS", "该登录名已存在");
        }
        String roleId = jdbc.queryForObject("SELECT id FROM sys_role WHERE code='PLATFORM_ADMIN' AND deleted=0", String.class);
        String userId = Crypto.uuid7();
        jdbc.update("""
                INSERT INTO sys_user(id,tenant_id,role_id,username,password_hash,must_change_password,
                                    initial_password_cipher,display_name)
                VALUES(?,NULL,?,?,?,1,?,?)
                """, userId, roleId, username, encoder.encode(password), vault.encrypt(password), displayName);
        auditPlatform(null, "PLATFORM_ADMIN_CREATED", "USER", userId,
                Map.of("username", username, "generatedPassword", generated));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("userId", userId);
        out.put("username", username);
        out.put("displayName", displayName);
        out.put("password", password);
        out.put("generatedPassword", generated);
        return out;
    }

    public List<Map<String, Object>> audit(int limit) {
        requirePlatform();
        int size = Math.max(1, Math.min(limit, 200));
        return jdbc.query("""
                SELECT a.id,a.scope_kind,a.tenant_id,t.name tenant_name,a.actor_name,a.role_code,a.action,
                       a.target_type,a.outcome,a.result_code,a.detail,a.created_at
                FROM audit_log a LEFT JOIN tenant t ON t.id=a.tenant_id
                WHERE a.scope_kind IN ('PLATFORM','TENANT')
                ORDER BY a.created_at DESC LIMIT ?
                """, (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", rs.getString("id"));
            m.put("scopeKind", rs.getString("scope_kind"));
            m.put("tenantId", rs.getString("tenant_id"));
            m.put("tenantName", rs.getString("tenant_name"));
            m.put("actorName", rs.getString("actor_name"));
            m.put("roleCode", rs.getString("role_code"));
            m.put("action", rs.getString("action"));
            m.put("targetType", rs.getString("target_type"));
            m.put("outcome", rs.getString("outcome"));
            m.put("resultCode", rs.getString("result_code"));
            m.put("detail", rs.getString("detail"));
            Timestamp created = rs.getTimestamp("created_at");
            m.put("createdAt", created == null ? null : Times.iso(created.toLocalDateTime()));
            return m;
        }, size);
    }

    private Map<String, Object> tenantView(String tenantId) {
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT id,code,name,contact_name,contact_email,contact_phone,plan,status,expires_at,created_at FROM tenant WHERE id=?",
                tenantId);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", row.get("id"));
        m.put("code", row.get("code"));
        m.put("name", row.get("name"));
        m.put("contactName", row.get("contact_name"));
        m.put("contactEmail", row.get("contact_email"));
        m.put("contactPhone", row.get("contact_phone"));
        m.put("plan", row.get("plan"));
        m.put("status", row.get("status"));
        Timestamp exp = (Timestamp) row.get("expires_at");
        m.put("expiresAt", exp == null ? null : Times.iso(exp.toLocalDateTime()));
        m.put("userCount", 0);
        m.put("eventCount", 0);
        return m;
    }

    private Map<String, Object> requireTenant(String tenantId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id,code,name FROM tenant WHERE id=? AND deleted=0", tenantId);
        if (rows.isEmpty()) throw ApiException.notFound("租户不存在");
        return rows.get(0);
    }

    private void requirePlatform() {
        if (!SecurityUtils.current().platformAdmin()) throw ApiException.forbidden("仅平台管理员可访问");
    }

    private void auditPlatform(String tenantId, String action, String targetType, String targetId, Map<String, Object> detail) {
        var cu = SecurityUtils.current();
        String detailJson = null;
        if (detail != null) {
            try {
                detailJson = objectMapper.writeValueAsString(detail);
            } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                throw new IllegalStateException("无法序列化审计详情", e);
            }
        }
        jdbc.update("""
                INSERT INTO audit_log(id,scope_kind,tenant_id,actor_id,actor_name,role_code,action,target_type,outcome,result_code,target_id,detail)
                VALUES(?,?,?,?,?,?,?,?,?,'OK',?,?)
                """, Crypto.uuid7(), tenantId == null ? "PLATFORM" : "TENANT", tenantId, cu.id(), cu.displayName(),
                cu.sysRole(), action, targetType, "SUCCESS", targetId, detailJson);
    }

    private static String text(Object v) { return v == null ? "" : String.valueOf(v).trim(); }
    private static String blankToNull(String v) { return v == null || v.isBlank() ? null : v; }
}
