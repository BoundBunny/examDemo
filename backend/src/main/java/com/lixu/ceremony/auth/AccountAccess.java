package com.lixu.ceremony.auth;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Access JWTs cannot outlive a disabled/deleted account or tenant. */
@Component
public class AccountAccess {
    private final JdbcTemplate jdbc;
    public AccountAccess(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public boolean active(CurrentUser user) {
        if (user.display()) {
            Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM event e JOIN tenant t ON t.id=e.tenant_id
                WHERE e.id=? AND e.tenant_id=? AND e.deleted=0 AND t.deleted=0 AND t.status='ACTIVE'
                  AND (t.expires_at IS NULL OR t.expires_at>UTC_TIMESTAMP(3))
                """,Integer.class,user.eventId(),user.tenantId());
            return count != null && count == 1;
        }
        Integer count = jdbc.queryForObject("""
            SELECT COUNT(*) FROM sys_user u JOIN sys_role r ON r.id=u.role_id AND r.deleted=0
            LEFT JOIN tenant t ON t.id=u.tenant_id
            WHERE u.id=? AND u.deleted=0 AND u.status=1 AND r.code=? AND u.tenant_id <=> ?
              AND (u.tenant_id IS NULL OR (t.deleted=0 AND t.status='ACTIVE'
                AND (t.expires_at IS NULL OR t.expires_at>UTC_TIMESTAMP(3))))
            """,Integer.class,user.id(),user.sysRole(),user.tenantId());
        return count != null && count == 1;
    }
}
