package com.lixu.ceremony.config;

import com.lixu.ceremony.common.Crypto;
import com.lixu.ceremony.common.Times;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** Idempotent demo fixture: one tenant, one ongoing event, three staff, 24 participants. */
@Component
public class DataSeeder implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);
    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final TransactionTemplate tx;

    public DataSeeder(JdbcTemplate jdbc, PasswordEncoder encoder, TransactionTemplate tx) {
        this.jdbc = jdbc; this.encoder = encoder; this.tx = tx;
    }

    @Override
    public void run(ApplicationArguments args) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM tenant", Integer.class);
        if (count != null && count > 0) return;
        tx.executeWithoutResult(status -> seed());
    }

    private void seed() {
        String tenant = "11111111-1111-7000-8000-000000000001";
        String event = "22222222-2222-7000-8000-000000000001";
        Timestamp now = Timestamp.valueOf(Times.now());
        jdbc.update("""
            INSERT INTO tenant(id,code,name,contact_name,contact_email,plan,status)
            VALUES(?, 'demo', '礼序演示学校', '王老师', 'demo@lixu.example', 'STANDARD', 'ACTIVE')
            """, tenant);

        String platformRole = role("PLATFORM_ADMIN", "平台管理员");
        String tenantRole = role("TENANT_ADMIN", "租户管理员");
        String staffRole = role("EVENT_STAFF", "活动现场人员");

        String platformAdmin = "33333333-3333-7000-8000-000000000001";
        String tenantAdmin = "33333333-3333-7000-8000-000000000002";
        String staff1 = "33333333-3333-7000-8000-000000000003";
        String staff2 = "33333333-3333-7000-8000-000000000004";
        String staff3 = "33333333-3333-7000-8000-000000000005";
        user(platformAdmin, null, platformRole, "platform", "platform123", "平台管理员");
        user(tenantAdmin, tenant, tenantRole, "admin", "admin123", "张主任");
        user(staff1, tenant, staffRole, "staff1", "staff123", "签到员·李明");
        user(staff2, tenant, staffRole, "staff2", "staff123", "舞台员·王芳");
        user(staff3, tenant, staffRole, "staff3", "staff123", "队列员·赵强");

        jdbc.update("""
            INSERT INTO event(id,tenant_id,code,name,venue,starts_at,ends_at,status,created_by,updated_by)
            VALUES(?,?,'grad2026','2026 届毕业典礼','大礼堂',?,?, 'ONGOING',?,?)
            """, event, tenant, Timestamp.valueOf(Times.now().minusHours(2)),
            Timestamp.valueOf(Times.now().plusHours(6)), tenantAdmin, tenantAdmin);

        member(tenant, event, staff1, "ENTRY_STAFF", tenantAdmin);
        member(tenant, event, staff2, "STAGE_STAFF", tenantAdmin);
        member(tenant, event, staff3, "QUEUE_STAFF", tenantAdmin);

        String[][] people = {
            {"G2024-0001", "陈思远", "计算机学院", "软件工程"},
            {"G2024-0002", "林静怡", "外国语学院", "英语"},
            {"G2024-0003", "赵浩然", "经济管理学院", "工商管理"},
            {"G2024-0004", "周雨桐", "艺术学院", "视觉传达"},
            {"G2024-0005", "吴嘉禾", "计算机学院", "人工智能"},
            {"G2024-0006", "郑书瑶", "法学院", "法学"},
            {"G2024-0007", "孙博文", "机械工程学院", "机械设计"},
            {"G2024-0008", "刘欣妍", "数学学院", "统计学"},
            {"G2024-0009", "何俊杰", "电子信息学院", "通信工程"},
            {"G2024-0010", "黄诗涵", "新闻传播学院", "广告学"},
            {"G2024-0011", "徐子墨", "建筑学院", "建筑学"},
            {"G2024-0012", "朱婉清", "音乐学院", "音乐表演"},
            {"G2024-0013", "高梓涵", "化学学院", "应用化学"},
            {"G2024-0014", "马天佑", "物理学院", "物理学"},
            {"G2024-0015", "胡若曦", "医学院", "临床医学"},
            {"G2024-0016", "郭明轩", "计算机学院", "网络工程"},
            {"G2024-0017", "唐雅婷", "外国语学院", "日语"},
            {"G2024-0018", "罗一鸣", "经济管理学院", "会计学"},
            {"G2024-0019", "梁诗琪", "艺术学院", "环境设计"},
            {"G2024-0020", "宋家豪", "体育学院", "运动训练"},
            {"G2024-0021", "谢语彤", "教育学院", "小学教育"},
            {"G2024-0022", "韩泽宇", "计算机学院", "数据科学"},
            {"G2024-0023", "曹梦洁", "生命科学学院", "生物技术"},
            {"G2024-0024", "彭宇轩", "国际学院", "国际经济与贸易"}
        };
        String[] participantIds = new String[people.length];
        for (int i = 0; i < people.length; i++) {
            participantIds[i] = Crypto.uuid7();
            jdbc.update("""
                INSERT INTO participant(id,tenant_id,event_id,code,name,email,college,program,seat_no,created_by,updated_by)
                VALUES(?,?,?,?,?,?,?,?,?,?,?)
                """, participantIds[i], tenant, event, people[i][0], people[i][1],
                people[i][0].toLowerCase() + "@demo.example", people[i][2], people[i][3],
                "A-" + String.format("%02d", i + 1), tenantAdmin, tenantAdmin);
        }

        // first 12 checked in; then stage states: 3 done, 1 on stage, 4 waiting
        for (int i = 0; i < 12; i++) {
            Timestamp checkinAt = Timestamp.valueOf(Times.now().minusMinutes(90 - i * 3L));
            String command = seedCommand(tenant, event, staff1, "SEED_CHECKIN_" + i);
            String checkin = Crypto.uuid7();
            jdbc.update("""
                INSERT INTO checkin_record(id,tenant_id,event_id,participant_id,checkin_round,status,
                  checked_in_at,checked_in_by,method,command_id)
                VALUES(?,?,?,?,1,'VALID',?,?, 'QR',?)
                """, checkin, tenant, event, participantIds[i], checkinAt, staff1, command);
            jdbc.update("""
                UPDATE participant SET checked_in=1, checked_in_at=?, checked_in_by=? WHERE id=?
                """, checkinAt, staff1, participantIds[i]);
            jdbc.update("""
                INSERT INTO audit_log(id,scope_kind,tenant_id,event_id,actor_id,actor_name,role_code,
                  participant_id,command_id,trace_id,action,target_type,outcome,result_code,target_id,created_at)
                VALUES(?, 'EVENT',?,?,?,?, 'ENTRY_STAFF',?,?,?, 'CHECKIN','PARTICIPANT','SUCCESS','OK',?,?)
                """, Crypto.uuid7(), tenant, event, staff1, "签到员·李明",
                participantIds[i], command, Crypto.uuid7(), participantIds[i], checkinAt);
            if (i < 8) queue(tenant, event, staff2, participantIds[i], checkin, i);
        }
        log.info("Seeded tenant={}, event={}, 24 participants, 12 checked in", tenant, event);
    }

    private void queue(String tenant, String event, String actor, String participantId, String checkinId, int index) {
        String status;
        Integer position = null;
        Timestamp calledAt = null, doneAt = null;
        String stageStatus;
        if (index < 3) { status = "DONE"; doneAt = Timestamp.valueOf(Times.now().minusMinutes(40 - index * 10L)); stageStatus = "DONE"; }
        else if (index == 3) { status = "ON_STAGE"; calledAt = Timestamp.valueOf(Times.now().minusMinutes(3)); stageStatus = "ON_STAGE"; }
        else { status = "WAITING"; position = index - 3; stageStatus = "WAITING"; }
        String command = seedCommand(tenant, event, actor, "SEED_STAGE_" + index);
        String id = Crypto.uuid7();
        jdbc.update("""
            INSERT INTO stage_queue(id,tenant_id,event_id,participant_id,checkin_record_id,checkin_round,stage_round,
              status,queue_position,queued_at,called_at,done_at,enqueued_by,called_by,completed_by,command_id)
            VALUES(?,?,?,?,?,1,1,?,?,?,?,?,?,?,?,?)
            """, id, tenant, event, participantId, checkinId, status, position,
            Timestamp.valueOf(Times.now().minusMinutes(50 - index * 5L)), calledAt, doneAt,
            actor, "ON_STAGE".equals(status) || "DONE".equals(status) ? actor : null,
            "DONE".equals(status) ? actor : null, command);
        jdbc.update("UPDATE participant SET stage_status=? WHERE id=?", stageStatus, participantId);
    }

    private String seedCommand(String tenant, String event, String actor, String operation) {
        String id = Crypto.uuid7();
        jdbc.update("""
            INSERT INTO command_result(id,scope_kind,tenant_id,event_id,actor_id,operation,idempotency_key,
              request_hash,status,http_status,result_code,response_body,completed_at)
            VALUES(?, 'EVENT',?,?,?,?,?,?, 'SUCCEEDED',200,'OK',JSON_OBJECT('seed',true),?)
            """, id, tenant, event, actor, operation, Crypto.uuid7(), Crypto.sha256Hex(operation + id),
            Timestamp.valueOf(Times.now()));
        return id;
    }

    private String role(String code, String name) {
        List<String> existing = jdbc.queryForList("SELECT id FROM sys_role WHERE code=?", String.class, code);
        if (!existing.isEmpty()) return existing.get(0);
        String id = Crypto.uuid7();
        jdbc.update("INSERT INTO sys_role(id,code,name) VALUES(?,?,?)", id, code, name);
        return id;
    }

    private void user(String id, String tenantId, String roleId, String username, String password, String displayName) {
        jdbc.update("""
            INSERT INTO sys_user(id,tenant_id,role_id,username,password_hash,display_name)
            VALUES(?,?,?,?,?,?)
            """, id, tenantId, roleId, username, encoder.encode(password), displayName);
    }

    private void member(String tenant, String event, String userId, String role, String grantedBy) {
        jdbc.update("""
            INSERT INTO event_member(tenant_id,event_id,user_id,role_code,enabled,granted_by)
            VALUES(?,?,?,?,1,?)
            """, tenant, event, userId, role, grantedBy);
    }
}
