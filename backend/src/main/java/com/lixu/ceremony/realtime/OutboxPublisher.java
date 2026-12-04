package com.lixu.ceremony.realtime;

import com.lixu.ceremony.common.Crypto;
import com.lixu.ceremony.common.Times;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.MessageDeliveryMode;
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

    public OutboxPublisher(JdbcTemplate jdbc, RabbitTemplate rabbit) {
        this.jdbc = jdbc; this.rabbit = rabbit;
    }

    @Scheduled(fixedDelayString = "${lixu.outbox.poll-ms:500}")
    public void poll() {
        // A process can die after claiming a message. Recover expired leases on every relay instance.
        jdbc.update("""
            UPDATE outbox_event SET status='RETRY',lock_token=NULL,locked_until=NULL,available_at=?
            WHERE status='SENDING' AND locked_until<=?
            """, Timestamp.valueOf(Times.now()), Timestamp.valueOf(Times.now()));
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
                WHERE id=? AND status IN ('NEW','RETRY') AND available_at<=?
                """, lock, Timestamp.valueOf(Times.now().plusSeconds(30)), id, Timestamp.valueOf(Times.now()));
            if (claimed == 0) continue;
            try {
                String payload = String.valueOf(row.get("payload"));
                MessageProperties properties = new MessageProperties();
                properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
                properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                properties.setMessageId(id);
                properties.setHeader("eventId", row.get("event_id"));
                properties.setHeader("tenantId", row.get("tenant_id"));
                CorrelationData correlation = new CorrelationData(id + ":" + lock);
                rabbit.send(RabbitConfig.EXCHANGE, String.valueOf(row.get("routing_key")),
                    new Message(payload.getBytes(java.nio.charset.StandardCharsets.UTF_8), properties), correlation);
                var confirmation = correlation.getFuture().get(5, java.util.concurrent.TimeUnit.SECONDS);
                if (!confirmation.isAck() || correlation.getReturned() != null) {
                    throw new IllegalStateException("Broker did not confirm routed delivery");
                }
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

    private static String truncate(String s) {
        if (s == null) return null;
        return s.length() > 500 ? s.substring(0, 500) : s;
    }
}
