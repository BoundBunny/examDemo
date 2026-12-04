package com.lixu.ceremony.realtime;

import com.lixu.ceremony.event.Authz;
import com.lixu.ceremony.stage.StageService;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Durable Rabbit delivery with a database inbox. Clients still reconcile authoritative snapshots. */
@Component
public class RealtimeConsumer {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final StageService stage;
    private final RealtimePublisher realtime;

    public RealtimeConsumer(JdbcTemplate jdbc, TransactionTemplate tx, StageService stage, RealtimePublisher realtime) {
        this.jdbc = jdbc; this.tx = tx; this.stage = stage; this.realtime = realtime;
    }

    @RabbitListener(queues = RabbitConfig.REALTIME_QUEUE)
    public void receive(Message message) {
        String id = message.getMessageProperties().getMessageId();
        if (id == null) throw new org.springframework.amqp.AmqpRejectAndDontRequeueException("Outbox message ID required");
        String eventId = message.getMessageProperties().getHeader("eventId");
        String tenantId = message.getMessageProperties().getHeader("tenantId");
        tx.executeWithoutResult(status -> {
            int inserted = jdbc.update("""
                INSERT IGNORE INTO consumer_inbox(consumer_name,message_id,tenant_id,event_id)
                VALUES('realtime',?,?,?)
                """, id, tenantId, eventId);
            if (inserted == 0 || eventId == null) return;
            Authz.EventInfo event = new Authz.EventInfo(eventId,tenantId,null,null,null,null,0,0,0,null,null,null);
            realtime.stageChanged(tenantId,eventId,stage.snapshot(event));
            realtime.statsChanged(tenantId,eventId);
        });
    }
}
