package com.lixu.ceremony.participant;

import com.lixu.ceremony.common.ApiException;
import com.lixu.ceremony.event.Authz;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ParticipantPaginationTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final ParticipantService service = new ParticipantService(jdbc);
    private final Authz.EventInfo event = new Authz.EventInfo(
        "event-1", "tenant-1", "Graduation", "GRAD-2026", "ONGOING", "{}", 0, 0, 0, "Hall", null, null);

    @Test
    void twentyItemPageUsesCorrectOffsetAndKeepsTotal() {
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq("tenant-1"), eq("event-1"))).thenReturn(65);
        Map<String, Object> result = service.list(event, "", "ALL", "ALL", 4, 20);
        assertEquals(65, result.get("total"));
        assertEquals(20, result.get("pageSize"));
        assertEquals(4, result.get("page"));
        verify(jdbc).queryForList(anyString(), eq("tenant-1"), eq("event-1"), eq(20), eq(60));
    }

    @Test
    void areaFilterAppliesToBothTotalAndPagedRows() {
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq("tenant-1"), eq("event-1"), eq("B%"))).thenReturn(25);
        Map<String, Object> result = service.list(event, "", "ALL", "b", 2, 20);
        assertEquals(25, result.get("total"));
        ArgumentCaptor<String> countSql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForObject(countSql.capture(), eq(Integer.class), eq("tenant-1"), eq("event-1"), eq("B%"));
        ArgumentCaptor<String> pageSql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForList(pageSql.capture(), eq("tenant-1"), eq("event-1"), eq("B%"), eq(20), eq(20));
        assertTrue(countSql.getValue().contains("UPPER(seat_no) LIKE ?"));
        assertTrue(pageSql.getValue().contains("UPPER(seat_no) LIKE ?"));
        assertTrue(pageSql.getValue().contains("p.tenant_id=? AND p.event_id=? AND p.deleted=0"));
    }

    @Test
    void searchAndAreaCombineBeforePagination() {
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq("tenant-1"), eq("event-1"),
            eq("%Student%"), eq("%Student%"), eq("%Student%"), eq("C%"))).thenReturn(1);
        service.list(event, " Student ", "ALL", "C", 1, 20);
        verify(jdbc).queryForList(anyString(), eq("tenant-1"), eq("event-1"),
            eq("%Student%"), eq("%Student%"), eq("%Student%"), eq("C%"), eq(20), eq(0));
    }

    @Test
    void wildcardAreaCannotWidenTheRequestedPartition() {
        assertThrows(ApiException.class, () -> service.list(event, "", "ALL", "%", 1, 20));
        verifyNoInteractions(jdbc);
    }
}
