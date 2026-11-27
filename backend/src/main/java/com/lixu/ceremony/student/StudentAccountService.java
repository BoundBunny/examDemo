package com.lixu.ceremony.student;

import com.lixu.ceremony.common.*;
import com.lixu.ceremony.event.Authz;
import com.lixu.ceremony.participant.QrService;
import com.lixu.ceremony.realtime.OutboxService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Tenant-admin issuance; password plaintext is never stored in command results or audit. */
@Service
public class StudentAccountService {
    private final JdbcTemplate jdbc;
    private final Authz authz;
    private final CommandService commands;
    private final PasswordEncoder encoder;
    private final AuditService audit;
    private final OutboxService outbox;
    private final QrService qr;

    public StudentAccountService(JdbcTemplate jdbc, Authz authz, CommandService commands, PasswordEncoder encoder,
                                 AuditService audit, OutboxService outbox, QrService qr) {
        this.jdbc=jdbc; this.authz=authz; this.commands=commands; this.encoder=encoder;
        this.audit=audit; this.outbox=outbox; this.qr=qr;
    }

    public Map<String,Object> status(String eventId, String participantId) {
        Authz.EventInfo event=authz.requireTenantAdmin(eventId);
        requireParticipant(event,participantId,false);
        return account(event,participantId);
    }

    public CommandService.Outcome issue(String eventId, String participantId, String username, String password, String key) {
        Authz.EventInfo event=authz.requireTenantAdmin(eventId);
        if (password.getBytes(StandardCharsets.UTF_8).length>72) {
            throw ApiException.badRequest("VALIDATION_ERROR","密码的 UTF-8 编码不能超过 72 字节");
        }
        // BCrypt work precedes the activity lock. The persisted request is only a SHA-256 digest.
        String passwordHash=encoder.encode(password);
        Map<String,Object> request=new LinkedHashMap<>();
        request.put("participantId",participantId); request.put("username",username); request.put("password",password);
        return commands.execute(event,"STUDENT_ACCOUNT_ISSUE",key,request,cmd -> {
            jdbc.queryForObject("SELECT id FROM event WHERE tenant_id=? AND id=? FOR UPDATE",String.class,event.tenantId(),event.id());
            authz.requireTenantAdmin(eventId);
            Map<String,Object> participant=requireParticipant(event,participantId,true);
            if (Boolean.TRUE.equals(account(event,participantId).get("exists"))) {
                throw ApiException.conflict("STUDENT_ACCOUNT_EXISTS","该学生已发放账号；此操作不会重置已有密码");
            }
            Integer existing=jdbc.queryForObject("SELECT COUNT(*) FROM sys_user WHERE tenant_id=? AND username=? AND deleted=0",
                    Integer.class,event.tenantId(),username);
            if (existing!=null && existing>0) throw ApiException.conflict("USERNAME_EXISTS","该院校内账号名已存在，请更换账号名");
            String role=jdbc.queryForObject("SELECT id FROM sys_role WHERE code='STUDENT' AND deleted=0",String.class);
            String userId=Crypto.uuid7();
            jdbc.update("INSERT INTO sys_user(id,tenant_id,role_id,username,password_hash,display_name) VALUES(?,?,?,?,?,?)",
                    userId,event.tenantId(),role,username,passwordHash,participant.get("name"));
            jdbc.update("INSERT INTO student_participant(tenant_id,event_id,participant_id,user_id,issued_by) VALUES(?,?,?,?,?)",
                    event.tenantId(),event.id(),participantId,userId,cmd.actor().id());
            qr.ensureActive(event,participantId);
            Map<String,Object> result=account(event,participantId);
            audit.success(event,"STUDENT_ACCOUNT_ISSUED","PARTICIPANT",participantId,participantId,"OK",Map.of("userId",userId,"username",username));
            outbox.append(event,cmd.id(),"participant",participantId,null,"student.account.issued","event.student.account.issued",
                    Map.of("participantId",participantId,"userId",userId));
            return result;
        });
    }

    /**
     * Tenant-admin bulk issuance from the participant roster. Pass an empty list to issue for every
     * participant that has no account yet. Initial passwords are returned exactly once in this response;
     * they are never persisted in plaintext, command results or audit records.
     */
    @Transactional
    public Map<String,Object> bulkIssue(String eventId,List<String> participantIds) {
        Authz.EventInfo event=authz.requireTenantAdmin(eventId);
        String tenantCode=jdbc.queryForObject("SELECT code FROM tenant WHERE id=?",String.class,event.tenantId());
        String roleId=jdbc.queryForObject("SELECT id FROM sys_role WHERE code='STUDENT' AND deleted=0",String.class);
        Integer alreadyIssued=jdbc.queryForObject("""
            SELECT COUNT(*) FROM student_participant sp
            JOIN participant p ON p.id=sp.participant_id AND p.tenant_id=sp.tenant_id AND p.event_id=sp.event_id
            WHERE sp.tenant_id=? AND sp.event_id=? AND p.deleted=0
            """,Integer.class,event.tenantId(),event.id());
        List<Map<String,Object>> candidates=new ArrayList<>();
        if (participantIds==null || participantIds.isEmpty()) {
            candidates.addAll(jdbc.queryForList("""
                SELECT p.id,p.code,p.name FROM participant p
                LEFT JOIN student_participant sp ON sp.participant_id=p.id AND sp.tenant_id=p.tenant_id AND sp.event_id=p.event_id
                WHERE p.tenant_id=? AND p.event_id=? AND p.deleted=0 AND sp.participant_id IS NULL
                ORDER BY p.code ASC
                """,event.tenantId(),event.id()));
        } else {
            for (String participantId: participantIds) {
                List<Map<String,Object>> rows=jdbc.queryForList("""
                    SELECT p.id,p.code,p.name FROM participant p
                    WHERE p.tenant_id=? AND p.event_id=? AND p.id=? AND p.deleted=0
                    """,event.tenantId(),event.id(),participantId);
                if (!rows.isEmpty()) candidates.add(rows.get(0));
            }
        }
        List<Map<String,Object>> accounts=new ArrayList<>();
        List<Map<String,Object>> skipped=new ArrayList<>();
        for (Map<String,Object> candidate: candidates) {
            String participantId=String.valueOf(candidate.get("id"));
            String code=String.valueOf(candidate.get("code"));
            String name=String.valueOf(candidate.get("name"));
            if (Boolean.TRUE.equals(account(event,participantId).get("exists"))) {
                skipped.add(skip(participantId,code,name,"已有学生账号"));
                continue;
            }
            try {
                jdbc.queryForObject("SELECT id FROM event WHERE tenant_id=? AND id=? FOR UPDATE",String.class,event.tenantId(),event.id());
                String username=uniqueUsername(event.tenantId(),"student-"+code);
                String password=Crypto.randomToken(12);
                String userId=Crypto.uuid7();
                jdbc.update("INSERT INTO sys_user(id,tenant_id,role_id,username,password_hash,display_name) VALUES(?,?,?,?,?,?)",
                        userId,event.tenantId(),roleId,username,encoder.encode(password),name);
                jdbc.update("INSERT INTO student_participant(tenant_id,event_id,participant_id,user_id,issued_by) VALUES(?,?,?,?,?)",
                        event.tenantId(),event.id(),participantId,userId,
                        com.lixu.ceremony.auth.SecurityUtils.current().id());
                qr.ensureActive(event,participantId);
                Map<String,Object> out=new LinkedHashMap<>();
                out.put("participantId",participantId); out.put("code",code); out.put("name",name);
                out.put("username",username); out.put("password",password);
                out.put("tenantCode",tenantCode); out.put("loginPath","/student/login");
                accounts.add(out);
            } catch (Exception ex) {
                skipped.add(skip(participantId,code,name,ex.getMessage()==null?"发放失败":ex.getMessage()));
            }
        }
        audit.success(event,"STUDENT_ACCOUNTS_BULK_ISSUED","EVENT",event.id(),null,"OK",
                Map.of("created",accounts.size(),"skipped",skipped.size()));
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("tenantCode",tenantCode); result.put("loginPath","/student/login");
        result.put("created",accounts.size()); result.put("skipped",skipped.size());
        result.put("alreadyIssued",alreadyIssued==null?0:alreadyIssued);
        result.put("accounts",accounts); result.put("skippedRows",skipped);
        return result;
    }

    private Map<String,Object> skip(String participantId,String code,String name,String reason) {
        Map<String,Object> row=new LinkedHashMap<>();
        row.put("participantId",participantId); row.put("code",code); row.put("name",name); row.put("reason",reason);
        return row;
    }

    private String uniqueUsername(String tenantId,String raw) {
        String base=raw.toLowerCase().replaceAll("[^a-z0-9_.@-]","-");
        if (base.length()<3) base="student";
        if (base.length()>48) base=base.substring(0,48);
        String candidate=base;
        for (int i=2; i<100; i++) {
            Integer count=jdbc.queryForObject("SELECT COUNT(*) FROM sys_user WHERE tenant_id=? AND username=? AND deleted=0",
                    Integer.class,tenantId,candidate);
            if (count==null || count==0) return candidate;
            String suffix="-"+i;
            candidate=base.substring(0,Math.min(base.length(),64-suffix.length()))+suffix;
        }
        throw ApiException.conflict("USERNAME_EXISTS","无法生成唯一学生账号，请手动处理");
    }

    private Map<String,Object> requireParticipant(Authz.EventInfo event,String participantId,boolean lock) {
        List<Map<String,Object>> rows=jdbc.queryForList("SELECT id,name FROM participant WHERE tenant_id=? AND event_id=? AND id=? AND deleted=0"
                +(lock?" FOR UPDATE":""),event.tenantId(),event.id(),participantId);
        if(rows.isEmpty()) throw ApiException.notFound("参与者不存在");
        return rows.get(0);
    }

    private Map<String,Object> account(Authz.EventInfo event,String participantId) {
        List<Map<String,Object>> rows=jdbc.queryForList("""
            SELECT u.id,u.username,u.status,t.code AS tenant_code FROM student_participant sp
            JOIN sys_user u ON u.id=sp.user_id AND u.tenant_id=sp.tenant_id
            JOIN tenant t ON t.id=sp.tenant_id
            WHERE sp.tenant_id=? AND sp.event_id=? AND sp.participant_id=?
            """,event.tenantId(),event.id(),participantId);
        if(rows.isEmpty()) return Map.of("exists",false);
        Map<String,Object> row=rows.get(0);
        return Map.of("exists",true,"userId",row.get("id"),"username",row.get("username"),"tenantCode",row.get("tenant_code"),
                "status",row.get("status"),"loginPath","/student/login");
    }
}
