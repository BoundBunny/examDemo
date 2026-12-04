package com.lixu.ceremony.event;

import com.lixu.ceremony.auth.CurrentUser;
import com.lixu.ceremony.auth.SecurityUtils;
import com.lixu.ceremony.common.ApiException;
import com.lixu.ceremony.common.AuditService;
import com.lixu.ceremony.common.Crypto;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;

@Service
public class EventCreationService {
    private final JdbcTemplate jdbc;
    private final Authz authz;
    private final AuditService audit;

    public EventCreationService(JdbcTemplate jdbc, Authz authz, AuditService audit) {
        this.jdbc = jdbc;
        this.authz = authz;
        this.audit = audit;
    }

    public record CreateRequest(String code, String name, String venue,
                                OffsetDateTime startsAt, OffsetDateTime endsAt) {}

    @Transactional
    public Map<String, Object> create(CreateRequest request) {
        CurrentUser actor = SecurityUtils.current();
        if (!actor.tenantAdmin() || actor.display() || actor.tenantId() == null || actor.tenantId().isBlank()) {
            throw ApiException.forbidden("仅院校管理员可为本院校创建活动");
        }
        if (request == null) throw ApiException.badRequest("VALIDATION_ERROR", "请填写活动信息");
        String code = request.code() == null ? "" : request.code().trim();
        String name = request.name() == null ? "" : request.name().trim();
        String venue = request.venue() == null ? null : request.venue().trim();
        if (!code.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,63}")) {
            throw ApiException.badRequest("VALIDATION_ERROR", "活动编码须为 1–64 位字母、数字、下划线或短横线，且以字母或数字开头");
        }
        if (name.isEmpty() || name.length() > 128) {
            throw ApiException.badRequest("VALIDATION_ERROR", "请填写活动名称，长度不超过 128 个字符");
        }
        if (venue != null && venue.length() > 255) {
            throw ApiException.badRequest("VALIDATION_ERROR", "活动场地长度不超过 255 个字符");
        }
        Timestamp startsAt = timestamp(request.startsAt());
        Timestamp endsAt = timestamp(request.endsAt());
        if (startsAt != null && endsAt != null && endsAt.before(startsAt)) {
            throw ApiException.badRequest("VALIDATION_ERROR", "结束时间不能早于开始时间");
        }
        String id = Crypto.uuid7();
        try {
            // Status, settings and version counters use the schema's valid defaults.
            jdbc.update("""
                INSERT INTO event(id,tenant_id,code,name,venue,starts_at,ends_at,created_by,updated_by)
                VALUES(?,?,?,?,?,?,?,?,?)
                """, id, actor.tenantId(), code, name, venue == null || venue.isEmpty() ? null : venue,
                    startsAt, endsAt, actor.id(), actor.id());
        } catch (DuplicateKeyException ex) {
            throw ApiException.conflict("EVENT_CODE_EXISTS", "本院校已存在相同活动编码，请更换编码");
        }
        Authz.EventInfo event = authz.requireTenantAdmin(id);
        audit.success(event, "EVENT_CREATE", "EVENT", id, null, "CREATED", Map.of("code", code, "name", name));
        return authz.eventView(event);
    }

    private static Timestamp timestamp(OffsetDateTime value) {
        if (value == null) return null;
        var utc = value.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
        if (utc.getYear() < 1000 || utc.getYear() > 9999) {
            throw ApiException.badRequest("VALIDATION_ERROR", "活动时间须在 1000–9999 年之间");
        }
        return Timestamp.valueOf(utc);
    }
}
