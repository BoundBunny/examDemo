package com.lixu.ceremony.participant;

import com.lixu.ceremony.auth.CurrentUser;
import com.lixu.ceremony.auth.SecurityUtils;
import com.lixu.ceremony.common.ApiException;
import com.lixu.ceremony.common.Crypto;
import com.lixu.ceremony.event.Authz;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

@Service
public class ParticipantService {
    private static final Pattern CODE_RE = Pattern.compile("^[A-Za-z0-9_-]{2,32}$");
    private static final Pattern EMAIL_RE = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private final JdbcTemplate jdbc;

    public ParticipantService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<String, Object> list(Authz.EventInfo event, String search, String status, int page, int pageSize) {
        StringBuilder where = new StringBuilder(" WHERE tenant_id=? AND event_id=? AND deleted=0");
        List<Object> args = new ArrayList<>(List.of(event.tenantId(), event.id()));
        if (search != null && !search.isBlank()) {
            where.append(" AND (name LIKE ? OR code LIKE ? OR email LIKE ?)");
            String like = "%" + search.trim() + "%";
            args.add(like); args.add(like); args.add(like);
        }
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            switch (status.toUpperCase()) {
                case "NOT_CHECKED_IN" -> where.append(" AND checked_in=0");
                case "CHECKED_IN" -> where.append(" AND checked_in=1");
                case "WAITING" -> where.append(" AND stage_status='WAITING'");
                case "ON_STAGE" -> where.append(" AND stage_status='ON_STAGE'");
                case "DONE" -> where.append(" AND stage_status='DONE'");
                case "SKIPPED" -> where.append(" AND stage_status='SKIPPED'");
                default -> { }
            }
        }
        Integer total = jdbc.queryForObject("SELECT COUNT(*) FROM participant" + where, Integer.class, args.toArray());
        int size = Math.max(1, Math.min(pageSize, 200));
        int offset = Math.max(0, page - 1) * size;
        args.add(size); args.add(offset);
        String pagedWhere = where.toString().replace("tenant_id=?", "p.tenant_id=?")
            .replace("event_id=?", "p.event_id=?").replace("deleted=0", "p.deleted=0");
        List<Map<String, Object>> rows = jdbc.queryForList(
            "SELECT p.*, u.display_name AS checked_in_by_name FROM participant p"
                + " LEFT JOIN sys_user u ON u.id=p.checked_in_by"
                + pagedWhere
                + " ORDER BY p.checked_in DESC, p.code ASC LIMIT ? OFFSET ?", args.toArray());
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> row : rows) items.add(view(row));
        return Map.of("items", items, "total", total == null ? 0 : total, "page", page, "pageSize", size);
    }

    public Map<String, Object> get(Authz.EventInfo event, String participantId) {
        return view(load(event, participantId));
    }

    public Map<String, Object> create(Authz.EventInfo event, Map<String, Object> input) {
        CurrentUser actor = SecurityUtils.current();
        Input in = validate(input);
        Integer dup = jdbc.queryForObject("""
            SELECT COUNT(*) FROM participant WHERE tenant_id=? AND event_id=? AND code=? AND deleted=0
            """, Integer.class, event.tenantId(), event.id(), in.code);
        if (dup != null && dup > 0) throw ApiException.conflict("DUPLICATE_CODE", "编号已存在：" + in.code);
        String id = Crypto.uuid7();
        jdbc.update("""
            INSERT INTO participant(id,tenant_id,event_id,code,name,email,seat_no,note,college,program,created_by,updated_by)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?)
            """, id, event.tenantId(), event.id(), in.code, in.name, in.email, in.seatNo, in.note,
            in.college, in.program, actor.id(), actor.id());
        return get(event, id);
    }

    public Map<String, Object> update(Authz.EventInfo event, String participantId, Map<String, Object> input) {
        CurrentUser actor = SecurityUtils.current();
        load(event, participantId);
        Input in = validate(input);
        Integer dup = jdbc.queryForObject("""
            SELECT COUNT(*) FROM participant WHERE tenant_id=? AND event_id=? AND code=? AND deleted=0 AND id<>?
            """, Integer.class, event.tenantId(), event.id(), in.code, participantId);
        if (dup != null && dup > 0) throw ApiException.conflict("DUPLICATE_CODE", "编号已存在：" + in.code);
        jdbc.update("""
            UPDATE participant SET code=?,name=?,email=?,seat_no=?,note=?,college=?,program=?,updated_by=?
            WHERE tenant_id=? AND event_id=? AND id=? AND deleted=0
            """, in.code, in.name, in.email, in.seatNo, in.note, in.college, in.program, actor.id(),
            event.tenantId(), event.id(), participantId);
        return get(event, participantId);
    }

    public void delete(Authz.EventInfo event, String participantId) {
        CurrentUser actor = SecurityUtils.current();
        Map<String, Object> row = load(event, participantId);
        if (((Number) row.get("checked_in")).intValue() == 1 && !"NONE".equals(row.get("stage_status"))) {
            throw ApiException.conflict("HAS_ACTIVITY", "该参与者已有现场记录，不能删除；如需处理请走重扫审批");
        }
        jdbc.update("""
            UPDATE participant SET deleted=1, deleted_at=?, deleted_by=?
            WHERE tenant_id=? AND event_id=? AND id=?
            """, Timestamp.valueOf(LocalDateTime.now(java.time.ZoneOffset.UTC)), actor.id(),
            event.tenantId(), event.id(), participantId);
        jdbc.update("""
            UPDATE participant_qr SET status='REVOKED', revoked_at=?
            WHERE tenant_id=? AND event_id=? AND participant_id=? AND status='ACTIVE'
            """, Timestamp.valueOf(LocalDateTime.now(java.time.ZoneOffset.UTC)),
            event.tenantId(), event.id(), participantId);
    }

    public Map<String, Object> load(Authz.EventInfo event, String participantId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT p.*, u.display_name AS checked_in_by_name
            FROM participant p LEFT JOIN sys_user u ON u.id=p.checked_in_by
            WHERE p.tenant_id=? AND p.event_id=? AND p.id=? AND p.deleted=0
            """, event.tenantId(), event.id(), participantId);
        if (rows.isEmpty()) throw ApiException.notFound("PARTICIPANT_NOT_FOUND", "找不到该参与者");
        return rows.get(0);
    }

    public Map<String, Object> view(Map<String, Object> row) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", row.get("id"));
        v.put("code", row.get("code"));
        v.put("name", row.get("name"));
        v.put("email", row.get("email"));
        v.put("seatNo", row.get("seat_no"));
        v.put("note", row.get("note"));
        v.put("college", row.get("college"));
        v.put("program", row.get("program"));
        v.put("checkedIn", ((Number) row.get("checked_in")).intValue() == 1);
        v.put("checkedInAt", iso(row.get("checked_in_at")));
        v.put("checkedInByName", row.get("checked_in_by_name"));
        v.put("createdAt", iso(row.get("created_at")));
        v.put("stageStatus", row.get("stage_status"));
        v.put("checkinRound", row.get("checkin_round"));
        v.put("stageRound", row.get("stage_round"));
        v.put("version", row.get("version"));
        return v;
    }

    private static String iso(Object ts) {
        if (ts == null) return null;
        if (ts instanceof Timestamp t) return com.lixu.ceremony.common.Times.iso(t.toLocalDateTime());
        if (ts instanceof LocalDateTime ldt) return com.lixu.ceremony.common.Times.iso(ldt);
        return ts.toString();
    }

    private record Input(String code, String name, String email, String seatNo, String note,
                         String college, String program) {}

    private Input validate(Map<String, Object> input) {
        Map<String, String> fields = new LinkedHashMap<>();
        String code = str(input.get("code"));
        String name = str(input.get("name"));
        String email = str(input.get("email"));
        if (code == null || !CODE_RE.matcher(code).matches()) {
            fields.put("code", "编号需为 2-32 位字母、数字、下划线或连字符");
        }
        if (name == null || name.isBlank() || name.length() > 80) {
            fields.put("name", "姓名必填且不超过 80 字");
        }
        if (email != null && !email.isBlank() && !EMAIL_RE.matcher(email).matches()) {
            fields.put("email", "邮箱格式不正确");
        }
        String note = str(input.get("note"));
        if (note != null && note.length() > 500) fields.put("note", "备注不超过 500 字");
        if (!fields.isEmpty()) throw ApiException.badRequest("VALIDATION_ERROR", "表单校验未通过", Map.of("fields", fields));
        return new Input(code.trim(), name.trim(), blankToNull(email), blankToNull(str(input.get("seatNo"))),
            blankToNull(note), blankToNull(str(input.get("college"))), blankToNull(str(input.get("program"))));
    }

    private static String str(Object o) { return o == null ? null : String.valueOf(o).trim(); }
    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s; }
}
