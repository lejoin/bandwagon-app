package com.example.currenttimedialog;

import org.json.JSONObject;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class StorageRecordTest {
    @Test public void parsesAndExpandsSnapshotFields() throws Exception {
        JSONObject response = new JSONObject("{\"snapshots\":[{\"fileName\":\"snapshot-668127-1784083446-2026-07-14-test.tar.gz\",\"os\":\"centos-7\",\"description\":\"eW9uZ2ppdQ==\",\"size\":\"1834858432\",\"md5\":\"abc\",\"sticky\":true,\"uncompressed\":11811160064,\"purgesIn\":-1,\"downloadLinkSSL\":\"https://example.test/file\"}]}" );
        List<StorageRecord> records = StorageRecord.parse(response, false); assertEquals(1, records.size()); StorageRecord record = records.get(0);
        assertEquals("yongjiu", record.description); assertEquals(1784083446L, record.timestampSeconds); assertEquals(1834858432L, record.sizeBytes); assertEquals(11811160064L, record.uncompressedBytes); assertEquals("永久保留", record.retentionLabel()); assertEquals("https://example.test/file", record.downloadLink);
    }

    @Test public void parsesBackupMapAndToken() throws Exception {
        JSONObject response = new JSONObject("{\"backups\":{\"token123\":{\"size\":1834741760,\"os\":\"centos-7\",\"md5\":\"hash\",\"timestamp\":1784083566}}}");
        StorageRecord record = StorageRecord.parse(response, true).get(0); assertTrue(record.backup); assertEquals("token123", record.token); assertEquals(1784083566L, record.timestampSeconds); assertEquals("系统自动备份", record.retentionLabel());
    }

    @Test public void fallsBackWhenDescriptionIsNotBase64() { assertEquals("production", StorageRecord.decodeDescription("production")); }
    @Test public void handlesMissingCollections() { assertTrue(StorageRecord.parse(new JSONObject(), false).isEmpty()); }
}
