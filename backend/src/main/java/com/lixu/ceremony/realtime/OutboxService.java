package com.lixu.ceremony.realtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lixu.ceremony.common.Crypto;
import com.lixu.ceremony.event.Authz;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.util.Map;

/** Transactional outbox writer. Must be called inside the same transaction as the business change. */
@Service
public class OutboxService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public OutboxService(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    public void append(Authz.EventInfo event, String commandId, String aggregateType, String aggregateId,
                       Long aggregateVersion, String eventType, String routingKey, Map<String, Object> payload) {
        try {
            jdbc.update("""
                INSERT INTO outbox_event(id,tenant_id,event_id,command_id,aggregate_type,aggregate_id,aggregate_version,
                  event_type,routing_key,payload,status,available_at)
                VALUES(?,?,?,?,?,?,?,?,?,?, 'NEW', ?)
                """, Crypto.uuid7(), event.tenantId(), event.id(), commandId, aggregateType, aggregateId,
                    aggregateVersion, eventType, routingKey, mapper.writeValueAsString(payload), Timestamp.valueOf(com.lixu.ceremony.common.Times.now()));
        } catch (Exception e) {
            throw new IllegalStateException("cannot append outbox event", e);
        }
    }
}
