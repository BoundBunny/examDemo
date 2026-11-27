package com.lixu.ceremony.realtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class RealtimePublisher {
    private final SimpMessagingTemplate messagingTemplate;
    private final ObjectMapper mapper;

    public RealtimePublisher(SimpMessagingTemplate messagingTemplate, ObjectMapper mapper) {
        this.messagingTemplate = messagingTemplate;
        this.mapper = mapper;
    }

    public void publish(String topic, Object payload) {
        try {
            messagingTemplate.convertAndSend(topic, mapper.writeValueAsString(payload));
        } catch (Exception ignored) {
            // realtime delivery is best-effort; authoritative snapshots are always re-fetched
        }
    }

    public void stageChanged(String tenantId, String eventId, Object snapshot) {
        publish("/topic/tenant/" + tenantId + "/event/" + eventId + "/stage.current", snapshot);
        publish("/topic/tenant/" + tenantId + "/event/" + eventId + "/queue.changed", Map.of("eventId", eventId));
    }

    public void statsChanged(String tenantId, String eventId) {
        publish("/topic/tenant/" + tenantId + "/event/" + eventId + "/stats.summary", Map.of("eventId", eventId));
    }
}
