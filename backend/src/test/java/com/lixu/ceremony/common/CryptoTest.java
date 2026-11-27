package com.lixu.ceremony.common;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CryptoTest {
    @Test
    void uuid7IsUniqueAndWellFormed() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 2000; i++) {
            String id = Crypto.uuid7();
            assertTrue(id.matches("^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$"), id);
            assertTrue(seen.add(id));
        }
    }

    @Test
    void hmacIsDeterministicAndSensitiveToInput() {
        byte[] key = "unit-test-secret".getBytes();
        String a = Crypto.hmacSha256Base64Url("payload", key);
        String b = Crypto.hmacSha256Base64Url("payload", key);
        String c = Crypto.hmacSha256Base64Url("payload2", key);
        assertEquals(a, b);
        assertNotEquals(a, c);
        assertFalse(a.contains("="));
    }

    @Test
    void sha256MatchesKnownVector() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                Crypto.sha256Hex("abc"));
    }

    @Test
    void constantTimeEqualsBehaves() {
        assertTrue(Crypto.constantTimeEquals("abc", "abc"));
        assertFalse(Crypto.constantTimeEquals("abc", "abd"));
        assertFalse(Crypto.constantTimeEquals("abc", null));
    }
}
