package com.example.currenttimedialog;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

public final class AuditEntry {
    public final long timestampSeconds;
    public final String action;
    public final String ipAddress;
    public final String status;
    public final String detail;

    private AuditEntry(JSONObject value) {
        this.timestampSeconds = number(value, "timestamp", "time", "ts", "date");
        String namedAction = first(value, "action", "event", "operation", "request");
        String type = first(value, "type");
        this.action = !namedAction.isBlank() ? namedAction : (type.isBlank() ? "" : "记录类型 " + type);
        this.ipAddress = ipAddress(value);
        this.status = first(value, "status", "result", "outcome");
        this.detail = detail(value);
    }

    public static List<AuditEntry> parse(JSONObject response) {
        List<AuditEntry> result = new ArrayList<>();
        Object raw = firstCollection(response, "log_entries", "data", "auditLog", "audit_log", "log", "logs", "entries");
        if (raw instanceof String text) {
            try { raw = new JSONArray(text); } catch (Exception ignored) { }
        }
        if (raw instanceof JSONArray array) {
            for (int i = 0; i < array.length(); i++) { Object item = array.opt(i); if (item instanceof JSONObject value) result.add(new AuditEntry(value)); }
        } else if (raw instanceof JSONObject object) {
            Iterator<String> keys = object.keys(); while (keys.hasNext()) { Object item = object.opt(keys.next()); if (item instanceof JSONObject value) result.add(new AuditEntry(value)); }
        }
        return result;
    }

    private static Object firstCollection(JSONObject value, String... keys) {
        for (String key : keys) { Object item = value.opt(key); if (item instanceof JSONArray || item instanceof JSONObject || item instanceof String) return item; }
        return null;
    }

    private static String detail(JSONObject value) {
        String explicit = first(value, "summary", "message", "description", "details", "data");
        if (!explicit.isBlank()) return explicit;
        StringBuilder result = new StringBuilder(); Iterator<String> keys = value.keys();
        while (keys.hasNext()) {
            String key = keys.next(); if (key.matches("timestamp|time|ts|date|action|event|type|operation|request|ip|ipv4|ip_address|remote_ip|requestor_ipv4|status|result|outcome|summary")) continue;
            Object item = value.opt(key); if (item == null || item == JSONObject.NULL) continue;
            if (result.length() > 0) result.append(" · "); result.append(key).append(": ").append(item);
        }
        return result.toString();
    }

    private static String ipAddress(JSONObject value) {
        String text = first(value, "ip", "ipv4", "ip_address", "remote_ip");
        if (!text.isBlank()) return text;
        Object raw = value.opt("requestor_ipv4");
        if (raw == null || raw == JSONObject.NULL) return "";
        try {
            long packed = raw instanceof Number number ? number.longValue() : Long.parseLong(String.valueOf(raw));
            if (packed < 0) packed += 1L << 32;
            if (packed < 0 || packed > 0xffffffffL) return String.valueOf(raw);
            return ((packed >>> 24) & 255) + "." + ((packed >>> 16) & 255) + "." + ((packed >>> 8) & 255) + "." + (packed & 255);
        } catch (Exception ignored) { return String.valueOf(raw); }
    }

    private static String first(JSONObject value, String... keys) {
        for (String key : keys) { Object item = value.opt(key); if (item != null && item != JSONObject.NULL && !String.valueOf(item).isBlank()) return String.valueOf(item); }
        return "";
    }

    private static long number(JSONObject value, String... keys) {
        for (String key : keys) { Object item = value.opt(key); if (item instanceof Number number) return number.longValue(); if (item != null) try { return Long.parseLong(String.valueOf(item)); } catch (Exception ignored) { } }
        return 0;
    }
}
