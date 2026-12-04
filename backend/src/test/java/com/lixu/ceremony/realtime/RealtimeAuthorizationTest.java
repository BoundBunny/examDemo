package com.lixu.ceremony.realtime;

import com.lixu.ceremony.auth.CurrentUser;
import com.lixu.ceremony.auth.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RealtimeAuthorizationTest {
    final JwtService jwt = mock(JwtService.class);
    final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    final RealtimeAuthorization guard = new RealtimeAuthorization(jwt,jdbc);
    final CurrentUser admin = new CurrentUser("a","tenant-a","admin","Admin","TENANT_ADMIN","USER",null);
    final CurrentUser display = new CurrentUser("d","tenant-a","screen","Screen","DISPLAY","DISPLAY","event-a");

    Message<byte[]> frame(StompCommand command, CurrentUser user, String destination) {
        var headers = StompHeaderAccessor.create(command);
        if (user != null) headers.setUser(new UsernamePasswordAuthenticationToken(user,"token",List.of()));
        if (destination != null) headers.setDestination(destination);
        headers.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], headers.getMessageHeaders());
    }

    @Test void anonymousConnectIsDenied() {
        assertThrows(AccessDeniedException.class, () -> guard.preSend(frame(StompCommand.CONNECT,null,null),null));
    }
    @Test void studentConnectIsDeniedEvenWithValidJwt() {
        when(jwt.parse("student")).thenReturn(new CurrentUser("s","tenant-a","s","S","STUDENT","USER",null));
        var headers = StompHeaderAccessor.create(StompCommand.CONNECT);
        headers.addNativeHeader("Authorization","Bearer student"); headers.setLeaveMutable(true);
        assertThrows(AccessDeniedException.class, () -> guard.preSend(MessageBuilder.createMessage(new byte[0],headers.getMessageHeaders()),null));
    }
    @Test void crossTenantSubscriptionIsDeniedBeforeQuery() {
        when(jwt.parse("token")).thenReturn(admin);
        assertThrows(AccessDeniedException.class, () -> guard.preSend(frame(StompCommand.SUBSCRIBE,admin,"/topic/tenant/tenant-b/event/event-a/stage.current"),null));
        verifyNoInteractions(jdbc);
    }
    @Test void wildcardSubscriptionIsDenied() {
        when(jwt.parse("token")).thenReturn(admin);
        assertThrows(AccessDeniedException.class, () -> guard.preSend(frame(StompCommand.SUBSCRIBE,admin,"/topic/tenant/tenant-a/event/*/stage.current"),null));
    }
    @Test void clientSendCannotImpersonateServerBroadcast() {
        assertThrows(AccessDeniedException.class, () -> guard.preSend(frame(StompCommand.SEND,admin,"/topic/tenant/tenant-a/event/event-a/stage.current"),null));
    }
    @Test void displayCannotSubscribeQueueChanges() {
        when(jwt.parse("token")).thenReturn(display);
        assertThrows(AccessDeniedException.class, () -> guard.preSend(frame(StompCommand.SUBSCRIBE,display,"/topic/tenant/tenant-a/event/event-a/queue.changed"),null));
    }
    @Test void expiredJwtCannotSubscribeAgain() {
        when(jwt.parse("token")).thenReturn(null);
        assertThrows(AccessDeniedException.class, () -> guard.preSend(frame(StompCommand.SUBSCRIBE,admin,"/topic/tenant/tenant-a/event/event-a/stage.current"),null));
    }
}
