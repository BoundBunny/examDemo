package com.lixu.ceremony.student;

import com.lixu.ceremony.auth.CurrentUser;
import com.lixu.ceremony.auth.SecurityUtils;
import com.lixu.ceremony.common.ApiException;
import com.lixu.ceremony.common.Times;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Student reads are derived from the authenticated user's binding, never a submitted participant ID. */
@Service
public class StudentService {
    private final JdbcTemplate jdbc;

    public StudentService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    CurrentUser requireStudent() {
        CurrentUser user = SecurityUtils.current();
        if (!user.student() || user.tenantId() == null) throw ApiException.forbidden("仅学生账号可访问学生中心");
        Integer active = jdbc.queryForObject("""
            SELECT COUNT(*) FROM sys_user u
            JOIN sys_role r ON r.id=u.role_id AND r.code='STUDENT' AND r.deleted=0
            JOIN tenant t ON t.id=u.tenant_id AND t.deleted=0 AND t.status='ACTIVE'
            WHERE u.id=? AND u.tenant_id=? AND u.deleted=0 AND u.status=1
              AND (t.expires_at IS NULL OR t.expires_at>UTC_TIMESTAMP(3))
            """, Integer.class, user.id(), user.tenantId());
        if (active == null || active != 1) throw ApiException.unauthorized("学生账号已停用或无效，请联系管理员");
        return user;
    }

    private static final String OWNED = """
        SELECT p.id AS participant_id,p.event_id,p.code,p.name,p.seat_no,p.college,p.program,
               p.checked_in,p.checked_in_at,p.checkin_round,p.stage_status,p.stage_round,
               e.name AS event_name,e.code AS event_code,e.venue,e.starts_at,e.ends_at,e.status AS event_status
        FROM student_participant sp
        JOIN participant p ON p.id=sp.participant_id AND p.tenant_id=sp.tenant_id AND p.event_id=sp.event_id AND p.deleted=0
        JOIN event e ON e.id=sp.event_id AND e.tenant_id=sp.tenant_id AND e.deleted=0
        WHERE sp.user_id=? AND sp.tenant_id=?
        """;

    public List<Map<String, Object>> events() {
        CurrentUser user = requireStudent();
        return jdbc.queryForList(OWNED + " ORDER BY e.starts_at DESC,e.id", user.id(), user.tenantId())
                .stream().map(this::view).toList();
    }

    Map<String, Object> ownedRow(String eventId) {
        CurrentUser user = requireStudent();
        List<Map<String, Object>> rows = jdbc.queryForList(OWNED + " AND sp.event_id=?", user.id(), user.tenantId(), eventId);
        if (rows.isEmpty()) throw ApiException.notFound("未找到您在该活动中的档案");
        return rows.get(0);
    }

    public Map<String, Object> event(String eventId) { return view(ownedRow(eventId)); }

    private Map<String, Object> view(Map<String, Object> row) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("eventId", row.get("event_id"));
        result.put("eventName", row.get("event_name"));
        result.put("eventCode", row.get("event_code"));
        result.put("venue", row.get("venue"));
        result.put("startsAt", iso(row.get("starts_at")));
        result.put("endsAt", iso(row.get("ends_at")));
        result.put("eventStatus", row.get("event_status"));
        result.put("participantId", row.get("participant_id"));
        result.put("name", row.get("name"));
        result.put("code", row.get("code"));
        result.put("seatNo", row.get("seat_no"));
        result.put("college", row.get("college"));
        result.put("program", row.get("program"));
        Object checked = row.get("checked_in");
        result.put("checkedIn", Boolean.TRUE.equals(checked) || (checked instanceof Number n && n.intValue() == 1));
        result.put("checkedInAt", iso(row.get("checked_in_at")));
        result.put("checkinRound", row.get("checkin_round"));
        result.put("stageStatus", row.get("stage_status"));
        result.put("stageRound", row.get("stage_round"));
        return result;
    }

    private static String iso(Object value) {
        if (value instanceof Timestamp timestamp) return Times.iso(timestamp.toLocalDateTime());
        if (value instanceof java.time.LocalDateTime dateTime) return Times.iso(dateTime);
        return null;
    }
}
