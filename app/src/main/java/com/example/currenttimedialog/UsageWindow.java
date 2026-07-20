package com.example.currenttimedialog;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Comparator;
import java.util.List;
import java.util.TimeZone;

public final class UsageWindow {
    private UsageWindow() { }

    public static List<UsagePoint> today(List<UsagePoint> values) { return today(values, TimeZone.getDefault()); }

    static List<UsagePoint> today(List<UsagePoint> values, TimeZone zone) {
        if (values.isEmpty()) return new ArrayList<>();
        long latest = latestSeconds(values); Calendar calendar = Calendar.getInstance(zone); calendar.setTimeInMillis(latest * 1000L);
        calendar.set(Calendar.HOUR_OF_DAY, 0); calendar.set(Calendar.MINUTE, 0); calendar.set(Calendar.SECOND, 0); calendar.set(Calendar.MILLISECOND, 0);
        return between(values, calendar.getTimeInMillis() / 1000L, latest);
    }

    public static List<UsagePoint> trailingDays(List<UsagePoint> values, int days) {
        if (values.isEmpty() || days <= 0) return new ArrayList<>();
        long latest = latestSeconds(values); return between(values, latest - days * 86400L, latest);
    }

    public static long inboundTotal(List<UsagePoint> values) { long total = 0; for (UsagePoint point : values) total += point.inbound; return total; }
    public static long outboundTotal(List<UsagePoint> values) { long total = 0; for (UsagePoint point : values) total += point.outbound; return total; }

    private static List<UsagePoint> between(List<UsagePoint> values, long start, long end) {
        List<UsagePoint> result = new ArrayList<>();
        for (UsagePoint point : values) { long timestamp = seconds(point.timestamp); if (timestamp >= start && timestamp <= end) result.add(point); }
        result.sort(Comparator.comparingLong(point -> point.timestamp)); return result;
    }

    private static long latestSeconds(List<UsagePoint> values) { long latest = 0; for (UsagePoint point : values) latest = Math.max(latest, seconds(point.timestamp)); return latest; }
    private static long seconds(long timestamp) { return timestamp > 10_000_000_000L ? timestamp / 1000L : timestamp; }
}
