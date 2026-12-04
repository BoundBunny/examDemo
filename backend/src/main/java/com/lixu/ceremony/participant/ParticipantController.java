package com.lixu.ceremony.participant;

import com.lixu.ceremony.common.ApiResponse;
import com.lixu.ceremony.common.AuditService;
import com.lixu.ceremony.common.CommandService;
import com.lixu.ceremony.event.Authz;
import com.lixu.ceremony.student.StudentAccountService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/events/{eventId}")
public class ParticipantController {
    private static final Set<String> READ_ROLES = Set.of("ENTRY_STAFF", "QUEUE_STAFF", "STAGE_STAFF", "TENANT_ADMIN");
    private final Authz authz;
    private final ParticipantService participants;
    private final QrService qr;
    private final AuditService audit;
    private final StudentAccountService studentAccounts;
    private final CommandService commands;

    public ParticipantController(Authz authz, ParticipantService participants, QrService qr, AuditService audit,
                                 StudentAccountService studentAccounts, CommandService commands) {
        this.authz = authz; this.participants = participants; this.qr = qr; this.audit = audit;
        this.studentAccounts = studentAccounts;
        this.commands = commands;
    }

    @GetMapping("/participants")
    public Map<String, Object> list(@PathVariable String eventId,
                                    @RequestParam(defaultValue = "") String search,
                                    @RequestParam(defaultValue = "ALL") String status,
                                    @RequestParam(defaultValue = "ALL") String area,
                                    @RequestParam(defaultValue = "1") int page,
                                    @RequestParam(defaultValue = "20") int pageSize) {
        Authz.EventInfo e = authz.requireAnyEventRole(eventId, READ_ROLES);
        return ApiResponse.data(participants.list(e, search, status, area, page, pageSize));
    }

    @GetMapping("/participants/export")
    public ResponseEntity<byte[]> export(@PathVariable String eventId) {
        Authz.EventInfo e = authz.requireAnyEventRole(eventId, READ_ROLES);
        byte[] csv = participants.exportCsv(e);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("text/csv; charset=UTF-8"));
        headers.set(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"participants-" + eventId + ".csv\"");
        return new ResponseEntity<>(csv, headers, org.springframework.http.HttpStatus.OK);
    }

    public record ImportRequest(List<Map<String, Object>> rows) {}

    @PostMapping("/participants/import/preview")
    public Map<String, Object> importPreview(@PathVariable String eventId, @RequestBody ImportRequest req) {
        Authz.EventInfo e = authz.requireTenantAdmin(eventId);
        return ApiResponse.data(participants.previewImport(e, req.rows() == null ? List.of() : req.rows()));
    }

    @PostMapping("/participants/import/commit")
    public Map<String, Object> importCommit(@PathVariable String eventId, @RequestBody ImportRequest req) {
        Authz.EventInfo e = authz.requireTenantAdmin(eventId);
        Map<String, Object> result = participants.commitImport(e, req.rows() == null ? List.of() : req.rows());
        audit.success(e, "PARTICIPANT_IMPORTED", "EVENT", eventId, null, "OK", result);
        return ApiResponse.data(result);
    }

    @GetMapping("/participants/{participantId}")
    public Map<String, Object> get(@PathVariable String eventId, @PathVariable String participantId) {
        Authz.EventInfo e = authz.requireAnyEventRole(eventId, READ_ROLES);
        return ApiResponse.data(participants.get(e, participantId));
    }

    @PostMapping("/participants")
    @Transactional
    public ResponseEntity<Map<String, Object>> create(@PathVariable String eventId, @RequestBody Map<String, Object> body) {
        Authz.EventInfo e = authz.requireTenantAdmin(eventId);
        Map<String, Object> view = participants.create(e, body);
        String participantId = String.valueOf(view.get("id"));
        boolean withAccount = Boolean.TRUE.equals(body.get("createStudentAccount"))
                || "true".equals(String.valueOf(body.get("createStudentAccount")));
        if (withAccount) {
            Object pw = body.get("studentPassword");
            String password = pw == null ? null : String.valueOf(pw);
            view.put("studentCredential", studentAccounts.issueForNewParticipant(e, participantId, password));
        }
        audit.success(e, "PARTICIPANT_CREATED", "PARTICIPANT", participantId, participantId, "OK",
                Map.of("code", view.get("code"), "studentAccount", withAccount));
        return ResponseEntity.status(201).body(ApiResponse.data(view));
    }

    @PutMapping("/participants/{participantId}")
    public Map<String, Object> update(@PathVariable String eventId, @PathVariable String participantId,
                                      @RequestBody Map<String, Object> body) {
        Authz.EventInfo e = authz.requireTenantAdmin(eventId);
        Map<String, Object> view = participants.update(e, participantId, body);
        audit.success(e, "PARTICIPANT_UPDATED", "PARTICIPANT", participantId, participantId, "OK", Map.of());
        return ApiResponse.data(view);
    }

    @DeleteMapping("/participants/{participantId}")
    public Map<String, Object> delete(@PathVariable String eventId, @PathVariable String participantId) {
        Authz.EventInfo e = authz.requireTenantAdmin(eventId);
        participants.delete(e, participantId);
        audit.success(e, "PARTICIPANT_DELETED", "PARTICIPANT", participantId, participantId, "OK", Map.of());
        return ApiResponse.data(Map.of("deleted", true));
    }

    @GetMapping({"/participants/{participantId}/qrcode", "/participants/{participantId}/qrcode.png"})
    public ResponseEntity<byte[]> qrcode(@PathVariable String eventId, @PathVariable String participantId,
                                         @RequestParam(defaultValue = "360") int size,
                                         @RequestParam(defaultValue = "0") int download) {
        Authz.EventInfo e = authz.requireAnyEventRole(eventId, READ_ROLES);
        participants.get(e, participantId);
        byte[] png = qr.png(e, participantId, size);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.IMAGE_PNG);
        if (download == 1) {
            headers.set(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + participantId + ".png\"");
        }
        return new ResponseEntity<>(png, headers, org.springframework.http.HttpStatus.OK);
    }

    @PostMapping("/participants/{participantId}/qrcode/reissue")
    public ResponseEntity<Object> reissue(@PathVariable String eventId, @PathVariable String participantId,
            @RequestHeader(value="Idempotency-Key",required=false) String key) {
        Authz.EventInfo e = authz.requireTenantAdmin(eventId);
        var outcome=commands.execute(e,"QR_REISSUE",key,Map.of("participantId",participantId),cmd -> {
        participants.get(e, participantId);
        Map<String, Object> issued = qr.reissue(e, participantId);
        audit.success(e, "QR_REISSUED", "PARTICIPANT", participantId, participantId, "OK", Map.of());
        return Map.of("reissued", true, "tokenVersion", issued.get("tokenVersion"));
        });
        return ResponseEntity.status(outcome.httpStatus()).body(outcome.body());
    }
}
