package com.lixu.ceremony.event;

import com.lixu.ceremony.common.ApiException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.util.List;
import java.util.Map;

/**
 * P0-06 重扫（reentry）许可消费。
 *
 * 设计文档要求：批准不释放任何占位，只有"成功的重扫"才在同一事务内消费许可并重新占位。
 * 调用方（CheckinService.checkin / StageService.enqueue）在拿到获批 requestId 时，先调用本服务
 * 完成校验+消费，使本次业务写入（新 checkin_record / 新 stage_queue 占位）与新轮次同事务生效。
 *
 * 所有方法必须在 CommandService.execute 的业务事务内调用（同一 JdbcTemplate 事务）。
 */
@Service
public class ReentryConsumeService {
    private final JdbcTemplate jdbc;

    public ReentryConsumeService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 锁定并校验一条获批的重扫许可（SELECT ... FOR UPDATE）。校验全部通过后才允许消费。
     * 校验项：归属一致、存在、scope 匹配、状态=APPROVED、未过期、双基准轮次与参与者当前轮次一致、
     * consumed_command_id 为空（未被消费）。
     */
    public Map<String, Object> lockApproved(Authz.EventInfo event, String requestId, String scope,
                                            String participantId, int baseCheckinRound, int baseStageRound) {
        if (requestId == null || requestId.isBlank()) {
            throw ApiException.badRequest("REQUEST_ID_REQUIRED", "重扫操作必须提供获批的 requestId");
        }
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT id,participant_id,scope,status,base_checkin_round,base_stage_round,
                   consumed_command_id,expires_at
            FROM scan_reentry_request
            WHERE tenant_id=? AND event_id=? AND id=?
            FOR UPDATE
            """, event.tenantId(), event.id(), requestId);
        if (rows.isEmpty()) throw ApiException.notFound("REQUEST_NOT_FOUND", "找不到该重扫申请");
        Map<String, Object> r = rows.get(0);

        if (!participantId.equals(String.valueOf(r.get("participant_id")))) {
            throw ApiException.conflict("REQUEST_PARTICIPANT_MISMATCH", "重扫申请与本次扫码的参与者不匹配");
        }
        if (!scope.equals(String.valueOf(r.get("scope")))) {
            throw ApiException.conflict("REQUEST_SCOPE_MISMATCH",
                "CHECKIN".equals(scope) ? "该申请不是签到类重扫，不能用于重新签到" : "该申请不是舞台类重扫，不能用于重新入队");
        }
        String status = String.valueOf(r.get("status"));
        if (!"APPROVED".equals(status)) {
            throw ApiException.conflict("REQUEST_NOT_APPROVED", "重扫申请当前状态为 " + status + "，不可使用");
        }
        Object exp = r.get("expires_at");
        java.time.LocalDateTime expiry = exp instanceof Timestamp ts ? ts.toLocalDateTime()
            : exp instanceof java.time.LocalDateTime dt ? dt : null;
        if (expiry == null || !expiry.isAfter(com.lixu.ceremony.common.Times.now())) {
            throw ApiException.conflict("REQUEST_EXPIRED", "重扫申请已过期，请重新申请");
        }
        if (r.get("consumed_command_id") != null) {
            throw ApiException.conflict("REQUEST_ALREADY_CONSUMED", "重扫申请已被使用");
        }
        int reqBaseCheckin = ((Number) r.get("base_checkin_round")).intValue();
        int reqBaseStage = ((Number) r.get("base_stage_round")).intValue();
        if (reqBaseCheckin != baseCheckinRound) {
            throw ApiException.conflict("REQUEST_ROUND_MISMATCH", "签到轮次已变化，该重扫申请失效，请重新申请");
        }
        if (reqBaseStage != baseStageRound) {
            throw ApiException.conflict("REQUEST_ROUND_MISMATCH", "舞台轮次已变化，该重扫申请失效，请重新申请");
        }
        return r;
    }

    /**
     * 将许可标记为已消费。仅允许从 APPROVED 迁移到 CONSUMED：
     * 写 consumed_command_id/by/at（满足 ck_reentry_consumed 与 uk_reentry_command 唯一）。
     */
    public void consume(Authz.EventInfo event, String requestId, String commandId, String actorId) {
        Timestamp now = Timestamp.valueOf(com.lixu.ceremony.common.Times.now());
        int changed = jdbc.update("""
            UPDATE scan_reentry_request
            SET status='CONSUMED', consumed_command_id=?, consumed_by=?, consumed_at=?,
                decided_by=COALESCE(decided_by, ?), version=version+1
            WHERE tenant_id=? AND event_id=? AND id=? AND status='APPROVED' AND consumed_command_id IS NULL
            """, commandId, actorId, now, actorId, event.tenantId(), event.id(), requestId);
        if (changed == 0) {
            // 并发下另一事务抢先消费（ck_reentry_consumed / uk_reentry_command 兜底）
            throw ApiException.conflict("REQUEST_ALREADY_CONSUMED", "重扫申请已被使用");
        }
    }
}
