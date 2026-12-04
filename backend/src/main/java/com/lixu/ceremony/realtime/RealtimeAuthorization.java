package com.lixu.ceremony.realtime;

import com.lixu.ceremony.auth.CurrentUser;
import com.lixu.ceremony.auth.JwtService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Pattern;

/** Authenticate native STOMP CONNECT headers and authorize every subscription; never accept client broadcasts. */
@Component
public class RealtimeAuthorization implements ChannelInterceptor {
    private static final Pattern TOPIC = Pattern.compile("^/topic/tenant/([A-Za-z0-9-]+)/event/([A-Za-z0-9-]+)/(stage\\.current|queue\\.changed|stats\\.summary)$");
    private final JwtService jwt;
    private final JdbcTemplate jdbc;

    public RealtimeAuthorization(JwtService jwt, JdbcTemplate jdbc) { this.jwt = jwt; this.jdbc = jdbc; }

    @Override public Message<?> preSend(Message<?> message, MessageChannel channel) {
        var headers = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (headers == null) throw denied();
        if (headers.getCommand() == StompCommand.CONNECT) {
            String bearer = headers.getFirstNativeHeader("Authorization");
            CurrentUser user = bearer != null && bearer.startsWith("Bearer ") ? jwt.parse(bearer.substring(7)) : null;
            if (user == null || user.student() || user.platformAdmin()) throw denied();
            headers.setUser(new UsernamePasswordAuthenticationToken(user, bearer.substring(7), List.of()));
        } else if (headers.getCommand() == StompCommand.SUBSCRIBE) {
            if (!(headers.getUser() instanceof UsernamePasswordAuthenticationToken authentication)
                    || !(authentication.getPrincipal() instanceof CurrentUser user)) throw denied();
            // A stale socket cannot subscribe again with an expired token.
            if (jwt.parse(String.valueOf(authentication.getCredentials())) == null) throw denied();
            var match = TOPIC.matcher(headers.getDestination() == null ? "" : headers.getDestination());
            if (!match.matches() || !match.group(1).equals(user.tenantId())) throw denied();
            String event = match.group(2);
            if (user.display()) {
                if (!event.equals(user.eventId()) || !"stage.current".equals(match.group(3))) throw denied();
                Integer count = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM event e JOIN tenant t ON t.id=e.tenant_id
                    WHERE e.id=? AND e.tenant_id=? AND e.deleted=0 AND t.deleted=0 AND t.status='ACTIVE'
                      AND (t.expires_at IS NULL OR t.expires_at>UTC_TIMESTAMP(3))
                    """, Integer.class,event,user.tenantId());
                if (count == null || count != 1) throw denied();
            } else {
                Integer count = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM event e JOIN sys_user u ON u.tenant_id=e.tenant_id
                    JOIN tenant t ON t.id=e.tenant_id JOIN sys_role r ON r.id=u.role_id
                    WHERE e.id=? AND e.tenant_id=? AND e.deleted=0 AND u.id=? AND u.status=1 AND u.deleted=0
                      AND t.deleted=0 AND t.status='ACTIVE' AND (t.expires_at IS NULL OR t.expires_at>UTC_TIMESTAMP(3))
                      AND (r.code='TENANT_ADMIN' OR EXISTS(SELECT 1 FROM event_member em
                          WHERE em.tenant_id=e.tenant_id AND em.event_id=e.id AND em.user_id=u.id AND em.enabled=1))
                    """, Integer.class, event, user.tenantId(), user.id());
                if (count == null || count != 1) throw denied();
            }
        } else if (headers.getCommand() == StompCommand.SEND) {
            throw denied();
        }
        return message;
    }

    private static AccessDeniedException denied() { return new AccessDeniedException("Realtime access denied"); }
}
