package com.lixu.ceremony.realtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lixu.ceremony.common.Crypto;
import com.lixu.ceremony.common.Times;
import com.lixu.ceremony.event.Authz;
import com.lixu.ceremony.stage.StageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * P0-07 outbox relay: lease NEW/RETRY rows, publish to RabbitMQ and the STOMP topics,
 * then mark SENT. Retries use exponential backoff and eventually DEAD.
 */
@Component
public class OutboxPublisher {
    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    private final JdbcTemplate jdbc;
    private final RabbitTemplate rabbit;
    private final RealtimePublisher realtime;
    private final StageService stageService;
    private final ObjectMapper mapper;

    public OutboxPublisher(JdbcTemplate jdbc, RabbitTemplate rabbit, RealtimePublisher realtime,
                           ObjectProvider<StageService> stageService, ObjectMapper mapper) {
        this.jdbc = jdbc; this.rabbit = rabbit; this.realtime = realtime;
        this.stageService = stageService.getObject(); this.mapper = mapper;
    }

    @Scheduled(fixedDelayString = "${lixu.outbox.poll-ms:500}")
    public void poll() {
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT id,tenant_id,event_id,event_type,routing_key,payload,retry_count
            FROM outbox_event
            WHERE status IN ('NEW','RETRY') AND available_at<=?
            ORDER BY created_at ASC LIMIT 20
            """, Timestamp.valueOf(Times.now()));
        for (Map<String, Object> row : rows) {
            String id = String.valueOf(row.get("id"));
            String lock = Crypto.uuid7();
            int claimed = jdbc.update("""
                UPDATE outbox_event SET status='SENDING', lock_token=?, locked_until=?
                WHERE id=? AND status IN ('NEW','RETRY')
                """, lock, Timestamp.valueOf(Times.now().plusSeconds(30)), id);
            if (claimed == 0) continue;
            try {
                String payload = String.valueOf(row.get("payload"));
                rabbit.convertAndSend(RabbitConfig.EXCHANGE, String.valueOf(row.get("routing_key")), payload);
                publishRealtime(row);
                jdbc.update("""
                    UPDATE outbox_event SET status='SENT', sent_at=?, lock_token=NULL, locked_until=NULL
                    WHERE id=? AND lock_token=?
                    """, Timestamp.valueOf(Times.now()), id, lock);
            } catch (Exception ex) {
                int retry = ((Number) row.get("retry_count")).intValue() + 1;
                boolean dead = retry >= 6;
                jdbc.update("""
                    UPDATE outbox_event SET status=?, retry_count=?, last_error=?, available_at=?,
                      lock_token=NULL, locked_until=NULL WHERE id=? AND lock_token=?
                    """, dead ? "DEAD" : "RETRY", retry, truncate(ex.getMessage()), 
                    Timestamp.valueOf(Times.now().plusSeconds(Math.min(300, 5L * (1L << Math.min(retry, 6))))),
                    id, lock);
                log.warn("outbox {} publish failed (attempt {}): {}", id, retry, ex.getMessage());
            }
        }
    }

    private void publishRealtime(Map<String, Object> row) {
        Object eventIdObj = row.get("event_id");
        if (eventIdObj == null) return;
        String eventId = String.valueOf(eventIdObj);
        try {
            Authz.EventInfo e = new Authz.EventInfo(eventId, String.valueOf(row.get("tenant_id")), null, null,
                null, null, 0, 0, 0, null, null, null);
            // Snapshot needs the real event row for settings/versions; reload through stage service's snapshot.
            Map<String, Object> snap = stageService.snapshot(e);
            realtime.stageChanged(String.valueOf(row.get("tenant_id")), eventId, snap);
            realtime.statsChanged(String.valueOf(row.get("tenant_id")), eventId);
        } catch (RuntimeException ex) {
            log.debug("realtime publish skipped: {}", ex.getMessage());
        }
    }

    private static String truncate(String s) {
        if (s == null) return null;
        return s.length() > 500 ? s.substring(0, 500) : s;
    }
}
