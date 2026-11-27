package com.lixu.ceremony.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JwtServiceTest {
    private JwtService service() {
        return new JwtService(new ObjectMapper(), "unit-test-jwt-secret-32-bytes-minimum", 900);
    }

    private CurrentUser user() {
        return new CurrentUser("uid-1", "tenant-1", "admin", "张主任", "TENANT_ADMIN", "USER", "event-1");
    }

    @Test
    void issueAndParseRoundTrip() {
        JwtService jwt = service();
        String token = jwt.issueAccess(user());
        assertNotNull(token);
        assertEquals(3, token.split("\\.").length);

        CurrentUser parsed = jwt.parse(token);
        assertNotNull(parsed);
        assertEquals("uid-1", parsed.id());
        assertEquals("tenant-1", parsed.tenantId());
        assertEquals("admin", parsed.username());
        assertEquals("TENANT_ADMIN", parsed.sysRole());
        assertEquals("event-1", parsed.eventId());
    }

    @Test
    void tamperedTokenIsRejected() {
        JwtService jwt = service();
        String token = jwt.issueAccess(user());
        String tampered = token.substring(0, token.length() - 2) + "aa";
        assertNull(jwt.parse(tampered));
        assertNull(jwt.parse("not-a-jwt"));
    }

    @Test
    void expiredTokenIsRejected() {
        JwtService shortLived = new JwtService(new ObjectMapper(), "unit-test-jwt-secret-32-bytes-minimum", -1);
        String token = shortLived.issueAccess(user());
        assertNull(shortLived.parse(token));
    }
}
