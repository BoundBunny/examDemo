package com.lixu.ceremony.auth;

/** Authenticated principal resolved from the access token. */
public record CurrentUser(
        String id,
        String tenantId,
        String username,
        String displayName,
        String sysRole,
        String tokenType,
        String eventId
) {
    public boolean platformAdmin() { return "PLATFORM_ADMIN".equals(sysRole); }
    public boolean tenantAdmin() { return "TENANT_ADMIN".equals(sysRole); }
    public boolean eventStaff() { return "EVENT_STAFF".equals(sysRole); }
    public boolean student() { return "STUDENT".equals(sysRole); }
    public boolean display() { return "DISPLAY".equals(tokenType); }
}
