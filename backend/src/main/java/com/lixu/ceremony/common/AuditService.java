package com.lixu.ceremony.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lixu.ceremony.auth.CurrentUser;
import com.lixu.ceremony.auth.SecurityUtils;
import com.lixu.ceremony.event.Authz;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Map;

@Service
public class AuditService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public AuditService(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    public void success(Authz.EventInfo event, String action, String targetType, String targetId,
                        String participantId, String resultCode, Map<String, Object> detail) {
        write(event, action, targetType, targetId, participantId, "SUCCESS", resultCode, detail);
    }

    public void rejected(Authz.EventInfo event, String action, String targetType, String targetId,
                         String participantId, String resultCode, Map<String, Object> detail) {
        write(event, action, targetType, targetId, participantId, "REJECTED", resultCode, detail);
    }

    private void write(Authz.EventInfo event, String action, String targetType, String targetId,
                       String participantId, String outcome, String resultCode, Map<String, Object> detail) {
        CurrentUser actor = SecurityUtils.current();
        String ip = null, ua = null;
        try {
            ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (attrs != null) {
                HttpServletRequest req = attrs.getRequest();
                ip = req.getRemoteAddr();
                ua = req.getHeader("User-Agent");
            }
        } catch (RuntimeException ignored) {}
        jdbc.update("""
            INSERT INTO audit_log(id,scope_kind,tenant_id,event_id,actor_id,actor_name,role_code,participant_id,
              trace_id,action,target_type,outcome,result_code,target_id,detail,ip,user_agent,command_id)
            VALUES(?,'EVENT',?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """, Crypto.uuid7(), event.tenantId(), event.id(), actor.id(), actor.displayName(), actor.sysRole(),
                participantId, MDC.get("traceId"), action, targetType, outcome, resultCode, targetId,
                toJson(detail), ip, ua == null ? null : (ua.length() > 255 ? ua.substring(0, 255) : ua), MDC.get("commandId"));
    }

    private String toJson(Map<String, Object> detail) {
        if (detail == null || detail.isEmpty()) return null;
        try { return mapper.writeValueAsString(detail); } catch (Exception e) { return null; }
    }
}
