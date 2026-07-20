package com.example.currenttimedialog;

import org.json.JSONObject;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class AuditEntryTest {
    @Test public void parsesCommonAuditFields() throws Exception {
        JSONObject response = new JSONObject("{\"log\":[{\"timestamp\":1784083566,\"action\":\"restart\",\"ip\":\"1.2.3.4\",\"status\":\"success\",\"message\":\"VPS restarted\"}]}");
        List<AuditEntry> entries = AuditEntry.parse(response); assertEquals(1, entries.size()); AuditEntry entry = entries.get(0);
        assertEquals(1784083566L, entry.timestampSeconds); assertEquals("restart", entry.action); assertEquals("1.2.3.4", entry.ipAddress); assertEquals("success", entry.status); assertEquals("VPS restarted", entry.detail);
    }

    @Test public void parsesStringEncodedArray() throws Exception {
        JSONObject response = new JSONObject("{\"audit_log\":\"[{\\\"time\\\":10,\\\"event\\\":\\\"login\\\"}]\"}");
        assertEquals("login", AuditEntry.parse(response).get(0).action);
    }

    @Test public void handlesMissingLog() { assertTrue(AuditEntry.parse(new JSONObject()).isEmpty()); }

    @Test public void parsesRealKiwiLogEntriesShape() throws Exception {
        JSONObject response = new JSONObject("{\"error\":0,\"log_entries\":[{\"timestamp\":1700000000,\"requestor_ipv4\":3232235777,\"type\":2,\"summary\":\"API request completed\"}]}");
        AuditEntry entry = AuditEntry.parse(response).get(0);
        assertEquals(1700000000L, entry.timestampSeconds);
        assertEquals("192.168.1.1", entry.ipAddress);
        assertEquals("记录类型 2", entry.action);
        assertEquals("API request completed", entry.detail);
    }

    @Test public void parsesSignedPackedIpv4() throws Exception {
        JSONObject response = new JSONObject("{\"log_entries\":[{\"requestor_ipv4\":-1062731519}]}");
        assertEquals("192.168.1.1", AuditEntry.parse(response).get(0).ipAddress);
    }
}
