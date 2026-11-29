package com.lixu.ceremony.student;

import com.lixu.ceremony.common.*;
import com.lixu.ceremony.event.Authz;
import com.lixu.ceremony.participant.QrService;
import com.lixu.ceremony.realtime.OutboxService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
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
    private final TransactionTemplate transactions;

    public StudentAccountService(JdbcTemplate jdbc, Authz authz, CommandService commands, PasswordEncoder encoder,
                                 AuditService audit, OutboxService outbox, QrService qr,
                                 PlatformTransactionManager transactionManager) {
        this.jdbc=jdbc; this.authz=authz; this.commands=commands; this.encoder=encoder;
        this.audit=audit; this.outbox=outbox; this.qr=qr;
        this.transactions=new TransactionTemplate(transactionManager);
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
            jdbc.update("INSERT INTO sys_user(id,tenant_id,role_id,username,password_hash,must_change_password,display_name) VALUES(?,?,?,?,?,1,?)",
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
                Map<String,Object> out=transactions.execute(status -> {
                    jdbc.queryForObject("SELECT id FROM event WHERE tenant_id=? AND id=? FOR UPDATE",String.class,event.tenantId(),event.id());
                    String username=uniqueUsername(event.tenantId(),"student-"+code);
                    String password=Crypto.randomToken(12);
                    String userId=Crypto.uuid7();
                    jdbc.update("INSERT INTO sys_user(id,tenant_id,role_id,username,password_hash,must_change_password,display_name) VALUES(?,?,?,?,?,1,?)",
                            userId,event.tenantId(),roleId,username,encoder.encode(password),name);
                    jdbc.update("INSERT INTO student_participant(tenant_id,event_id,participant_id,user_id,issued_by) VALUES(?,?,?,?,?)",
                            event.tenantId(),event.id(),participantId,userId,
                            com.lixu.ceremony.auth.SecurityUtils.current().id());
                    qr.ensureActive(event,participantId);
                    Map<String,Object> accountRow=new LinkedHashMap<>();
                    accountRow.put("participantId",participantId); accountRow.put("code",code); accountRow.put("name",name);
                    accountRow.put("username",username); accountRow.put("password",password);
                    accountRow.put("tenantCode",tenantCode); accountRow.put("loginPath","/student/login");
                    return accountRow;
                });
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
        List<Map<String,Object>> rows=jdbc.queryForList("SELECT id,name,code FROM participant WHERE tenant_id=? AND event_id=? AND id=? AND deleted=0"
                +(lock?" FOR UPDATE":""),event.tenantId(),event.id(),participantId);
        if(rows.isEmpty()) throw ApiException.notFound("参与者不存在");
        return rows.get(0);
    }

    /** Issues an account inside the caller's transaction (used when creating a participant with an account). */
    public Map<String,Object> issueForNewParticipant(Authz.EventInfo event,String participantId,String password) {
        Map<String,Object> participant=requireParticipant(event,participantId,true);
        if(Boolean.TRUE.equals(account(event,participantId).get("exists"))) {
            throw ApiException.conflict("STUDENT_ACCOUNT_EXISTS","该学生已发放账号");
        }
        String code=String.valueOf(participant.get("code"));
        String name=String.valueOf(participant.get("name"));
        String username=uniqueUsername(event.tenantId(),"student-"+code);
        String pass=password==null||password.isBlank()?Crypto.randomToken(12):password;
        if(pass.length()<8||pass.length()>72) throw ApiException.badRequest("VALIDATION_ERROR","密码长度需为 8-72 位");
        String roleId=jdbc.queryForObject("SELECT id FROM sys_role WHERE code='STUDENT' AND deleted=0",String.class);
        String userId=Crypto.uuid7();
        jdbc.update("INSERT INTO sys_user(id,tenant_id,role_id,username,password_hash,must_change_password,display_name) VALUES(?,?,?,?,?,1,?)",
                userId,event.tenantId(),roleId,username,encoder.encode(pass),name);
        jdbc.update("INSERT INTO student_participant(tenant_id,event_id,participant_id,user_id,issued_by) VALUES(?,?,?,?,?)",
                event.tenantId(),event.id(),participantId,userId,com.lixu.ceremony.auth.SecurityUtils.current().id());
        qr.ensureActive(event,participantId);
        audit.success(event,"STUDENT_ACCOUNT_ISSUED","PARTICIPANT",participantId,participantId,"OK",Map.of("username",username));
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("participantId",participantId); out.put("code",code); out.put("name",name);
        out.put("username",username); out.put("password",pass); out.put("loginPath","/student/login");
        return out;
    }

    private Map<String,Object> account(Authz.EventInfo event,String participantId) {
        List<Map<String,Object>> rows=jdbc.queryForList("""
            SELECT u.id,u.username,u.status,u.must_change_password,t.code AS tenant_code FROM student_participant sp
            JOIN sys_user u ON u.id=sp.user_id AND u.tenant_id=sp.tenant_id
            JOIN tenant t ON t.id=sp.tenant_id
            WHERE sp.tenant_id=? AND sp.event_id=? AND sp.participant_id=? AND u.deleted=0
            """,event.tenantId(),event.id(),participantId);
        if(rows.isEmpty()) return Map.of("exists",false);
        Map<String,Object> row=rows.get(0);
        Object mustObj=row.get("must_change_password");
        boolean mustChange = mustObj instanceof Boolean ? (Boolean) mustObj
                : mustObj instanceof Number && ((Number) mustObj).intValue()==1;
        return Map.of("exists",true,"userId",row.get("id"),"username",row.get("username"),"tenantCode",row.get("tenant_code"),
                "status",row.get("status"),"mustChangePassword",mustChange,
                "loginPath","/student/login");
    }

    /** Tenant-admin account directory for the roster. */
    public Map<String,Object> list(String eventId, String search, int page, int pageSize) {
        Authz.EventInfo event=authz.requireTenantAdmin(eventId);
        int p=Math.max(1,page), size=Math.max(1,Math.min(pageSize,200));
        String q=search==null?"":search.trim();
        String like="%"+q+"%";
        Long total=jdbc.queryForObject("""
            SELECT COUNT(*) FROM student_participant sp
            JOIN participant p ON p.id=sp.participant_id AND p.tenant_id=sp.tenant_id AND p.event_id=sp.event_id AND p.deleted=0
            JOIN sys_user u ON u.id=sp.user_id AND u.tenant_id=sp.tenant_id
            WHERE sp.tenant_id=? AND sp.event_id=? AND (?='' OR p.name LIKE ? OR p.code LIKE ? OR u.username LIKE ?)
            """,Long.class,event.tenantId(),event.id(),q,like,like,like);
        List<Map<String,Object>> items=jdbc.query("""
            SELECT sp.participant_id,p.code,p.name,u.id user_id,u.username,u.status,u.must_change_password,
                   u.last_login_at,sp.created_at
            FROM student_participant sp
            JOIN participant p ON p.id=sp.participant_id AND p.tenant_id=sp.tenant_id AND p.event_id=sp.event_id AND p.deleted=0
            JOIN sys_user u ON u.id=sp.user_id AND u.tenant_id=sp.tenant_id
            WHERE sp.tenant_id=? AND sp.event_id=? AND (?='' OR p.name LIKE ? OR p.code LIKE ? OR u.username LIKE ?)
            ORDER BY p.code LIMIT ? OFFSET ?
            """,(rs,i)->{
                Map<String,Object> m=new LinkedHashMap<>();
                m.put("participantId",rs.getString("participant_id"));
                m.put("code",rs.getString("code"));
                m.put("name",rs.getString("name"));
                m.put("userId",rs.getString("user_id"));
                m.put("username",rs.getString("username"));
                m.put("status",rs.getInt("status"));
                m.put("mustChangePassword",rs.getInt("must_change_password")==1);
                Timestamp last=rs.getTimestamp("last_login_at");
                m.put("lastLoginAt",last==null?null:Times.iso(last.toLocalDateTime()));
                Timestamp created=rs.getTimestamp("created_at");
                m.put("issuedAt",created==null?null:Times.iso(created.toLocalDateTime()));
                return m;
            },event.tenantId(),event.id(),q,like,like,like,size,(p-1)*size);
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("items",items); out.put("total",total==null?0:total); out.put("page",p); out.put("pageSize",size);
        return out;
    }

    /** Resets a student password. Returns the new plaintext exactly once. */
    @Transactional
    public Map<String,Object> resetPassword(String eventId,String participantId,String password) {
        Authz.EventInfo event=authz.requireTenantAdmin(eventId);
        requireParticipant(event,participantId,false);
        Map<String,Object> acct=account(event,participantId);
        if(!Boolean.TRUE.equals(acct.get("exists"))) throw ApiException.notFound("该参与者尚未发放学生账号");
        String pass=password==null||password.isBlank()?Crypto.randomToken(12):password;
        if(pass.length()<8||pass.length()>72) throw ApiException.badRequest("VALIDATION_ERROR","密码长度需为 8-72 位");
        String userId=String.valueOf(acct.get("userId"));
        jdbc.update("""
            UPDATE sys_user SET password_hash=?,must_change_password=1,password_updated_at=?,failed_attempts=0,locked_until=NULL
            WHERE id=? AND tenant_id=?
            """,encoder.encode(pass),Timestamp.valueOf(Times.now()),userId,event.tenantId());
        jdbc.update("UPDATE sys_refresh_token SET revoked=1,revoked_at=? WHERE user_id=? AND revoked=0",
                Timestamp.valueOf(Times.now()),userId);
        audit.success(event,"STUDENT_PASSWORD_RESET","PARTICIPANT",participantId,participantId,"OK",Map.of("username",acct.get("username")));
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("username",acct.get("username")); out.put("password",pass); out.put("mustChangePassword",true);
        return out;
    }

    /** Enables or disables a student login without deleting the participant record. */
    @Transactional
    public Map<String,Object> setStatus(String eventId,String participantId,boolean enabled) {
        Authz.EventInfo event=authz.requireTenantAdmin(eventId);
        requireParticipant(event,participantId,false);
        Map<String,Object> acct=account(event,participantId);
        if(!Boolean.TRUE.equals(acct.get("exists"))) throw ApiException.notFound("该参与者尚未发放学生账号");
        String userId=String.valueOf(acct.get("userId"));
        jdbc.update("UPDATE sys_user SET status=? WHERE id=? AND tenant_id=?",enabled?1:0,userId,event.tenantId());
        if(!enabled) jdbc.update("UPDATE sys_refresh_token SET revoked=1,revoked_at=? WHERE user_id=? AND revoked=0",
                Timestamp.valueOf(Times.now()),userId);
        audit.success(event,enabled?"STUDENT_ACCOUNT_ENABLED":"STUDENT_ACCOUNT_DISABLED","PARTICIPANT",participantId,participantId,"OK",Map.of());
        return account(event,participantId);
    }
}
