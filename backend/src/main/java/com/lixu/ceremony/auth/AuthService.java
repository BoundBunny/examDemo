package com.lixu.ceremony.auth;

import com.lixu.ceremony.common.ApiException;
import com.lixu.ceremony.common.Crypto;
import com.lixu.ceremony.common.Times;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class AuthService {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final long refreshTtlSeconds;

    public AuthService(JdbcTemplate jdbc, PasswordEncoder passwordEncoder, JwtService jwtService,
                       @Value("${lixu.jwt.refresh-ttl-seconds:604800}") long refreshTtlSeconds) {
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.refreshTtlSeconds = refreshTtlSeconds;
    }

    public record UserRow(String id, String tenantId, String username, String displayName,
                          String passwordHash, boolean mustChangePassword, int status, LocalDateTime lockedUntil,
                          String roleCode, String tenantName) {}

    public UserRow findByUsername(String username, String tenantCode) {
        String sql = """
            SELECT u.id, u.tenant_id, u.username, u.display_name, u.password_hash, u.must_change_password, u.status,
                   u.locked_until, r.code AS role_code, t.name AS tenant_name
            FROM sys_user u
            JOIN sys_role r ON r.id = u.role_id
            LEFT JOIN tenant t ON t.id = u.tenant_id
            WHERE u.username = ? AND u.deleted = 0 AND r.deleted=0
              AND (u.tenant_id IS NULL OR (t.deleted=0 AND t.status='ACTIVE'
                   AND (t.expires_at IS NULL OR t.expires_at>UTC_TIMESTAMP(3))))
            """ + (tenantCode == null || tenantCode.isBlank() ? "" : " AND t.code = ? ");
        try {
            if (tenantCode == null || tenantCode.isBlank()) {
                List<UserRow> rows = jdbc.query(sql, (rs, i) -> map(rs), username);
                if (rows.size() > 1) throw ApiException.badRequest("TENANT_REQUIRED", "该用户名在多个租户下存在，请提供租户编码");
                return rows.isEmpty() ? null : rows.get(0);
            }
            try {
                return jdbc.queryForObject(sql, (rs, i) -> map(rs), username, tenantCode);
            } catch (EmptyResultDataAccessException e) {
                // 兜底：平台管理员（tenant_id 为 NULL）不属于任何租户，即使调用方误传了院校编码也应能登录。
                List<UserRow> platform = jdbc.query("""
                    SELECT u.id, u.tenant_id, u.username, u.display_name, u.password_hash, u.must_change_password, u.status,
                           u.locked_until, r.code AS role_code, NULL AS tenant_name
                    FROM sys_user u JOIN sys_role r ON r.id = u.role_id
                    WHERE u.username = ? AND u.deleted = 0 AND r.deleted = 0 AND u.tenant_id IS NULL
                    """, (rs, i) -> map(rs), username);
                return platform.isEmpty() ? null : platform.get(0);
            }
        } catch (EmptyResultDataAccessException e) {
            return null;
        }
    }

    private UserRow map(java.sql.ResultSet rs) throws java.sql.SQLException {
        Timestamp locked = rs.getTimestamp("locked_until");
        return new UserRow(rs.getString("id"), rs.getString("tenant_id"), rs.getString("username"),
                rs.getString("display_name"), rs.getString("password_hash"), rs.getBoolean("must_change_password"), rs.getInt("status"),
                locked == null ? null : locked.toLocalDateTime(), rs.getString("role_code"), rs.getString("tenant_name"));
    }

    public Map<String, Object> userView(UserRow u) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", u.id());
        m.put("username", u.username());
        m.put("displayName", u.displayName());
        m.put("sysRole", u.roleCode());
        m.put("tenantId", u.tenantId());
        m.put("tenantName", u.tenantName());
        m.put("mustChangePassword", u.mustChangePassword());
        return m;
    }

    public LoginResult login(String username, String password, String tenantCode, String ip, String userAgent) {
        return login(username, password, tenantCode, ip, userAgent, false);
    }

    public LoginResult loginStudent(String username, String password, String tenantCode, String ip, String userAgent) {
        if (tenantCode == null || tenantCode.isBlank()) throw ApiException.badRequest("TENANT_REQUIRED", "学生登录需要院校编码");
        return login(username, password, tenantCode, ip, userAgent, true);
    }

    private LoginResult login(String username, String password, String tenantCode, String ip, String userAgent, boolean studentOnly) {
        UserRow u = findByUsername(username, tenantCode);
        if (u == null) throw ApiException.unauthorized("用户名或密码错误");
        if (u.status() != 1) throw ApiException.forbidden("账号已被停用");
        if (u.lockedUntil() != null && u.lockedUntil().isAfter(LocalDateTime.now(ZoneOffset.UTC))) {
            throw ApiException.forbidden("账号已临时锁定，请稍后再试");
        }
        if (!passwordEncoder.matches(password, u.passwordHash())) {
            jdbc.update("UPDATE sys_user SET failed_attempts = failed_attempts + 1 WHERE id = ?", u.id());
            throw ApiException.unauthorized("用户名或密码错误");
        }
        if (studentOnly && !"STUDENT".equals(u.roleCode())) {
            throw ApiException.forbidden("请使用管理员发放的学生账号登录");
        }
        jdbc.update("UPDATE sys_user SET failed_attempts = 0, last_login_at = ? WHERE id = ?", Timestamp.valueOf(Times.now()), u.id());
        CurrentUser cu = new CurrentUser(u.id(), u.tenantId(), u.username(), u.displayName(), u.roleCode(), "USER", null);
        String access = jwtService.issueAccess(cu);
        String refresh = createRefresh(u.id(), ip, userAgent, Crypto.uuid7());
        String csrf = Crypto.randomToken(24);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("accessToken", access);
        body.put("expiresIn", jwtService.accessTtlSeconds());
        body.put("refreshExpiresIn", refreshTtlSeconds);
        body.put("csrfToken", csrf);
        body.put("user", userView(u));
        return new LoginResult(body, refresh, csrf);
    }

    public record LoginResult(Map<String, Object> body, String refreshToken, String csrfToken) {}

    private String createRefresh(String userId, String ip, String userAgent, String familyId) {
        String token = Crypto.randomToken(32);
        String hash = Crypto.sha256Hex(token);
        jdbc.update("""
            INSERT INTO sys_refresh_token(id,user_id,token_hash,family_id,expires_at,ip,user_agent)
            VALUES(?,?,?,?,?,?,?)
            """, Crypto.uuid7(), userId, hash, familyId,
                Timestamp.valueOf(Times.now().plusSeconds(refreshTtlSeconds)), ip, truncate(userAgent, 255));
        return token;
    }

    @Transactional
    public MapWithRefresh refresh(String rawToken, String ip, String userAgent) {
        if (rawToken == null || rawToken.isBlank()) throw ApiException.unauthorized("缺少刷新凭证");
        String hash = Crypto.sha256Hex(rawToken);
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT r.id, r.user_id, r.family_id, r.revoked, r.expires_at,
                   u.id AS uid, u.tenant_id, u.username, u.display_name, u.status, sr.code AS role_code, t.name AS tenant_name
            FROM sys_refresh_token r
            JOIN sys_user u ON u.id = r.user_id
            JOIN sys_role sr ON sr.id = u.role_id
            LEFT JOIN tenant t ON t.id = u.tenant_id
            WHERE r.token_hash = ? AND u.deleted=0 AND sr.deleted=0
              AND (u.tenant_id IS NULL OR (t.deleted=0 AND t.status='ACTIVE'
                   AND (t.expires_at IS NULL OR t.expires_at>UTC_TIMESTAMP(3))))
            FOR UPDATE
            """, hash);
        if (rows.isEmpty()) throw ApiException.unauthorized("刷新凭证无效");
        Map<String, Object> r = rows.get(0);
        if (((Number) r.get("revoked")).intValue() == 1) throw ApiException.unauthorized("刷新凭证已失效");
        Object expiry = r.get("expires_at");
        LocalDateTime exp = expiry instanceof Timestamp timestamp ? timestamp.toLocalDateTime() : (LocalDateTime) expiry;
        if (!exp.isAfter(Times.now())) throw ApiException.unauthorized("刷新凭证已过期");
        if (((Number) r.get("status")).intValue() != 1) throw ApiException.forbidden("账号已被停用");

        jdbc.update("UPDATE sys_refresh_token SET revoked=1, revoked_at=? WHERE id=?", Timestamp.valueOf(Times.now()), r.get("id"));
        String newToken = createRefresh(String.valueOf(r.get("user_id")), ip, userAgent, String.valueOf(r.get("family_id")));
        String csrf = Crypto.randomToken(24);
        CurrentUser cu = new CurrentUser(String.valueOf(r.get("uid")), (String) r.get("tenant_id"),
                String.valueOf(r.get("username")), String.valueOf(r.get("display_name")), String.valueOf(r.get("role_code")), "USER", null);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("accessToken", jwtService.issueAccess(cu));
        body.put("expiresIn", jwtService.accessTtlSeconds());
        body.put("csrfToken", csrf);
        return new MapWithRefresh(body, newToken, csrf);
    }

    /** Small carrier so the controller can set the rotated cookie. */
    public static class MapWithRefresh extends LinkedHashMap<String, Object> {
        public final String refreshToken;
        public final String csrfToken;
        public MapWithRefresh(Map<String, Object> body, String refreshToken, String csrfToken) {
            super(body);
            this.refreshToken = refreshToken;
            this.csrfToken = csrfToken;
        }
    }

    @Transactional
    public void logout(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) return;
        String hash = Crypto.sha256Hex(rawToken);
        List<String> family = jdbc.query("SELECT family_id FROM sys_refresh_token WHERE token_hash=?",
                (rs, i) -> rs.getString(1), hash);
        if (!family.isEmpty()) {
            jdbc.update("UPDATE sys_refresh_token SET revoked=1, revoked_at=? WHERE family_id=? AND revoked=0",
                    Timestamp.valueOf(Times.now()), family.get(0));
        }
    }

    private record PasswordState(String hash, boolean mustChangePassword, String roleCode) {}

    @Transactional
    public void changePassword(CurrentUser cu, String currentPassword, String newPassword) {
        if (newPassword == null || newPassword.length() < 8 || newPassword.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
            throw ApiException.badRequest("VALIDATION_ERROR", "新密码长度需为 8-72 位");
        }
        PasswordState state;
        try {
            // Lock the persisted flag so concurrent first-time requests cannot bypass verification twice.
            state = jdbc.queryForObject("""
                SELECT u.password_hash, u.must_change_password, r.code AS role_code
                FROM sys_user u JOIN sys_role r ON r.id=u.role_id
                WHERE u.id=? AND u.deleted=0 AND u.status=1 AND r.deleted=0
                FOR UPDATE
                """, (rs, i) -> new PasswordState(rs.getString("password_hash"),
                    rs.getBoolean("must_change_password"), rs.getString("role_code")), cu.id());
        } catch (EmptyResultDataAccessException e) {
            throw ApiException.unauthorized("账号不存在或已停用");
        }
        if (state == null) throw ApiException.unauthorized("账号不存在或已停用");
        boolean initialStudentPassword = cu.student() && "STUDENT".equals(state.roleCode()) && state.mustChangePassword();
        if (!initialStudentPassword && (currentPassword == null || currentPassword.isBlank()
                || !passwordEncoder.matches(currentPassword, state.hash()))) {
            throw ApiException.badRequest("INVALID_CURRENT_PASSWORD", "当前密码不正确");
        }
        if (passwordEncoder.matches(newPassword, state.hash())) {
            throw ApiException.badRequest("VALIDATION_ERROR", "新密码不能与当前密码相同");
        }
        jdbc.update("UPDATE sys_user SET password_hash=?, must_change_password=0, failed_attempts=0, locked_until=NULL, password_updated_at=UTC_TIMESTAMP(3), updated_at=UTC_TIMESTAMP(3) WHERE id=?",
                passwordEncoder.encode(newPassword), cu.id());
        jdbc.update("UPDATE sys_refresh_token SET revoked=1, revoked_at=UTC_TIMESTAMP(3) WHERE user_id=? AND revoked=0", cu.id());
    }

    public Map<String, Object> me(CurrentUser cu) {
        UserRow u = jdbc.query("""
            SELECT u.id,u.tenant_id,u.username,u.display_name,u.password_hash,u.must_change_password,u.status,u.locked_until,
                   r.code AS role_code,t.name AS tenant_name
            FROM sys_user u JOIN sys_role r ON r.id=u.role_id LEFT JOIN tenant t ON t.id=u.tenant_id
            WHERE u.id=? AND u.deleted=0 AND u.status=1 AND r.deleted=0
              AND (u.tenant_id IS NULL OR (t.deleted=0 AND t.status='ACTIVE'
                   AND (t.expires_at IS NULL OR t.expires_at>UTC_TIMESTAMP(3))))
            """, (rs, i) -> map(rs), cu.id()).stream().findFirst()
                .orElseThrow(() -> ApiException.unauthorized("账号不存在"));
        if (cu.student()) {
            if (!"STUDENT".equals(u.roleCode())) throw ApiException.unauthorized("学生账号权限已变更，请重新登录");
            return Map.of("user", userView(u), "memberships", List.of(), "events", List.of());
        }
        List<Map<String, Object>> memberships = new ArrayList<>();
        jdbc.query("""
            SELECT em.event_id, e.name AS event_name, em.role_code
            FROM event_member em JOIN event e ON e.id=em.event_id AND e.tenant_id=em.tenant_id
            WHERE em.tenant_id=? AND em.user_id=? AND em.enabled=1 AND e.deleted=0
            """, rs -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("eventId", rs.getString("event_id"));
                m.put("eventName", rs.getString("event_name"));
                m.put("roleCode", rs.getString("role_code"));
                memberships.add(m);
            }, cu.tenantId(), cu.id());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("user", userView(u));
        out.put("memberships", memberships);
        out.put("events", eventsFor(cu));
        return out;
    }

    private List<Map<String, Object>> eventsFor(CurrentUser cu) {
        if (cu.platformAdmin()) {
            // Platform administrators have no tenant event context.
            return List.of();
        }
        String sql;
        Object[] args;
        if (cu.tenantAdmin()) {
            sql = """
                SELECT e.id,e.tenant_id,e.code,e.name,e.venue,e.starts_at,e.ends_at,e.status,
                       'TENANT_ADMIN' AS role_code,t.name AS tenant_name
                FROM event e JOIN tenant t ON t.id=e.tenant_id
                WHERE e.tenant_id=? AND e.deleted=0 ORDER BY e.starts_at DESC
                """;
            args = new Object[]{cu.tenantId()};
        } else {
            sql = """
                SELECT e.id,e.tenant_id,e.code,e.name,e.venue,e.starts_at,e.ends_at,e.status,
                       MIN(em.role_code) AS role_code,t.name AS tenant_name
                FROM event e JOIN tenant t ON t.id=e.tenant_id
                JOIN event_member em ON em.event_id=e.id AND em.tenant_id=e.tenant_id
                     AND em.user_id=? AND em.enabled=1
                WHERE e.tenant_id=? AND e.deleted=0
                GROUP BY e.id,e.tenant_id,e.code,e.name,e.venue,e.starts_at,e.ends_at,e.status,t.name
                ORDER BY e.starts_at DESC
                """;
            args = new Object[]{cu.id(), cu.tenantId()};
        }
        return jdbc.query(sql, (rs, i) -> {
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
            stats.put("total", jdbc.queryForObject(
                "SELECT COUNT(*) FROM participant WHERE event_id=? AND deleted=0", Long.class, eventId));
            stats.put("checkedIn", jdbc.queryForObject(
                "SELECT COUNT(*) FROM participant WHERE event_id=? AND deleted=0 AND checked_in=1", Long.class, eventId));
            m.put("stats", stats);
            return m;
        }, args);
    }

    public List<Map<String, Object>> platformTenants() {
        return jdbc.query("""
            SELECT t.id,t.code,t.name,t.plan,t.status,t.contact_name,t.contact_email,t.expires_at,
                   (SELECT COUNT(*) FROM sys_user u WHERE u.tenant_id=t.id AND u.deleted=0) AS user_count,
                   (SELECT COUNT(*) FROM event e WHERE e.tenant_id=t.id AND e.deleted=0) AS event_count,
                   (SELECT u.username FROM sys_user u JOIN sys_role r ON r.id=u.role_id
                     WHERE u.tenant_id=t.id AND r.code='TENANT_ADMIN' AND u.deleted=0 ORDER BY u.created_at LIMIT 1) AS admin_username,
                   (SELECT u.display_name FROM sys_user u JOIN sys_role r ON r.id=u.role_id
                     WHERE u.tenant_id=t.id AND r.code='TENANT_ADMIN' AND u.deleted=0 ORDER BY u.created_at LIMIT 1) AS admin_display_name,
                   (SELECT u.status FROM sys_user u JOIN sys_role r ON r.id=u.role_id
                     WHERE u.tenant_id=t.id AND r.code='TENANT_ADMIN' AND u.deleted=0 ORDER BY u.created_at LIMIT 1) AS admin_status
            FROM tenant t WHERE t.deleted=0 ORDER BY t.created_at
            """, (rs, i) -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", rs.getString("id")); m.put("code", rs.getString("code")); m.put("name", rs.getString("name"));
                m.put("plan", rs.getString("plan")); m.put("status", rs.getString("status"));
                m.put("contactName", rs.getString("contact_name")); m.put("contactEmail", rs.getString("contact_email"));
                Timestamp exp = rs.getTimestamp("expires_at");
                m.put("expiresAt", exp == null ? null : Times.iso(exp.toLocalDateTime()));
                m.put("userCount", rs.getLong("user_count")); m.put("eventCount", rs.getLong("event_count"));
                m.put("adminUsername", rs.getString("admin_username"));
                m.put("adminDisplayName", rs.getString("admin_display_name"));
                m.put("adminStatus", rs.getObject("admin_status"));
                return m;
            });
    }

    private static String truncate(String s, int max) { return s == null ? null : (s.length() > max ? s.substring(0, max) : s); }
}
