package com.example.currenttimedialog;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Iterator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class StorageRecord {
    private static final Pattern SNAPSHOT_TIME = Pattern.compile("snapshot-[^-]+-([0-9]{9,12})-");

    public final boolean backup;
    public final String token;
    public final String fileName;
    public final String description;
    public final String operatingSystem;
    public final String md5;
    public final String downloadLink;
    public final long sizeBytes;
    public final long uncompressedBytes;
    public final long timestampSeconds;
    public final boolean sticky;
    public final long purgesInSeconds;

    private StorageRecord(boolean backup, String token, JSONObject value) {
        this.backup = backup;
        this.token = safe(token);
        this.fileName = value.optString("fileName", "");
        this.description = decodeDescription(value.optString("description", ""));
        this.operatingSystem = value.optString("os", "");
        this.md5 = value.optString("md5", "");
        this.downloadLink = first(value.optString("downloadLinkSSL", ""), value.optString("downloadLink", ""));
        this.sizeBytes = number(value, "size");
        this.uncompressedBytes = number(value, "uncompressed");
        long explicitTimestamp = number(value, "timestamp");
        this.timestampSeconds = explicitTimestamp > 0 ? explicitTimestamp : timestampFromFileName(fileName);
        this.sticky = value.optBoolean("sticky", false);
        this.purgesInSeconds = value.has("purgesIn") ? number(value, "purgesIn") : Long.MIN_VALUE;
    }

    public static List<StorageRecord> parse(JSONObject response, boolean backups) {
        List<StorageRecord> result = new ArrayList<>();
        Object raw = response.opt(backups ? "backups" : "snapshots");
        if (raw instanceof JSONArray array) {
            for (int i = 0; i < array.length(); i++) {
                Object item = array.opt(i);
                if (item instanceof JSONObject object) result.add(new StorageRecord(false, String.valueOf(i + 1), object));
            }
        } else if (raw instanceof JSONObject object) {
            Iterator<String> keys = object.keys();
            while (keys.hasNext()) {
                String token = keys.next(); Object item = object.opt(token);
                if (item instanceof JSONObject value) result.add(new StorageRecord(backups, token, value));
            }
        }
        return result;
    }

    public String displayName(int position) {
        if (!description.isBlank()) return description;
        return backup ? "自动备份 " + position : "快照 " + position;
    }

    public String retentionLabel() {
        if (backup) return "系统自动备份";
        if (sticky || purgesInSeconds < 0) return "永久保留";
        if (purgesInSeconds == Long.MIN_VALUE) return "保留状态未知";
        if (purgesInSeconds < 3600) return Math.max(0, purgesInSeconds / 60) + " 分钟后清理";
        if (purgesInSeconds < 86400) return purgesInSeconds / 3600 + " 小时后清理";
        return purgesInSeconds / 86400 + " 天后清理";
    }

    static String decodeDescription(String encoded) {
        if (encoded == null || encoded.isBlank()) return "";
        String candidate = encoded.trim();
        if (candidate.length() % 4 != 0 || !candidate.matches("[A-Za-z0-9+/]*={0,2}")) return encoded;
        try {
            String value = new String(Base64.getDecoder().decode(candidate), StandardCharsets.UTF_8).trim();
            if (!value.isBlank() && value.indexOf('\uFFFD') < 0 && value.chars().allMatch(c -> c >= 32 || Character.isWhitespace(c))) return value;
        } catch (Exception ignored) { }
        return encoded;
    }

    static long timestampFromFileName(String fileName) {
        Matcher matcher = SNAPSHOT_TIME.matcher(safe(fileName));
        if (!matcher.find()) return 0;
        try { return Long.parseLong(matcher.group(1)); } catch (NumberFormatException ignored) { return 0; }
    }

    private static long number(JSONObject value, String key) {
        Object raw = value.opt(key);
        if (raw instanceof Number number) return number.longValue();
        if (raw != null) try { return Long.parseLong(String.valueOf(raw)); } catch (Exception ignored) { }
        return 0;
    }

    private static String first(String one, String two) { return one != null && !one.isBlank() ? one : safe(two); }
    private static String safe(String value) { return value == null ? "" : value; }
}
