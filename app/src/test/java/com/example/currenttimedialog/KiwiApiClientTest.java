package com.example.currenttimedialog;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.*;

public class KiwiApiClientTest {
    @Test public void formBodyIsEncodedWithoutSecretsInUrl() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("veid", "123"); values.put("api_key", "a+b&c");
        assertEquals("veid=123&api_key=a%2Bb%26c", KiwiApiClient.encode(values));
    }

    @Test public void sanitizesSensitiveErrorValues() {
        String result = KiwiApiClient.sanitize("invalid api_key=secret123 veid:456");
        assertFalse(result.contains("secret123")); assertFalse(result.contains("456"));
        assertTrue(result.contains("***"));
    }

    @Test public void keepsOrdinaryErrorText() {
        assertEquals("temporary unavailable", KiwiApiClient.sanitize("temporary unavailable"));
    }

    @Test public void replacesBlankErrors() {
        assertEquals("操作失败", KiwiApiClient.sanitize(""));
    }
}
