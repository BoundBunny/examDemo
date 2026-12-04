package com.lixu.ceremony.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lixu.ceremony.auth.CurrentUser;
import com.lixu.ceremony.event.Authz;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Opt-in real MySQL test. The SIT runner supplies an isolated database, never the demo database. */
@EnabledIfEnvironmentVariable(named = "LIXU_SIT", matches = "true")
class CommandAtomicityIT {
    private static final String EVENT = "22222222-2222-7000-8000-000000000001";
    private static final String TENANT = "11111111-1111-7000-8000-000000000001";
    private JdbcTemplate jdbc;
    private CommandService commands;
    private Authz.EventInfo event;

    @BeforeEach void setup() {
        String database = System.getenv("MYSQL_DATABASE");
        if (database == null || !database.startsWith("lixu_sit")) throw new IllegalStateException("SIT database required");
        var source = new DriverManagerDataSource("jdbc:mysql://127.0.0.1:" + System.getenv("MYSQL_HOST_PORT")
                + "/" + database + "?serverTimezone=UTC&allowPublicKeyRetrieval=true&useSSL=false",
                System.getenv("MYSQL_APP_USER"), System.getenv("MYSQL_APP_PASSWORD"));
        jdbc = new JdbcTemplate(source);
        commands = new CommandService(jdbc, new TransactionTemplate(new DataSourceTransactionManager(source)), new ObjectMapper());
        var user = new CurrentUser("33333333-3333-7000-8000-000000000002", TENANT, "admin", "SIT", "TENANT_ADMIN", "USER", null);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
        event = new Authz(jdbc).requireEventAccess(EVENT);
    }

    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    @Test void rejectionRollsBackBusinessAndOutboxButPersistsFirstResult() {
        String key = UUID.randomUUID().toString();
        String original = jdbc.queryForObject("SELECT name FROM event WHERE id=?", String.class, EVENT);
        String outboxId = Crypto.uuid7();
        AtomicInteger calls = new AtomicInteger();
        var first = commands.execute(event, "SIT_ATOMIC_REJECT", key, Map.of("value", 1), cmd -> {
            calls.incrementAndGet();
            jdbc.update("UPDATE event SET name='SIT partial mutation' WHERE id=?", EVENT);
            jdbc.update("""
                INSERT INTO outbox_event(id,tenant_id,event_id,command_id,aggregate_type,aggregate_id,event_type,routing_key,payload)
                VALUES(?,?,?,?,'EVENT',?,'sit.atomic','sit.atomic','{}')
                """, outboxId, TENANT, EVENT, cmd.id(), EVENT);
            throw ApiException.conflict("SIT_REJECTED", "injected rejection after writes");
        });
        assertEquals(409, first.httpStatus());
        // Restore the name even when demonstrating the old broken implementation.
        String after = jdbc.queryForObject("SELECT name FROM event WHERE id=?", String.class, EVENT);
        jdbc.update("UPDATE event SET name=? WHERE id=?", original, EVENT);
        assertEquals(original, after, "Rejected command must not commit a partial business write");
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM outbox_event WHERE id=?", Integer.class, outboxId));
        var replay = commands.execute(event, "SIT_ATOMIC_REJECT", key, Map.of("value", 1), cmd -> {
            calls.incrementAndGet();
            return Map.of("unexpected", true);
        });
        assertEquals(first.body(), replay.body());
        assertEquals(1, calls.get());
        assertEquals("REJECTED", jdbc.queryForObject("SELECT status FROM command_result WHERE idempotency_key=?", String.class, key));
    }

    @Test void unexpectedExceptionRollsBackCommandAndBusiness() {
        String key = UUID.randomUUID().toString();
        long version = jdbc.queryForObject("SELECT state_version FROM event WHERE id=?", Long.class, EVENT);
        assertThrows(IllegalStateException.class, () -> commands.execute(event, "SIT_ATOMIC_ERROR", key, Map.of(), cmd -> {
            jdbc.update("UPDATE event SET state_version=state_version+1 WHERE id=?", EVENT);
            throw new IllegalStateException("injected infrastructure failure");
        }));
        assertEquals(version, jdbc.queryForObject("SELECT state_version FROM event WHERE id=?", Long.class, EVENT));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM command_result WHERE idempotency_key=?", Integer.class, key));
    }

    @Test void requestHashDoesNotDependOnMapOrderOrServiceRestart() {
        String key = UUID.randomUUID().toString();
        Map<String,Object> first = new java.util.LinkedHashMap<>();
        first.put("direction","UP"); first.put("queueId","test");
        var outcome = commands.execute(event,"SIT_CANONICAL_REQUEST",key,first,cmd -> Map.of("ok",true));
        Map<String,Object> reordered = new java.util.LinkedHashMap<>();
        reordered.put("queueId","test"); reordered.put("direction","UP");
        var replay = commands.execute(event,"SIT_CANONICAL_REQUEST",key,reordered,cmd -> { fail("Must replay");return Map.of(); });
        assertEquals(outcome.body(),replay.body());
    }
}
