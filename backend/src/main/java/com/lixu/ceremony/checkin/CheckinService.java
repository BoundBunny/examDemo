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

    public CheckinService(JdbcTemplate jdbc, QrService qr, ParticipantService participants,
                          CommandService commands, AuditService audit, OutboxService outbox) {
        this.jdbc = jdbc; this.qr = qr; this.participants = participants;
        this.commands = commands; this.audit = audit; this.outbox = outbox;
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
        String ref = tokenOrCode(token, code);
        return commands.execute(event, "CHECKIN", idempotencyKey, Map.of("ref", ref),
            cmd -> {
                CurrentUser actor = SecurityUtils.current();
                Map<String, Object> resolved = qr.resolve(event, ref);
                String participantId = String.valueOf(resolved.get("participantId"));
                Map<String, Object> row = participants.load(event, participantId);
                int checkedIn = ((Number) row.get("checked_in")).intValue();
                if (checkedIn == 1) {
                    throw ApiException.conflict("ALREADY_CHECKED_IN", "该参与者已经签到，无需重复操作");
                }
                int checkinRound = ((Number) row.get("checkin_round")).intValue();
                String checkinId = Crypto.uuid7();
                String resolvedMethod = method != null && !method.isBlank() ? method : String.valueOf(resolved.get("method"));
                if (!List.of("QR", "MANUAL").contains(resolvedMethod)) resolvedMethod = "QR";
                Timestamp now = Timestamp.valueOf(Times.now());
                jdbc.update("""
                    INSERT INTO checkin_record(id,tenant_id,event_id,participant_id,checkin_round,status,
                      checked_in_at,checked_in_by,method,command_id)
                    VALUES(?,?,?,?,?, 'VALID', ?,?,?,?)
                    """, checkinId, event.tenantId(), event.id(), participantId, checkinRound, now, actor.id(),
                    resolvedMethod, cmd.id());
                jdbc.update("""
                    UPDATE participant SET checked_in=1, checked_in_at=?, checked_in_by=?, version=version+1,
                      updated_by=?, updated_at=? WHERE id=? AND checked_in=0
                    """, now, actor.id(), actor.id(), now, participantId);
                boolean autoQueue = settingsQueueOnCheckin(event.settingsJson());
                if (autoQueue) {
                    enqueueWaiting(event, participantId, checkinId, checkinRound,
                        ((Number) row.get("stage_round")).intValue(), cmd.id(), actor.id());
                }
                audit.success(event, "CHECKIN", "PARTICIPANT", participantId, participantId, "OK",
                    Map.of("method", resolvedMethod, "checkinRound", checkinRound));
                outbox.append(event, cmd.id(), "PARTICIPANT", participantId, (long) checkinRound,
                    "event.checkin.completed", "event.checkin.completed",
                    Map.of("participantId", participantId, "name", row.get("name"), "checkedInAt", Times.iso(Times.now())));
                Map<String, Object> view = participants.get(event, participantId);
                Map<String, Object> out = new java.util.LinkedHashMap<>();
                out.put("commandId", cmd.id());
                out.put("participant", view);
                out.put("checkedInAt", Times.iso(now.toLocalDateTime()));
                out.put("autoQueued", autoQueue);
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
        return settingsJson != null && settingsJson.contains("\"ON_CHECKIN\"");
    }
}
