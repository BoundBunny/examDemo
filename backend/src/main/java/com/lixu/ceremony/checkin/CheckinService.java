package com.lixu.ceremony.checkin;

import com.lixu.ceremony.auth.CurrentUser;
import com.lixu.ceremony.auth.SecurityUtils;
import com.lixu.ceremony.common.ApiException;
import com.lixu.ceremony.common.AuditService;
import com.lixu.ceremony.common.CommandService;
import com.lixu.ceremony.common.Crypto;
import com.lixu.ceremony.common.Times;
import com.lixu.ceremony.event.Authz;
import com.lixu.ceremony.participant.ParticipantService;
import com.lixu.ceremony.participant.QrService;
import com.lixu.ceremony.realtime.OutboxService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Service
public class CheckinService {
    private final JdbcTemplate jdbc;
    private final QrService qr;
    private final ParticipantService participants;
    private final CommandService commands;
    private final AuditService audit;
    private final OutboxService outbox;
    private final com.lixu.ceremony.event.ReentryConsumeService reentryConsume;

    public CheckinService(JdbcTemplate jdbc, QrService qr, ParticipantService participants,
                          CommandService commands, AuditService audit, OutboxService outbox,
                          com.lixu.ceremony.event.ReentryConsumeService reentryConsume) {
        this.jdbc = jdbc; this.qr = qr; this.participants = participants;
        this.commands = commands; this.audit = audit; this.outbox = outbox;
        this.reentryConsume = reentryConsume;
    }

    private static String tokenOrCode(String token, String code) {
        return token != null && !token.isBlank() ? token : (code == null ? "" : code);
    }

    public Map<String, Object> lookup(Authz.EventInfo event, String token, String code) {
        Map<String, Object> resolved = qr.resolve(event, tokenOrCode(token, code));
        String participantId = String.valueOf(resolved.get("participantId"));
        Map<String, Object> view = participants.get(event, participantId);
        return Map.of("participant", view, "method", resolved.get("method"));
    }

    public CommandService.Outcome checkin(Authz.EventInfo event, String idempotencyKey, String token,
                                          String code, String method) {
        return checkin(event, idempotencyKey, token, code, method, null);
    }

    /**
     * @param requestId 可选。CHECKIN 类重扫许可：首次签到不需要；对"已签到者重做签到"必须提供获批的 requestId，
     *                  本方法会在同一事务内校验、消费许可、作废旧签到并推进 checkin_round。
     */
    public CommandService.Outcome checkin(Authz.EventInfo event, String idempotencyKey, String token,
                                          String code, String method, String requestId) {
        String ref = tokenOrCode(token, code);
        java.util.Map<String, Object> reqObj = new java.util.LinkedHashMap<>();
        reqObj.put("ref", ref);
        reqObj.put("method", method == null ? "" : method);
        if (requestId != null && !requestId.isBlank()) reqObj.put("requestId", requestId);
        return commands.execute(event, "CHECKIN", idempotencyKey, reqObj,
            cmd -> {
                CurrentUser actor = SecurityUtils.current();
                Map<String, Object> resolved = qr.resolve(event, ref);
                String participantId = String.valueOf(resolved.get("participantId"));
                Map<String, Object> row = participants.load(event, participantId);
                int checkedIn = ((Number) row.get("checked_in")).intValue();
                int currentCheckinRound = ((Number) row.get("checkin_round")).intValue();
                int currentStageRound = ((Number) row.get("stage_round")).intValue();
                boolean reentry = requestId != null && !requestId.isBlank();
                if (checkedIn == 1 && !reentry) {
                    throw ApiException.conflict("ALREADY_CHECKED_IN", "该参与者已经签到，无需重复操作；如需重做请申请管理员重扫许可");
                }
                if (reentry && checkedIn != 1) {
                    throw ApiException.conflict("NOT_CHECKED_IN", "该参与者当前并未签到，无需重扫，请直接签到");
                }

                int checkinRound;
                Timestamp now = Timestamp.valueOf(Times.now());
                if (reentry) {
                    // 锁定+校验获批许可（轮次须与当前一致）
                    reentryConsume.lockApproved(event, requestId, "CHECKIN", participantId,
                        currentCheckinRound, currentStageRound);
                    // 作废旧的有效签到（释放 uk_checkin_valid），推进轮次
                    jdbc.update("""
                        UPDATE checkin_record SET status='VOID', voided_by_request_id=?, voided_at=?
                        WHERE tenant_id=? AND event_id=? AND participant_id=? AND status='VALID'
                        """, requestId, now, event.tenantId(), event.id(), participantId);
                    checkinRound = currentCheckinRound + 1;
                    int bumped = jdbc.update("""
                        UPDATE participant SET checkin_round=checkin_round+1, checked_in=0, checked_in_at=NULL,
                          checked_in_by=NULL, version=version+1, updated_by=?, updated_at=?
                        WHERE tenant_id=? AND event_id=? AND id=? AND checkin_round=?
                        """, actor.id(), now, event.tenantId(), event.id(), participantId, currentCheckinRound);
                    if (bumped != 1) throw ApiException.conflict("CONCURRENT_CHECKIN", "签到轮次已被并发修改，请重试");
                } else {
                    checkinRound = currentCheckinRound;
                }

                String checkinId = Crypto.uuid7();
                String resolvedMethod = method != null && !method.isBlank() ? method : String.valueOf(resolved.get("method"));
                if (!List.of("QR", "MANUAL").contains(resolvedMethod)) resolvedMethod = "QR";
                jdbc.update("""
                    INSERT INTO checkin_record(id,tenant_id,event_id,participant_id,checkin_round,status,
                      checked_in_at,checked_in_by,method,command_id,authorized_by_request_id)
                    VALUES(?,?,?,?,?, 'VALID', ?,?,?,?,?)
                    """, checkinId, event.tenantId(), event.id(), participantId, checkinRound, now, actor.id(),
                    resolvedMethod, cmd.id(), reentry ? requestId : null);
                int upd = jdbc.update("""
                    UPDATE participant SET checked_in=1, checked_in_at=?, checked_in_by=?, version=version+1,
                      updated_by=?, updated_at=? WHERE tenant_id=? AND event_id=? AND id=? AND checked_in=0
                    """, now, actor.id(), actor.id(), now, event.tenantId(), event.id(), participantId);
                if (upd != 1) throw ApiException.conflict("CONCURRENT_CHECKIN", "签到状态已被并发修改，请重试");
                if (reentry) {
                    reentryConsume.consume(event, requestId, cmd.id(), actor.id());
                }
                Integer admission = jdbc.queryForObject("SELECT COUNT(*) FROM stage_queue WHERE tenant_id=? AND event_id=? AND participant_id=? AND released_by_request_id IS NULL",
                    Integer.class, event.tenantId(), event.id(), participantId);
                // A CHECKIN permit never grants another stage admission, including after DONE.
                boolean autoQueue = settingsQueueOnCheckin(event.settingsJson()) && (admission == null || admission == 0);
                if (autoQueue) {
                    enqueueWaiting(event, participantId, checkinId, checkinRound,
                        currentStageRound, cmd.id(), actor.id());
                }
                audit.success(event, "CHECKIN", "PARTICIPANT", participantId, participantId, "OK",
                    Map.of("method", resolvedMethod, "checkinRound", checkinRound, "reentry", reentry));
                outbox.append(event, cmd.id(), "PARTICIPANT", participantId, (long) checkinRound,
                    "event.checkin.completed", "event.checkin.completed",
                    Map.of("participantId", participantId, "name", row.get("name"), "checkedInAt", Times.iso(Times.now())));
                Map<String, Object> view = participants.get(event, participantId);
                Map<String, Object> out = new java.util.LinkedHashMap<>();
                out.put("commandId", cmd.id());
                out.put("participant", view);
                out.put("checkedInAt", Times.iso(now.toLocalDateTime()));
                out.put("autoQueued", autoQueue);
                out.put("reentry", reentry);
                return out;
            });
    }

    private void enqueueWaiting(Authz.EventInfo event, String participantId, String checkinId, int checkinRound,
                                int stageRound, String commandId, String actorId) {
        Integer max = jdbc.queryForObject(
            "SELECT COALESCE(MAX(queue_position),0) FROM stage_queue WHERE event_id=? AND status='WAITING'",
            Integer.class, event.id());
        long position = (max == null ? 0 : max) + 1;
        Timestamp now = Timestamp.valueOf(Times.now());
        jdbc.update("""
            INSERT INTO stage_queue(id,tenant_id,event_id,participant_id,checkin_record_id,checkin_round,stage_round,
              status,queue_position,queued_at,enqueued_by,command_id)
            VALUES(?,?,?,?,?,?,?, 'WAITING', ?,?,?,?)
            """, Crypto.uuid7(), event.tenantId(), event.id(), participantId, checkinId, checkinRound, stageRound,
            position, now, actorId, commandId);
        jdbc.update("UPDATE participant SET stage_status='WAITING', version=version+1 WHERE id=?", participantId);
        jdbc.update("UPDATE event SET queue_version=queue_version+1, state_version=state_version+1, updated_at=? WHERE id=?",
            now, event.id());
    }

    private boolean settingsQueueOnCheckin(String settingsJson) {
        try {
            return settingsJson != null && "ON_CHECKIN".equals(new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(settingsJson).path("queueEntryMode").asText());
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new IllegalStateException("Invalid persisted event settings", ex);
        }
    }
}
