package com.example.currenttimedialog;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class UsagePoint {
    public final long timestamp;
    public final long inbound;
    public final long outbound;
    public UsagePoint(long timestamp, long inbound, long outbound) { this.timestamp = timestamp; this.inbound = inbound; this.outbound = outbound; }

    public static List<UsagePoint> parse(JSONObject response) {
        List<UsagePoint> points = new ArrayList<>(); JSONArray data = response.optJSONArray("data");
        if (data == null) data = response.optJSONArray("usage"); if (data == null) return points;
        for (int i = 0; i < data.length(); i++) {
            Object item = data.opt(i); long ts = 0, in = 0, out = 0;
            if (item instanceof JSONObject o) {
                ts = number(o, "timestamp", "time", "ts"); in = number(o, "network_in_bytes", "network_in", "in"); out = number(o, "network_out_bytes", "network_out", "out");
            } else if (item instanceof JSONArray a) {
                ts = a.optLong(0); in = a.optLong(1); out = a.optLong(2);
            }
            if (ts > 0) points.add(new UsagePoint(ts, Math.max(0, in), Math.max(0, out)));
        }
        points.sort(Comparator.comparingLong(point -> point.timestamp));
        return points;
    }

    private static long number(JSONObject o, String... keys) {
        for (String key : keys) { Object value = o.opt(key); if (value instanceof Number) return ((Number) value).longValue(); if (value != null) try { return Long.parseLong(String.valueOf(value)); } catch (Exception ignored) {} }
        return 0;
    }
}
