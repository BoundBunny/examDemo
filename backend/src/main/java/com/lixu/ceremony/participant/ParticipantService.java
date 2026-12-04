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
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class ParticipantService {
    private static final Pattern CODE_RE = Pattern.compile("^[A-Za-z0-9_-]{2,32}$");
    private static final Pattern EMAIL_RE = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private final JdbcTemplate jdbc;

    public ParticipantService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<String, Object> list(Authz.EventInfo event, String search, String status, String area, int page, int pageSize) {
        StringBuilder where = new StringBuilder(" WHERE tenant_id=? AND event_id=? AND deleted=0");
        List<Object> args = new ArrayList<>(List.of(event.tenantId(), event.id()));
        if (search != null && !search.isBlank()) {
            where.append(" AND (name LIKE ? OR code LIKE ? OR email LIKE ?)");
            String like = "%" + search.trim() + "%";
            args.add(like); args.add(like); args.add(like);
        }
        if (area != null && !area.isBlank() && !"ALL".equalsIgnoreCase(area)) {
            String seatArea = area.trim().toUpperCase(java.util.Locale.ROOT);
            if (!Set.of("A", "B", "C").contains(seatArea)) {
                throw ApiException.badRequest("VALIDATION_ERROR", "无效的座位分区");
            }
            where.append(" AND UPPER(seat_no) LIKE ?");
            args.add(seatArea + "%");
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
            "SELECT p.*, u.display_name AS checked_in_by_name, su.username AS student_username"
                + " FROM participant p"
                + " LEFT JOIN sys_user u ON u.id=p.checked_in_by"
                + " LEFT JOIN student_participant sp ON sp.participant_id=p.id AND sp.tenant_id=p.tenant_id AND sp.event_id=p.event_id"
                + " LEFT JOIN sys_user su ON su.id=sp.user_id AND su.deleted=0"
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

    /** P1-01: validate a batch of roster rows without writing anything. */
    public Map<String, Object> previewImport(Authz.EventInfo event, List<Map<String, Object>> rows) {
        List<Map<String, Object>> results = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        int ok = 0, errors = 0, warnings = 0;
        int index = 0;
        for (Map<String, Object> row : rows) {
            index++;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("rowNo", index);
            String code = str(row.get("code"));
            item.put("code", code);
            item.put("name", str(row.get("name")));
            try {
                Input in = validate(row);
                if (!seen.add(in.code)) {
                    item.put("status", "DUPLICATE_IN_FILE");
                    item.put("message", "文件内编号重复：" + in.code);
                    errors++;
                } else if (codeExists(event, in.code, null)) {
                    item.put("status", "DUPLICATE_DB");
                    item.put("message", "编号已存在：" + in.code);
                    errors++;
                } else {
                    item.put("status", "OK");
                    item.put("message", "");
                    ok++;
                    if (in.email == null) { item.put("warning", "邮箱为空"); warnings++; }
                }
            } catch (ApiException ex) {
                item.put("status", "INVALID");
                item.put("message", ex.getMessage());
                item.put("fields", ex.details() == null ? Map.of() : ex.details());
                errors++;
            }
            results.add(item);
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("total", rows.size());
        summary.put("ok", ok);
        summary.put("warning", warnings);
        summary.put("error", errors);
        return Map.of("rows", results, "summary", summary);
    }

    /** P1-01: commit only the valid rows; invalid rows are reported back for correction. */
    public Map<String, Object> commitImport(Authz.EventInfo event, List<Map<String, Object>> rows) {
        CurrentUser actor = SecurityUtils.current();
        java.util.Set<String> seen = new java.util.HashSet<>();
        List<Map<String, Object>> errors = new ArrayList<>();
        int created = 0;
        for (int i = 0; i < rows.size(); i++) {
            Map<String, Object> row = rows.get(i);
            try {
                Input in = validate(row);
                if (!seen.add(in.code)) throw ApiException.badRequest("DUPLICATE_IN_FILE", "文件内编号重复：" + in.code);
                if (codeExists(event, in.code, null)) throw ApiException.conflict("DUPLICATE_CODE", "编号已存在：" + in.code);
                String id = Crypto.uuid7();
                jdbc.update("""
                    INSERT INTO participant(id,tenant_id,event_id,code,name,email,seat_no,note,college,program,created_by,updated_by)
                    VALUES(?,?,?,?,?,?,?,?,?,?,?,?)
                    """, id, event.tenantId(), event.id(), in.code, in.name, in.email, in.seatNo, in.note,
                    in.college, in.program, actor.id(), actor.id());
                created++;
            } catch (ApiException ex) {
                Map<String, Object> e = new LinkedHashMap<>();
                e.put("rowNo", i + 1);
                e.put("code", str(row.get("code")));
                e.put("message", ex.getMessage());
                errors.add(e);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("created", created);
        out.put("skipped", errors.size());
        out.put("errors", errors);
        return out;
    }

    /** P1-01: download the roster as UTF-8 CSV (with BOM for Excel). */
    public byte[] exportCsv(Authz.EventInfo event) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT p.code,p.name,p.email,p.seat_no,p.college,p.program,p.note,p.checked_in,p.stage_status,
                   su.username AS student_username
            FROM participant p
            LEFT JOIN student_participant sp ON sp.participant_id=p.id AND sp.tenant_id=p.tenant_id AND sp.event_id=p.event_id
            LEFT JOIN sys_user su ON su.id=sp.user_id AND su.deleted=0
            WHERE p.tenant_id=? AND p.event_id=? AND p.deleted=0 ORDER BY p.code ASC
            """, event.tenantId(), event.id());
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("编号,姓名,邮箱,座位号,学院,专业,备注,签到状态,舞台状态,学生账号\r\n");
        for (Map<String, Object> r : rows) {
            sb.append(csv(r.get("code"))).append(',')
              .append(csv(r.get("name"))).append(',')
              .append(csv(r.get("email"))).append(',')
              .append(csv(r.get("seat_no"))).append(',')
              .append(csv(r.get("college"))).append(',')
              .append(csv(r.get("program"))).append(',')
              .append(csv(r.get("note"))).append(',')
              .append(((Number) r.get("checked_in")).intValue() == 1 ? "已签到" : "未签到").append(',')
              .append(csv(r.get("stage_status"))).append(',')
              .append(csv(r.get("student_username"))).append("\r\n");
        }
        return sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private boolean codeExists(Authz.EventInfo event, String code, String excludeId) {
        String sql = "SELECT COUNT(*) FROM participant WHERE tenant_id=? AND event_id=? AND code=? AND deleted=0"
            + (excludeId == null ? "" : " AND id<>?");
        Object[] args = excludeId == null
            ? new Object[]{event.tenantId(), event.id(), code}
            : new Object[]{event.tenantId(), event.id(), code, excludeId};
        Integer c = jdbc.queryForObject(sql, Integer.class, args);
        return c != null && c > 0;
    }

    private static String csv(Object value) {
        if (value == null) return "";
        String s = String.valueOf(value);
        if (s.matches("^[\\s]*[=+@-].*") || s.startsWith("\t") || s.startsWith("\r")) s = "'" + s;
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    @org.springframework.transaction.annotation.Transactional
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
        jdbc.update("""
            UPDATE sys_user SET status=0, deleted=1, deleted_at=?, deleted_by=?
            WHERE tenant_id=? AND id IN (SELECT user_id FROM student_participant WHERE tenant_id=? AND event_id=? AND participant_id=?)
            """, Timestamp.valueOf(LocalDateTime.now(java.time.ZoneOffset.UTC)), actor.id(),
            event.tenantId(), event.tenantId(), event.id(), participantId);
        jdbc.update("""
            UPDATE sys_refresh_token SET revoked=1, revoked_at=?
            WHERE revoked=0 AND user_id IN (SELECT user_id FROM student_participant WHERE tenant_id=? AND event_id=? AND participant_id=?)
            """, Timestamp.valueOf(LocalDateTime.now(java.time.ZoneOffset.UTC)),
            event.tenantId(), event.id(), participantId);
    }

    public Map<String, Object> load(Authz.EventInfo event, String participantId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT p.*, u.display_name AS checked_in_by_name, su.username AS student_username
            FROM participant p
            LEFT JOIN sys_user u ON u.id=p.checked_in_by
            LEFT JOIN student_participant sp ON sp.participant_id=p.id AND sp.tenant_id=p.tenant_id AND sp.event_id=p.event_id
            LEFT JOIN sys_user su ON su.id=sp.user_id AND su.deleted=0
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
        Object studentUsername = row.get("student_username");
        v.put("studentUsername", studentUsername);
        v.put("studentAccountExists", studentUsername != null);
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
