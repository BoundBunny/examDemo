package com.lixu.ceremony.event;

import com.lixu.ceremony.auth.SecurityUtils;
import com.lixu.ceremony.common.ApiException;
import com.lixu.ceremony.common.Crypto;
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

    public PlatformService(JdbcTemplate jdbc, PasswordEncoder encoder, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.objectMapper = objectMapper;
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
                SELECT u.id,u.username,u.display_name,u.status,u.last_login_at,u.created_at
                FROM sys_user u JOIN sys_role r ON r.id=u.role_id
                WHERE u.tenant_id=? AND r.code='TENANT_ADMIN' AND u.deleted=0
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
        }, tenantId);
    }

    /** Creates a tenant administrator. Returns the initial password exactly once. */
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
                INSERT INTO sys_user(id,tenant_id,role_id,username,password_hash,must_change_password,display_name)
                VALUES(?,?,?,?,?,1,?)
                """, userId, tenantId, roleId, username, encoder.encode(password), displayName);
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
