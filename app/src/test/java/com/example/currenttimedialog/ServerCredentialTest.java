package com.example.currenttimedialog;

import org.junit.Test;

import static org.junit.Assert.*;

public class ServerCredentialTest {
    @Test public void acceptsValidCredential() {
        assertNull(ServerCredential.validationError("生产机", "123456", "abcdefgh12345678"));
    }

    @Test public void rejectsNonNumericVeid() {
        assertEquals("VEID 必须为数字", ServerCredential.validationError("", "12a", "abcdefgh"));
    }

    @Test public void rejectsShortApiKey() {
        assertEquals("API Key 格式不正确", ServerCredential.validationError("", "123", "short"));
    }

    @Test public void trimsCredentialValues() {
        ServerCredential value = new ServerCredential("id", " name ", " 123 ", " key-value ");
        assertEquals("name", value.name); assertEquals("123", value.veid); assertEquals("key-value", value.apiKey);
    }
}
