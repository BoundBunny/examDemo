package com.lixu.ceremony.student;

import com.lixu.ceremony.common.ApiResponse;
import com.lixu.ceremony.event.Authz;
import com.lixu.ceremony.participant.QrService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/student")
public class StudentController {
    private final StudentService students;
    private final Authz authz;
    private final QrService qr;

    public StudentController(StudentService students, Authz authz, QrService qr) {
        this.students = students; this.authz = authz; this.qr = qr;
    }

    @GetMapping("/events")
    public ResponseEntity<Object> events() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.data(students.events()));
    }

    @GetMapping("/events/{eventId}")
    public ResponseEntity<Object> event(@PathVariable String eventId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.data(students.event(eventId)));
    }

    @GetMapping("/events/{eventId}/qrcode.png")
    public ResponseEntity<byte[]> qrcode(@PathVariable String eventId, @RequestParam(defaultValue="480") int size) {
        Map<String, Object> own = students.ownedRow(eventId);
        byte[] image = qr.pngReadOnly(authz.loadEvent(eventId), String.valueOf(own.get("participant_id")), size);
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).cacheControl(CacheControl.noStore()).body(image);
    }
}
