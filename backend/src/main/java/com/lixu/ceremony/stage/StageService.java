package com.lixu.ceremony.stage;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class StageService {
    private final JdbcTemplate jdbc;
    private final QrService qr;
    private final ParticipantService participants;
    private final CommandService commands;
    private final AuditService audit;
    private final OutboxService outbox;
    private final ObjectMapper mapper;
    private final com.lixu.ceremony.event.ReentryConsumeService reentryConsume;

    public StageService(JdbcTemplate jdbc, QrService qr, ParticipantService participants,
                        CommandService commands, AuditService audit, OutboxService outbox, ObjectMapper mapper,
                        com.lixu.ceremony.event.ReentryConsumeService reentryConsume) {
        this.jdbc = jdbc; this.qr = qr; this.participants = participants;
        this.commands = commands; this.audit = audit; this.outbox = outbox; this.mapper = mapper;
        this.reentryConsume = reentryConsume;
    }

    public CommandService.Outcome enqueue(Authz.EventInfo event, String idempotencyKey, String token, String code) {
        return enqueue(event, idempotencyKey, token, code, null);
    }

    /**
     * @param requestId 可选。STAGE_QUEUE 类重扫许可：正常入队不需要；对"已完成/已上台/未释放队列记录"者重新入队，
     *                  必须提供获批的 requestId，本方法会在同一事务内释放旧队列占位、推进 stage_round 并消费许可。
     */
    public CommandService.Outcome enqueue(Authz.EventInfo event, String idempotencyKey, String token, String code, String requestId) {
        String ref = token != null && !token.isBlank() ? token : (code == null ? "" : code);
        java.util.Map<String, Object> reqObj = new java.util.LinkedHashMap<>();
        reqObj.put("ref", ref);
        if (requestId != null && !requestId.isBlank()) reqObj.put("requestId", requestId);
        return commands.execute(event, "STAGE_ENQUEUE", idempotencyKey, reqObj,
            cmd -> {
                CurrentUser actor = SecurityUtils.current();
                Map<String, Object> resolved = qr.resolve(event, ref);
                String participantId = String.valueOf(resolved.get("participantId"));
                Map<String, Object> p = participants.load(event, participantId);
                if (((Number) p.get("checked_in")).intValue() != 1) {
                    throw ApiException.conflict("NOT_CHECKED_IN", "该参与者尚未签到，不能加入舞台队列");
                }
                boolean reentry = requestId != null && !requestId.isBlank();
                List<Map<String, Object>> open = jdbc.queryForList("""
                    SELECT id,status FROM stage_queue
                    WHERE tenant_id=? AND event_id=? AND participant_id=? AND released_by_request_id IS NULL AND deleted=0
                    """, event.tenantId(), event.id(), participantId);
                int currentStageRound = ((Number) p.get("stage_round")).intValue();
                int currentCheckinRound = ((Number) p.get("checkin_round")).intValue();
                Timestamp now = Timestamp.valueOf(Times.now());

                if (!open.isEmpty() && !reentry) {
                    String st = String.valueOf(open.get(0).get("status"));
                    switch (st) {
                        case "WAITING" -> throw ApiException.conflict("ALREADY_QUEUED", "该参与者已在等候队列中");
                        case "ON_STAGE" -> throw ApiException.conflict("ALREADY_ON_STAGE", "该参与者正在台上");
                        case "DONE" -> throw ApiException.conflict("ALREADY_DONE", "该参与者已完成上台；如需重新上台请申请管理员重扫许可");
                        default -> throw ApiException.conflict("ALREADY_QUEUED", "该参与者已有未释放的队列记录，需管理员审批重扫");
                    }
                }

                int checkinRound;
                int stageRound;
                if (reentry) {
                    if (open.isEmpty()) {
                        throw ApiException.conflict("NO_OPEN_QUEUE", "该参与者没有需要释放的队列记录，无需重扫，请直接入队");
                    }
                    // 锁定+校验获批许可（双基准轮次须与当前一致）
                    reentryConsume.lockApproved(event, requestId, "STAGE_QUEUE", participantId,
                        currentCheckinRound, currentStageRound);
                    // 释放旧队列占位（释放 uk_stage_admission），标记 released_by_request_id
                    for (Map<String, Object> item : open) {
                        jdbc.update("""
                            UPDATE stage_queue SET released_by_request_id=?, released_at=?,
                              status=CASE WHEN status='DONE' THEN 'DONE' ELSE 'CANCELLED' END,
                              queue_position=NULL, version=version+1
                            WHERE tenant_id=? AND event_id=? AND id=?
                            """, requestId, now, event.tenantId(), event.id(), item.get("id"));
                    }
                    stageRound = currentStageRound + 1;
                    int bumped = jdbc.update("""
                        UPDATE participant SET stage_round=stage_round+1, stage_status='WAITING', version=version+1
                        WHERE tenant_id=? AND event_id=? AND id=? AND stage_round=?
                        """, event.tenantId(), event.id(), participantId, currentStageRound);
                    if (bumped != 1) throw ApiException.conflict("CONCURRENT_ENQUEUE", "舞台轮次已被并发修改，请重试");
                    // 重新取有效签到（重扫签到后轮次已更新，需与当前有效签到一致）
                    List<Map<String, Object>> ci2 = jdbc.queryForList("""
                        SELECT id,checkin_round FROM checkin_record
                        WHERE tenant_id=? AND event_id=? AND participant_id=? AND status='VALID'
                        """, event.tenantId(), event.id(), participantId);
                    if (ci2.isEmpty()) throw ApiException.conflict("NOT_CHECKED_IN", "找不到有效的签到记录");
                    checkinRound = ((Number) ci2.get(0).get("checkin_round")).intValue();
                } else {
                    List<Map<String, Object>> ci = jdbc.queryForList("""
                        SELECT id,checkin_round FROM checkin_record
                        WHERE tenant_id=? AND event_id=? AND participant_id=? AND status='VALID'
                        """, event.tenantId(), event.id(), participantId);
                    if (ci.isEmpty()) throw ApiException.conflict("NOT_CHECKED_IN", "找不到有效的签到记录");
                    checkinRound = ((Number) ci.get(0).get("checkin_round")).intValue();
                    stageRound = currentStageRound;
                }

                String checkinId;
                {
                    List<Map<String, Object>> ci = jdbc.queryForList("""
                        SELECT id FROM checkin_record
                        WHERE tenant_id=? AND event_id=? AND participant_id=? AND status='VALID'
                        """, event.tenantId(), event.id(), participantId);
                    if (ci.isEmpty()) throw ApiException.conflict("NOT_CHECKED_IN", "找不到有效的签到记录");
                    checkinId = String.valueOf(ci.get(0).get("id"));
                }
                Integer max = jdbc.queryForObject(
                    "SELECT COALESCE(MAX(queue_position),0) FROM stage_queue WHERE event_id=? AND status='WAITING'",
                    Integer.class, event.id());
                long position = (max == null ? 0 : max) + 1;
                String queueId = Crypto.uuid7();
                jdbc.update("""
                    INSERT INTO stage_queue(id,tenant_id,event_id,participant_id,checkin_record_id,checkin_round,
                      stage_round,status,queue_position,queued_at,enqueued_by,command_id,authorized_by_request_id)
                    VALUES(?,?,?,?,?,?,?, 'WAITING', ?,?,?,?,?)
                    """, queueId, event.tenantId(), event.id(), participantId, checkinId, checkinRound, stageRound,
                    position, now, actor.id(), cmd.id(), reentry ? requestId : null);
                jdbc.update("UPDATE participant SET stage_status='WAITING', version=version+1 WHERE tenant_id=? AND event_id=? AND id=?",
                    event.tenantId(), event.id(), participantId);
                if (reentry) {
                    reentryConsume.consume(event, requestId, cmd.id(), actor.id());
                }
                bumpVersions(event.id(), true, reentry && open.stream().anyMatch(item -> "ON_STAGE".equals(item.get("status"))), now);
                audit.success(event, "STAGE_ENQUEUE", "PARTICIPANT", participantId, participantId, "OK",
                    Map.of("queuePosition", position, "reentry", reentry));
                outbox.append(event, cmd.id(), "STAGE_QUEUE", queueId, position, "event.stage.changed",
                    "event.stage.changed", Map.of("participantId", participantId, "name", p.get("name")));
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("queueItemId", queueId);
                out.put("position", position);
                out.put("queuePosition", position);
                out.put("reentry", reentry);
                out.put("participant", participants.get(event, participantId));
                return out;
            });
    }

    public CommandService.Outcome callNext(Authz.EventInfo event, String idempotencyKey) {
        return commands.execute(event, "STAGE_CALL_NEXT", idempotencyKey, Map.of("op", "callNext"),
            cmd -> {
                CurrentUser actor = SecurityUtils.current();
                Integer onStage = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM stage_queue WHERE tenant_id=? AND event_id=? AND status='ON_STAGE'",
                    Integer.class, event.tenantId(), event.id());
                if (onStage != null && onStage > 0) {
                    throw ApiException.conflict("NEED_COMPLETE", "当前有人正在台上，请先确认完成上台");
                }
                List<Map<String, Object>> next = jdbc.queryForList("""
                    SELECT id,participant_id FROM stage_queue
                    WHERE tenant_id=? AND event_id=? AND status='WAITING' AND deleted=0
                    ORDER BY queue_position ASC, id ASC LIMIT 1 FOR UPDATE
                    """, event.tenantId(), event.id());
                if (next.isEmpty()) throw ApiException.conflict("EMPTY_QUEUE", "等候队列为空");
                String queueId = String.valueOf(next.get(0).get("id"));
                String participantId = String.valueOf(next.get(0).get("participant_id"));
                Timestamp now = Timestamp.valueOf(Times.now());
                jdbc.update("""
                    UPDATE stage_queue SET status='ON_STAGE', queue_position=NULL, called_at=?, called_by=?,
                      version=version+1 WHERE id=?
                    """, now, actor.id(), queueId);
                jdbc.update("UPDATE participant SET stage_status='ON_STAGE', version=version+1 WHERE id=?", participantId);
                bumpVersions(event.id(), true, true, now);
                audit.success(event, "STAGE_CALL_NEXT", "PARTICIPANT", participantId, participantId, "OK", Map.of());
                outbox.append(event, cmd.id(), "STAGE_QUEUE", queueId, null, "event.stage.changed",
                    "event.stage.changed", Map.of("participantId", participantId, "action", "CALL_NEXT"));
                return snapshotInternal(event);
            });
    }

    public CommandService.Outcome complete(Authz.EventInfo event, String idempotencyKey, String queueItemId) {
        return commands.execute(event, "STAGE_COMPLETE", idempotencyKey, Map.of("queueItemId", queueItemId),
            cmd -> {
                CurrentUser actor = SecurityUtils.current();
                List<Map<String, Object>> rows = jdbc.queryForList("""
                    SELECT id,participant_id FROM stage_queue
                    WHERE tenant_id=? AND event_id=? AND id=? AND status='ON_STAGE'
                    """, event.tenantId(), event.id(), queueItemId);
                if (rows.isEmpty()) throw ApiException.conflict("NOT_ON_STAGE", "该参与者当前不在台上");
                String participantId = String.valueOf(rows.get(0).get("participant_id"));
                Timestamp now = Timestamp.valueOf(Times.now());
                jdbc.update("""
                    UPDATE stage_queue SET status='DONE', done_at=?, completed_by=?, version=version+1 WHERE id=?
                    """, now, actor.id(), queueItemId);
                jdbc.update("UPDATE participant SET stage_status='DONE', version=version+1 WHERE id=?", participantId);
                bumpVersions(event.id(), true, true, now);
                audit.success(event, "STAGE_COMPLETE", "PARTICIPANT", participantId, participantId, "OK", Map.of());
                outbox.append(event, cmd.id(), "STAGE_QUEUE", queueItemId, null, "event.stage.changed",
                    "event.stage.changed", Map.of("participantId", participantId, "action", "COMPLETE"));
                return snapshotInternal(event);
            });
    }

    public CommandService.Outcome dequeue(Authz.EventInfo event, String idempotencyKey, String queueItemId) {
        return commands.execute(event, "STAGE_DEQUEUE", idempotencyKey, Map.of("queueItemId", queueItemId),
            cmd -> {
                List<String> ids = jdbc.queryForList("SELECT participant_id FROM stage_queue WHERE tenant_id=? AND event_id=? AND id=?",
                    String.class, event.tenantId(), event.id(), queueItemId);
                if (ids.isEmpty()) throw ApiException.conflict("NOT_WAITING", "只能移出等候中的参与者");
                String participantId = ids.get(0);
                int changed = jdbc.update("""
                    UPDATE stage_queue SET status='CANCELLED', queue_position=NULL, cancelled_at=?, version=version+1
                    WHERE tenant_id=? AND event_id=? AND id=? AND status='WAITING'
                    """, Timestamp.valueOf(Times.now()), event.tenantId(), event.id(), queueItemId);
                if (changed == 0) throw ApiException.conflict("NOT_WAITING", "只能移出等候中的参与者");
                jdbc.update("UPDATE participant SET stage_status='CANCELLED',version=version+1 WHERE tenant_id=? AND event_id=? AND id=?",
                    event.tenantId(), event.id(), participantId);
                bumpVersions(event.id(), true, false, Timestamp.valueOf(Times.now()));
                queueChanged(event, cmd, queueItemId, participantId, "DEQUEUE");
                return snapshotInternal(event);
            });
    }

    public CommandService.Outcome cancelCurrent(Authz.EventInfo event, String idempotencyKey, String queueItemId) {
        return commands.execute(event,"STAGE_CANCEL",idempotencyKey,Map.of("queueItemId",queueItemId),cmd -> {
            List<String> ids = jdbc.queryForList("SELECT participant_id FROM stage_queue WHERE tenant_id=? AND event_id=? AND id=? AND status='ON_STAGE'",
                String.class,event.tenantId(),event.id(),queueItemId);
            if (ids.isEmpty()) throw ApiException.conflict("NOT_ON_STAGE","该参与者当前不在台上");
            String participantId=ids.get(0);
            Timestamp now=Timestamp.valueOf(Times.now());
            jdbc.update("UPDATE stage_queue SET status='CANCELLED',cancelled_at=?,version=version+1 WHERE tenant_id=? AND event_id=? AND id=? AND status='ON_STAGE'",
                now,event.tenantId(),event.id(),queueItemId);
            jdbc.update("UPDATE participant SET stage_status='CANCELLED',version=version+1 WHERE tenant_id=? AND event_id=? AND id=?",
                event.tenantId(),event.id(),participantId);
            bumpVersions(event.id(),true,true,now);
            queueChanged(event,cmd,queueItemId,participantId,"CANCEL");
            return snapshotInternal(event);
        });
    }

    public CommandService.Outcome skip(Authz.EventInfo event, String idempotencyKey, String queueItemId) {
        return commands.execute(event, "STAGE_SKIP", idempotencyKey, Map.of("queueItemId", queueItemId),
            cmd -> {
                CurrentUser actor = SecurityUtils.current();
                Timestamp now = Timestamp.valueOf(Times.now());
                List<Map<String, Object>> rows = jdbc.queryForList("""
                    SELECT id,participant_id FROM stage_queue
                    WHERE tenant_id=? AND event_id=? AND id=? AND status='WAITING'
                    """, event.tenantId(), event.id(), queueItemId);
                if (rows.isEmpty()) throw ApiException.conflict("NOT_WAITING", "只能跳过等候中的参与者");
                String participantId = String.valueOf(rows.get(0).get("participant_id"));
                jdbc.update("""
                    UPDATE stage_queue SET status='SKIPPED', queue_position=NULL, skipped_at=?, skipped_by=?,
                      version=version+1 WHERE id=?
                    """, now, actor.id(), queueItemId);
                jdbc.update("UPDATE participant SET stage_status='SKIPPED', version=version+1 WHERE tenant_id=? AND event_id=? AND id=?",
                    event.tenantId(), event.id(), participantId);
                bumpVersions(event.id(), true, false, now);
                queueChanged(event, cmd, queueItemId, participantId, "SKIP");
                return snapshotInternal(event);
            });
    }

    public CommandService.Outcome resume(Authz.EventInfo event, String idempotencyKey, String queueItemId) {
        return commands.execute(event, "STAGE_RESUME", idempotencyKey, Map.of("queueItemId", queueItemId),
            cmd -> {
                CurrentUser actor = SecurityUtils.current();
                Timestamp now = Timestamp.valueOf(Times.now());
                List<Map<String, Object>> rows = jdbc.queryForList("""
                    SELECT id,participant_id FROM stage_queue
                    WHERE tenant_id=? AND event_id=? AND id=? AND status='SKIPPED'
                    """, event.tenantId(), event.id(), queueItemId);
                if (rows.isEmpty()) throw ApiException.conflict("NOT_SKIPPED", "只能恢复已跳过的参与者");
                String participantId = String.valueOf(rows.get(0).get("participant_id"));
                Integer max = jdbc.queryForObject(
                    "SELECT COALESCE(MAX(queue_position),0) FROM stage_queue WHERE event_id=? AND status='WAITING'",
                    Integer.class, event.id());
                long position = (max == null ? 0 : max) + 1;
                jdbc.update("""
                    UPDATE stage_queue SET status='WAITING', queue_position=?, resumed_at=?, version=version+1
                    WHERE id=?
                    """, position, now, queueItemId);
                jdbc.update("UPDATE participant SET stage_status='WAITING', version=version+1 WHERE tenant_id=? AND event_id=? AND id=?",
                    event.tenantId(), event.id(), participantId);
                bumpVersions(event.id(), true, false, now);
                queueChanged(event, cmd, queueItemId, participantId, "RESUME");
                return snapshotInternal(event);
            });
    }

    /** P1-02: move a waiting item one slot up/down, using a positive parking slot for the two-phase swap. */
    public CommandService.Outcome move(Authz.EventInfo event, String idempotencyKey, String queueItemId, String direction) {
        String dir = direction == null ? "" : direction.trim().toUpperCase();
        if (!dir.equals("UP") && !dir.equals("DOWN")) {
            throw ApiException.badRequest("VALIDATION_ERROR", "direction 必须为 UP 或 DOWN");
        }
        return commands.execute(event, "STAGE_MOVE", idempotencyKey,
            Map.of("queueItemId", queueItemId, "direction", dir),
            cmd -> {
                jdbc.queryForObject("SELECT id FROM event WHERE id=? FOR UPDATE", String.class, event.id());
                List<Map<String, Object>> rows = jdbc.queryForList("""
                    SELECT id,participant_id,queue_position FROM stage_queue
                    WHERE tenant_id=? AND event_id=? AND id=? AND status='WAITING' AND deleted=0 FOR UPDATE
                    """, event.tenantId(), event.id(), queueItemId);
                if (rows.isEmpty()) throw ApiException.conflict("NOT_WAITING", "只能调整等候中的参与者");
                long pos = ((Number) rows.get(0).get("queue_position")).longValue();
                String participantId = String.valueOf(rows.get(0).get("participant_id"));
                List<Map<String, Object>> nb = dir.equals("UP")
                    ? jdbc.queryForList("""
                        SELECT id,queue_position FROM stage_queue
                        WHERE tenant_id=? AND event_id=? AND status='WAITING' AND deleted=0 AND queue_position<?
                        ORDER BY queue_position DESC LIMIT 1 FOR UPDATE
                        """, event.tenantId(), event.id(), pos)
                    : jdbc.queryForList("""
                        SELECT id,queue_position FROM stage_queue
                        WHERE tenant_id=? AND event_id=? AND status='WAITING' AND deleted=0 AND queue_position>?
                        ORDER BY queue_position ASC LIMIT 1 FOR UPDATE
                        """, event.tenantId(), event.id(), pos);
                if (nb.isEmpty()) return snapshotInternal(event);
                long npos = ((Number) nb.get(0).get("queue_position")).longValue();
                String neighbourId = String.valueOf(nb.get(0).get("id"));
                Long parking = jdbc.queryForObject(
                    "SELECT COALESCE(MAX(queue_position),0)+1000000 FROM stage_queue WHERE event_id=?",
                    Long.class, event.id());
                jdbc.update("UPDATE stage_queue SET queue_position=?, version=version+1 WHERE id=?", parking, queueItemId);
                jdbc.update("UPDATE stage_queue SET queue_position=?, version=version+1 WHERE id=?", pos, neighbourId);
                jdbc.update("UPDATE stage_queue SET queue_position=?, version=version+1 WHERE id=?", npos, queueItemId);
                Timestamp now = Timestamp.valueOf(Times.now());
                bumpVersions(event.id(), true, false, now);
                audit.success(event, "STAGE_MOVE", "PARTICIPANT", participantId, participantId, "OK",
                    Map.of("direction", dir, "from", pos, "to", npos));
                outbox.append(event, cmd.id(), "STAGE_QUEUE", queueItemId, npos, "event.stage.changed",
                    "event.stage.changed", Map.of("participantId", participantId, "action", "MOVE"));
                return snapshotInternal(event);
            });
    }

    private void queueChanged(Authz.EventInfo event, CommandService.Cmd cmd, String queueId, String participantId, String action) {
        audit.success(event, "STAGE_" + action, "PARTICIPANT", participantId, participantId, "OK", Map.of());
        outbox.append(event, cmd.id(), "STAGE_QUEUE", queueId, null, "event.stage.changed",
            "event.stage.changed", Map.of("participantId", participantId, "action", action));
    }

    private void bumpVersions(String eventId, boolean queue, boolean stage, Timestamp now) {
        jdbc.update("""
            UPDATE event SET queue_version=queue_version+?, stage_version=stage_version+?, state_version=state_version+1,
              updated_at=? WHERE id=?
            """, queue ? 1 : 0, stage ? 1 : 0, now, eventId);
    }

    @org.springframework.transaction.annotation.Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Map<String, Object> snapshot(Authz.EventInfo event) {
        return snapshotInternal(event);
    }

    private Map<String, Object> snapshotInternal(Authz.EventInfo event) {
        Map<String, Object> ev = jdbc.queryForMap(
            "SELECT state_version,queue_version,stage_version,settings FROM event WHERE id=?", event.id());
        int previewLimit = previewLimit(String.valueOf(ev.get("settings")));

        Map<String, Object> current = null;
        List<Map<String, Object>> cur = jdbc.queryForList("""
            SELECT q.id AS queue_item_id,q.participant_id,q.stage_round,p.name,p.code,p.college,p.program,p.photo_asset_key
            FROM stage_queue q JOIN participant p
              ON p.tenant_id=q.tenant_id AND p.event_id=q.event_id AND p.id=q.participant_id
            WHERE q.tenant_id=? AND q.event_id=? AND q.status='ON_STAGE'
            """, event.tenantId(), event.id());
        if (!cur.isEmpty()) current = currentView(cur.get(0));

        List<Map<String, Object>> preview = new ArrayList<>();
        List<Map<String, Object>> waiting = jdbc.queryForList("""
            SELECT q.id AS queue_item_id,q.participant_id,q.queue_position,q.queued_at,
                   p.name,p.code,p.college,p.program
            FROM stage_queue q JOIN participant p
              ON p.tenant_id=q.tenant_id AND p.event_id=q.event_id AND p.id=q.participant_id
            WHERE q.tenant_id=? AND q.event_id=? AND q.status='WAITING' AND q.deleted=0
            ORDER BY q.queue_position ASC, q.id ASC LIMIT ?
            """, event.tenantId(), event.id(), previewLimit);
        int idx = 1;
        Timestamp nowTs = Timestamp.valueOf(Times.now());
        for (Map<String, Object> r : waiting) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("queueItemId", r.get("queue_item_id"));
            item.put("participantId", r.get("participant_id"));
            item.put("position", idx++);
            item.put("status", "WAITING");
            item.put("name", r.get("name"));
            item.put("code", r.get("code"));
            item.put("college", r.get("college"));
            item.put("program", r.get("program"));
            Timestamp queuedAt = toTs(r.get("queued_at"));
            item.put("joinedAt", queuedAt == null ? null : Times.iso(queuedAt.toLocalDateTime()));
            item.put("waitedSeconds", queuedAt == null ? 0 : Math.max(0, (nowTs.getTime() - queuedAt.getTime()) / 1000));
            preview.add(item);
        }

        Map<String, Object> counts = jdbc.queryForMap("""
            SELECT COUNT(*) AS total,
                   COALESCE(SUM(checked_in=1),0) AS checked_in,
                   COALESCE(SUM(stage_status='WAITING'),0) AS waiting,
                   COALESCE(SUM(stage_status='ON_STAGE'),0) AS on_stage,
                   COALESCE(SUM(stage_status='DONE'),0) AS done
            FROM participant WHERE tenant_id=? AND event_id=? AND deleted=0
            """, event.tenantId(), event.id());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("tenantId", event.tenantId());
        out.put("eventId", event.id());
        out.put("stateVersion", ((Number) ev.get("state_version")).longValue());
        out.put("queueVersion", ((Number) ev.get("queue_version")).longValue());
        out.put("stageVersion", ((Number) ev.get("stage_version")).longValue());
        out.put("generatedAt", Times.iso(Times.now()));
        out.put("current", current);
        out.put("preview", preview);
        out.put("waitingTotal", ((Number) counts.get("waiting")).intValue());
        out.put("completedTotal", ((Number) counts.get("done")).intValue());
        out.put("participantTotal", ((Number) counts.get("total")).intValue());
        out.put("checkedInTotal", ((Number) counts.get("checked_in")).intValue());
        return out;
    }

    private Map<String, Object> currentView(Map<String, Object> r) {
        Map<String, Object> current = new LinkedHashMap<>();
        current.put("queueItemId", r.get("queue_item_id"));
        current.put("participantId", r.get("participant_id"));
        current.put("stageRound", r.get("stage_round"));
        current.put("name", r.get("name"));
        current.put("code", r.get("code"));
        current.put("college", r.get("college"));
        current.put("program", r.get("program"));
        Object photo = r.get("photo_asset_key");
        current.put("photoUrl", photo == null ? null : "/api/files/" + photo);
        return current;
    }

    private static Timestamp toTs(Object value) {
        if (value instanceof Timestamp t) return t;
        if (value instanceof LocalDateTime l) return Timestamp.from(l.toInstant(ZoneOffset.UTC));
        return null;
    }

    private int previewLimit(String settingsJson) {
        try {
            Map<?, ?> s = mapper.readValue(settingsJson, Map.class);
            Object v = s.get("displayPreviewLimit");
            return v == null ? 5 : Math.max(0, Math.min(10, ((Number) v).intValue()));
        } catch (Exception e) {
            return 5;
        }
    }
}
