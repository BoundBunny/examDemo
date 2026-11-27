package com.lixu.ceremony.common;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
public class HealthController {
    private final JdbcTemplate jdbc;

    public HealthController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/api/health")
    public Map<String, Object> health() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "ok");
        out.put("service", "lixu-ceremony");
        out.put("time", Times.iso(Times.now()));
        try {
            jdbc.queryForObject("SELECT 1", Integer.class);
            out.put("db", "up");

            List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT status, COUNT(*) AS c FROM outbox_event GROUP BY status");
            Map<String, Object> counts = new LinkedHashMap<>();
            long pending = 0L;
            for (Map<String, Object> row : rows) {
                String status = String.valueOf(row.get("status"));
                long c = ((Number) row.get("c")).longValue();
                counts.put(status, c);
                if (!"SENT".equals(status)) {
                    pending += c;
                }
            }
            Map<String, Object> outbox = new LinkedHashMap<>();
            outbox.put("counts", counts);
            outbox.put("pending", pending);
            try {
                Number oldest = jdbc.queryForObject(
                    "SELECT COALESCE(TIMESTAMPDIFF(SECOND, MIN(created_at), UTC_TIMESTAMP()), 0) " +
                    "FROM outbox_event WHERE status IN ('NEW','RETRY','SENDING')", Number.class);
                outbox.put("oldestPendingSeconds", oldest == null ? 0 : oldest.longValue());
            } catch (RuntimeException ignored) {
                outbox.put("oldestPendingSeconds", null);
            }
            out.put("outbox", outbox);
        } catch (RuntimeException e) {
            out.put("status", "degraded");
            out.put("db", "down");
            out.put("error", e.getMessage());
        }
        return out;
    }
}
