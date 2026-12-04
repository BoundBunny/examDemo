package com.lixu.ceremony.participant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.lixu.ceremony.auth.CurrentUser;
import com.lixu.ceremony.auth.SecurityUtils;
import com.lixu.ceremony.common.ApiException;
import com.lixu.ceremony.common.Crypto;
import com.lixu.ceremony.common.Times;
import com.lixu.ceremony.event.Authz;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class QrService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final String keyId;
    private final String secret;

    public QrService(JdbcTemplate jdbc, ObjectMapper mapper,
                     @Value("${lixu.qr.key-id:k1}") String keyId,
                     @Value("${lixu.qr.hmac-secret}") String secret) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.keyId = keyId;
        this.secret = secret;
    }

    /** Reconstruct the exact signed token from its stored canonical payload. */
    public String tokenOf(String canonicalPayload) {
        String body = Crypto.base64Url(canonicalPayload.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String mac = Crypto.hmacSha256Base64Url(secret, canonicalPayload.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return body + "." + mac;
    }

    @org.springframework.transaction.annotation.Transactional
    public void ensureActive(Authz.EventInfo event, String participantId) {
        jdbc.queryForObject("SELECT id FROM participant WHERE tenant_id=? AND event_id=? AND id=? AND deleted=0 FOR UPDATE",
            String.class,event.tenantId(),event.id(),participantId);
        Integer count = jdbc.queryForObject("""
            SELECT COUNT(*) FROM participant_qr
            WHERE tenant_id=? AND event_id=? AND participant_id=? AND status='ACTIVE' AND deleted=0
            """, Integer.class, event.tenantId(), event.id(), participantId);
        if (count != null && count > 0) return;
        issue(event, participantId);
    }

    public Map<String, Object> issue(Authz.EventInfo event, String participantId) {
        CurrentUser actor = SecurityUtils.current();
        Integer maxVersion = jdbc.queryForObject("""
            SELECT COALESCE(MAX(token_version),0) FROM participant_qr WHERE participant_id=?
            """, Integer.class, participantId);
        int version = (maxVersion == null ? 0 : maxVersion) + 1;
        LocalDateTime expires = Times.now().plusDays(30);
        long exp = expires.toEpochSecond(java.time.ZoneOffset.UTC);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("kid", keyId);
        payload.put("tid", event.tenantId());
        payload.put("eid", event.id());
        payload.put("pid", participantId);
        payload.put("v", version);
        payload.put("n", Crypto.randomToken(18));
        payload.put("exp", exp);
        String canonical;
        try {
            canonical = mapper.writeValueAsString(payload);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        String token = tokenOf(canonical);
        String hash = Crypto.sha256Hex(token);
        jdbc.update("""
            INSERT INTO participant_qr(id,tenant_id,event_id,participant_id,token_hash,token_version,
              signing_key_id,canonical_payload,status,expires_at,issued_by)
            VALUES(?,?,?,?,?,?,?,?, 'ACTIVE', ?, ?)
            """, Crypto.uuid7(), event.tenantId(), event.id(), participantId, hash, version,
            keyId, canonical, java.sql.Timestamp.valueOf(expires), actor.id());
        return Map.of("token", token, "tokenVersion", version, "expiresAt", Times.iso(expires));
    }

    public Map<String, Object> reissue(Authz.EventInfo event, String participantId) {
        jdbc.update("""
            UPDATE participant_qr SET status='REVOKED', revoked_at=?
            WHERE tenant_id=? AND event_id=? AND participant_id=? AND status='ACTIVE'
            """, java.sql.Timestamp.valueOf(Times.now()), event.tenantId(), event.id(), participantId);
        return issue(event, participantId);
    }

    /** Resolve scanned payload: signed token first, then raw participant code. */
    public Map<String, Object> resolve(Authz.EventInfo event, String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) throw ApiException.badRequest("INVALID_CODE", "二维码或编号不能为空");
        if (value.contains(".")) {
            String[] parts = value.split("\\.", 2);
            String canonical;
            try {
                canonical = new String(Crypto.decodeBase64Url(parts[0]), java.nio.charset.StandardCharsets.UTF_8);
            } catch (Exception e) {
                throw ApiException.badRequest("INVALID_CODE", "二维码内容无法解析");
            }
            String expected = Crypto.hmacSha256Base64Url(secret, canonical.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            if (!Crypto.constantTimeEquals(expected, parts[1])) {
                throw ApiException.badRequest("INVALID_CODE", "二维码签名无效");
            }
            Map<?, ?> payload;
            try {
                payload = mapper.readValue(canonical, Map.class);
            } catch (Exception e) {
                throw ApiException.badRequest("INVALID_CODE", "二维码内容无法解析");
            }
            if (!event.id().equals(String.valueOf(payload.get("eid")))
                    || !event.tenantId().equals(String.valueOf(payload.get("tid")))) {
                throw ApiException.badRequest("QR_WRONG_EVENT", "该二维码不属于当前活动");
            }
            String tokenHash = Crypto.sha256Hex(value);
            List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT participant_id,status FROM participant_qr
                WHERE tenant_id=? AND event_id=? AND token_hash=?
                """, event.tenantId(), event.id(), tokenHash);
            if (rows.isEmpty()) throw ApiException.badRequest("INVALID_CODE", "二维码不存在或已失效");
            if (!"ACTIVE".equals(rows.get(0).get("status"))) {
                throw ApiException.badRequest("QR_REVOKED", "二维码已被补发替换，请使用最新二维码");
            }
            return Map.of("participantId", rows.get(0).get("participant_id").toString(), "method", "QR");
        }
        return Map.of("participantId", findByCode(event, value), "method", "MANUAL");
    }

    private String findByCode(Authz.EventInfo event, String code) {
        List<String> ids = jdbc.queryForList("""
            SELECT id FROM participant WHERE tenant_id=? AND event_id=? AND code=? AND deleted=0
            """, String.class, event.tenantId(), event.id(), code);
        if (ids.isEmpty()) throw ApiException.notFound("PARTICIPANT_NOT_FOUND", "找不到该编号的参与者");
        return ids.get(0);
    }

    /** Student reads must never create, rotate or repair a credential. */
    public byte[] pngReadOnly(Authz.EventInfo event, String participantId, int size) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT canonical_payload,signing_key_id,token_hash,expires_at FROM participant_qr
            WHERE tenant_id=? AND event_id=? AND participant_id=? AND status='ACTIVE' AND deleted=0
            """, event.tenantId(), event.id(), participantId);
        if (rows.isEmpty()) throw ApiException.conflict("QR_NOT_ISSUED", "二维码尚未签发，请联系管理员");
        Map<String, Object> row = rows.get(0);
        Object storedExpiry = row.get("expires_at");
        LocalDateTime expires = storedExpiry instanceof java.sql.Timestamp timestamp ? timestamp.toLocalDateTime()
                : storedExpiry instanceof LocalDateTime dateTime ? dateTime : null;
        if (expires == null || !expires.isAfter(Times.now())) {
            throw ApiException.conflict("QR_EXPIRED", "二维码已过期，请联系管理员补发");
        }
        if (!keyId.equals(row.get("signing_key_id"))) {
            throw ApiException.conflict("QR_KEY_UNAVAILABLE", "二维码签名密钥不可用，请联系管理员");
        }
        String token = tokenOf(String.valueOf(row.get("canonical_payload")));
        if (!Crypto.constantTimeEquals(Crypto.sha256Hex(token), String.valueOf(row.get("token_hash")))) {
            throw ApiException.conflict("QR_INTEGRITY_ERROR", "二维码校验失败，请联系管理员");
        }
        return renderPng(token, size);
    }

    @org.springframework.transaction.annotation.Transactional
    public byte[] png(Authz.EventInfo event, String participantId, int size) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT canonical_payload FROM participant_qr
            WHERE tenant_id=? AND event_id=? AND participant_id=? AND status='ACTIVE' AND deleted=0
            """, event.tenantId(), event.id(), participantId);
        if (rows.isEmpty()) {
            ensureActive(event, participantId);
            rows = jdbc.queryForList("""
                SELECT canonical_payload FROM participant_qr
                WHERE tenant_id=? AND event_id=? AND participant_id=? AND status='ACTIVE' AND deleted=0
                """, event.tenantId(), event.id(), participantId);
        }
        String token = tokenOf(String.valueOf(rows.get(0).get("canonical_payload")));
        return renderPng(token, size);
    }

    private byte[] renderPng(String token, int size) {
        try {
            int dimension = Math.max(128, Math.min(size, 1024));
            BitMatrix matrix = new QRCodeWriter().encode(token, BarcodeFormat.QR_CODE, dimension, dimension);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            MatrixToImageWriter.writeToStream(matrix, "PNG", out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("cannot render qr", e);
        }
    }
}
