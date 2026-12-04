package com.lixu.ceremony.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lixu.ceremony.common.Crypto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Minimal HS256 JWT implementation (no external JWT dependency), with a compact
 * claim set: sub/uid/tid/uname/name/role/typ/exp.
 */
@Service
public class JwtService {
    private final ObjectMapper mapper;
    private final byte[] secret;
    private final long accessTtlSeconds;

    public JwtService(ObjectMapper mapper,
                      @Value("${lixu.jwt.secret}") String secret,
                      @Value("${lixu.jwt.access-ttl-seconds:900}") long accessTtlSeconds) {
        this.mapper = mapper;
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.accessTtlSeconds = accessTtlSeconds;
    }

    public String issueAccess(CurrentUser user) {
        return issue(user, accessTtlSeconds);
    }

    public String issueDisplay(CurrentUser user) { return issue(user, 12 * 60 * 60); }

    private String issue(CurrentUser user, long ttlSeconds) {
        Map<String, Object> header = Map.of("alg", "HS256", "typ", "JWT");
        long now = Instant.now().getEpochSecond();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sub", user.id());
        payload.put("uid", user.id());
        payload.put("tid", user.tenantId());
        payload.put("uname", user.username());
        payload.put("name", user.displayName());
        payload.put("role", user.sysRole());
        payload.put("typ", user.tokenType() == null ? "USER" : user.tokenType());
        if (user.eventId() != null) payload.put("eid", user.eventId());
        payload.put("iat", now);
        payload.put("exp", now + ttlSeconds);
        try {
            String h = b64(mapper.writeValueAsBytes(header));
            String p = b64(mapper.writeValueAsBytes(payload));
            String body = h + "." + p;
            String sig = b64(hmac(body.getBytes(StandardCharsets.UTF_8)));
            return body + "." + sig;
        } catch (Exception e) {
            throw new IllegalStateException("cannot issue token", e);
        }
    }

    public long accessTtlSeconds() { return accessTtlSeconds; }

    public CurrentUser parse(String token) {
        try {
            String[] parts = token.split("\\.");
            if (parts.length != 3) return null;
            String body = parts[0] + "." + parts[1];
            String expected = b64(hmac(body.getBytes(StandardCharsets.UTF_8)));
            if (!Crypto.constantTimeEquals(expected, parts[2])) return null;
            Map<?, ?> claims = mapper.readValue(Base64.getUrlDecoder().decode(parts[1]), Map.class);
            long exp = ((Number) claims.get("exp")).longValue();
            if (Instant.now().getEpochSecond() >= exp) return null;
            return new CurrentUser(
                    str(claims.get("uid")),
                    str(claims.get("tid")),
                    str(claims.get("uname")),
                    str(claims.get("name")),
                    str(claims.get("role")),
                    claims.get("typ") == null ? "USER" : str(claims.get("typ")),
                    claims.get("eid") == null ? null : str(claims.get("eid"))
            );
        } catch (Exception e) {
            return null;
        }
    }

    private byte[] hmac(byte[] data) throws Exception {
        javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec(secret, "HmacSHA256"));
        return mac.doFinal(data);
    }

    private static String b64(byte[] b) { return Base64.getUrlEncoder().withoutPadding().encodeToString(b); }
    private static String str(Object o) { return o == null ? null : String.valueOf(o); }
}
