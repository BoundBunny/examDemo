package com.lixu.ceremony.stage;

import com.lixu.ceremony.auth.CurrentUser;
import com.lixu.ceremony.auth.JwtService;
import com.lixu.ceremony.common.ApiResponse;
import com.lixu.ceremony.event.Authz;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** An administrator can pair a screen without giving it any user write privileges. */
@RestController
@RequestMapping("/api/events/{eventId}")
public class DisplayController {
    private final Authz authz;
    private final JwtService jwt;
    public DisplayController(Authz authz, JwtService jwt) { this.authz = authz; this.jwt = jwt; }
    @PostMapping("/display-token")
    public ResponseEntity<Object> issue(@PathVariable String eventId) {
        var event = authz.requireTenantAdmin(eventId);
        var device = new CurrentUser("display:" + event.id(),event.tenantId(),"display","Display","DISPLAY","DISPLAY",event.id());
        String token = jwt.issueDisplay(device);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.data(
            Map.of("token",token,"eventId",event.id(),"expiresIn",43200,
                "displayPath","/events/" + event.id() + "/display#token=" + token)));
    }
}
