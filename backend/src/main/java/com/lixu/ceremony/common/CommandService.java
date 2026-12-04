package com.lixu.ceremony.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lixu.ceremony.auth.CurrentUser;
import com.lixu.ceremony.auth.SecurityUtils;
import com.lixu.ceremony.event.Authz;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * P0-04: writes every command result, business row, audit and outbox row in ONE local
 * transaction, and returns the first terminal result for repeated idempotency keys.
 */
@Service
public class CommandService {
    private static final Pattern UUID_RE = Pattern.compile("^[0-9a-fA-F-]{36}$");
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final ObjectMapper mapper;
    private final ObjectMapper requestMapper;

    public CommandService(JdbcTemplate jdbc, TransactionTemplate tx, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.mapper = mapper;
        this.requestMapper = mapper.copy().configure(com.fasterxml.jackson.databind.SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
    }

    public record Cmd(String id, Authz.EventInfo event, CurrentUser actor) {}

    public record Outcome(int httpStatus, Object body) {}

    public Outcome execute(Authz.EventInfo event, String operation, String idempotencyKey,
                           Object request, Function<Cmd, Map<String, Object>> business) {
        if (idempotencyKey == null || !UUID_RE.matcher(idempotencyKey).matches()) {
            throw ApiException.badRequest("IDEMPOTENCY_KEY_REQUIRED", "写命令必须提供合法的 UUID Idempotency-Key 请求头");
        }
        CurrentUser actor = SecurityUtils.current();
        String requestHash = hash(request);
        return tx.execute(status -> {
            // Acquire before command insertion/FK locks: consistent event -> child lock ordering.
            jdbc.queryForObject("SELECT id FROM event WHERE tenant_id=? AND id=? FOR UPDATE",
                String.class, event.tenantId(), event.id());
            String commandId = Crypto.uuid7();
            try {
                jdbc.update("""
                    INSERT INTO command_result(id,scope_kind,tenant_id,event_id,actor_id,operation,idempotency_key,request_hash,status)
                    VALUES(?,'EVENT',?,?,?,?,?,?, 'IN_PROGRESS')
                    """, commandId, event.tenantId(), event.id(), actor.id(), operation, idempotencyKey, requestHash);
            } catch (DuplicateKeyException duplicate) {
                List<Map<String, Object>> existing = jdbc.queryForList("""
                    SELECT id,request_hash,status,http_status,response_body FROM command_result
                    WHERE scope_key=? AND actor_id=? AND operation=? AND idempotency_key=?
                    """, event.id(), actor.id(), operation, idempotencyKey);
                if (existing.isEmpty()) throw ApiException.conflict("CONFLICT", "命令冲突，请重试");
                Map<String, Object> row = existing.get(0);
                if (!requestHash.equals(row.get("request_hash"))) {
                    throw ApiException.conflict("IDEMPOTENCY_CONFLICT", "相同幂等键被用于不同请求内容");
                }
                String st = String.valueOf(row.get("status"));
                if ("IN_PROGRESS".equals(st)) {
                    throw ApiException.conflict("COMMAND_IN_PROGRESS", "命令仍在处理中，请稍后查询结果");
                }
                return new Outcome(((Number) row.get("http_status")).intValue(), readJson((String) row.get("response_body")));
            }

            // One lock order for every event command: event -> participant/queue/request.
            // This also serializes MAX(position)+1 and concurrent call-next operations per event.
            Cmd cmd = new Cmd(commandId, event, actor);
            Object businessSavepoint = status.createSavepoint();
            String previousCommand = org.slf4j.MDC.get("commandId");
            org.slf4j.MDC.put("commandId", commandId);
            try {
                Map<String, Object> result = business.apply(cmd);
                status.releaseSavepoint(businessSavepoint);
                Map<String, Object> body = ApiResponse.data(result);
                finish(commandId, "SUCCEEDED", 200, "OK", body);
                return new Outcome(200, body);
            } catch (ApiException ex) {
                // Keep the first rejection result, but discard ALL partial business/audit/outbox writes.
                status.rollbackToSavepoint(businessSavepoint);
                status.releaseSavepoint(businessSavepoint);
                Map<String, Object> error = new LinkedHashMap<>();
                error.put("error", Map.of("code", ex.code(), "message", ex.getMessage()));
                error.put("traceId", org.slf4j.MDC.get("traceId"));
                int http = ex.status().value();
                // deterministic business rejections are persisted as first results
                finish(commandId, "REJECTED", http, ex.code(), error);
                auditRejection(event, cmd, operation, ex.code(), ex.getMessage());
                return new Outcome(http, error);
            } finally {
                if (previousCommand == null) org.slf4j.MDC.remove("commandId");
                else org.slf4j.MDC.put("commandId", previousCommand);
            }
        });
    }

    private void finish(String commandId, String status, int http, String code, Object body) {
        jdbc.update("""
            UPDATE command_result SET status=?, http_status=?, result_code=?, response_body=?, completed_at=?
            WHERE id=? AND status='IN_PROGRESS'
            """, status, http, code, writeJson(body), Timestamp.valueOf(Times.now()), commandId);
    }

    private void auditRejection(Authz.EventInfo event, Cmd cmd, String operation, String code, String message) {
        try {
            jdbc.update("""
                INSERT INTO audit_log(id,scope_kind,tenant_id,event_id,actor_id,actor_name,role_code,command_id,trace_id,action,target_type,outcome,result_code,detail)
                VALUES(?,'EVENT',?,?,?,?,?,?,?,?, 'COMMAND','REJECTED',?,?)
                """, Crypto.uuid7(), event.tenantId(), event.id(), cmd.actor().id(), cmd.actor().displayName(),
                    cmd.actor().sysRole(), cmd.id(), org.slf4j.MDC.get("traceId"), operation, code,
                    writeJson(Map.of("message", message == null ? "" : message)));
        } catch (RuntimeException ignored) {
            // audit must not change the business outcome
        }
    }

    private String hash(Object request) {
        try {
            return Crypto.sha256Hex(requestMapper.writeValueAsString(request));
        } catch (Exception e) {
            throw new IllegalStateException("cannot hash request", e);
        }
    }

    private String writeJson(Object o) {
        try { return mapper.writeValueAsString(o); } catch (Exception e) { throw new IllegalStateException(e); }
    }

    @SuppressWarnings("unchecked")
    private Object readJson(String json) {
        try { return mapper.readValue(json, Map.class); } catch (Exception e) { return Map.of(); }
    }
}
