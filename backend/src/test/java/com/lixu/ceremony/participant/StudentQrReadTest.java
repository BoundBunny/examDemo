package com.lixu.ceremony.participant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lixu.ceremony.common.ApiException;
import com.lixu.ceremony.common.Crypto;
import com.lixu.ceremony.common.Times;
import com.lixu.ceremony.event.Authz;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class StudentQrReadTest {
    private final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    private final QrService qr=new QrService(jdbc,new ObjectMapper(),"k1","test-qr-secret-not-for-production");
    private final Authz.EventInfo event=new Authz.EventInfo("e","t","Event","event","ONGOING","{}",0,0,0,"Venue",null,null);

    @Test void missingQrDoesNotIssueOne() {
        when(jdbc.queryForList(anyString(),eq("t"),eq("e"),eq("p"))).thenReturn(List.of());
        assertEquals("QR_NOT_ISSUED",assertThrows(ApiException.class,()->qr.pngReadOnly(event,"p",300)).code());
        verify(jdbc,never()).update(anyString(),any(Object[].class));
    }

    @Test void repeatedReadsReturnSameImageWithoutWriting() {
        String canonical="{\"pid\":\"p\",\"kid\":\"k1\"}";
        when(jdbc.queryForList(anyString(),eq("t"),eq("e"),eq("p"))).thenReturn(List.of(Map.of(
                "canonical_payload",canonical,"signing_key_id","k1","token_hash",Crypto.sha256Hex(qr.tokenOf(canonical)),
                "expires_at",Timestamp.valueOf(Times.now().plusDays(1)))));
        assertArrayEquals(qr.pngReadOnly(event,"p",300),qr.pngReadOnly(event,"p",300));
        verify(jdbc,never()).update(anyString(),any(Object[].class));
    }

    @Test void expiredQrCannotBeDisplayedOrSilentlyReissued() {
        when(jdbc.queryForList(anyString(),eq("t"),eq("e"),eq("p"))).thenReturn(List.of(Map.of(
                "expires_at",Timestamp.valueOf(Times.now().minusSeconds(1)))));
        assertEquals("QR_EXPIRED",assertThrows(ApiException.class,()->qr.pngReadOnly(event,"p",300)).code());
        verify(jdbc,never()).update(anyString(),any(Object[].class));
    }

    @Test void mysqlLocalDateTimeExpiryIsSupported() {
        String canonical="{\"pid\":\"p\",\"kid\":\"k1\"}";
        when(jdbc.queryForList(anyString(),eq("t"),eq("e"),eq("p"))).thenReturn(List.of(Map.of(
                "canonical_payload",canonical,"signing_key_id","k1","token_hash",Crypto.sha256Hex(qr.tokenOf(canonical)),
                "expires_at",Times.now().plusDays(1))));
        assertTrue(qr.pngReadOnly(event,"p",128).length>0);
        verify(jdbc,never()).update(anyString(),any(Object[].class));
    }
}
