package com.example.currenttimedialog;

import org.json.JSONObject;

public final class ServerInfo {
    public enum State { ONLINE, OFFLINE, SUSPENDED, UNKNOWN }

    public final State state;
    public final String hostname;
    public final String ipAddress;
    public final String location;
    public final String operatingSystem;
    public final long planBytes;
    public final long usedBytes;
    public final long memoryBytes;
    public final long availableMemoryBytes;
    public final long diskBytes;
    public final long usedDiskBytes;
    public final long swapBytes;
    public final long availableSwapBytes;
    public final String loadAverage;
    public final int cpuThrottleState;
    public final int diskThrottleState;
    public final boolean policyViolation;
    public final boolean suspended;
    public final long suspensionCount;
    public final long totalAbusePoints;
    public final long maxAbusePoints;
    public final long nextDataResetAt;
    public final long dataUpdatedAt;

    public ServerInfo(State state, String hostname, String ipAddress, String location,
                      String operatingSystem, long planBytes, long usedBytes,
                      long memoryBytes, long availableMemoryBytes, long diskBytes,
                      long usedDiskBytes, long swapBytes, long availableSwapBytes,
                      String loadAverage, int cpuThrottleState, int diskThrottleState,
                      boolean policyViolation, boolean suspended, long suspensionCount,
                      long totalAbusePoints, long maxAbusePoints, long nextDataResetAt,
                      long dataUpdatedAt) {
        this.state = state;
        this.hostname = safe(hostname);
        this.ipAddress = safe(ipAddress);
        this.location = safe(location);
        this.operatingSystem = safe(operatingSystem);
        this.planBytes = planBytes;
        this.usedBytes = usedBytes;
        this.memoryBytes = memoryBytes;
        this.availableMemoryBytes = availableMemoryBytes;
        this.diskBytes = diskBytes;
        this.usedDiskBytes = usedDiskBytes;
        this.swapBytes = swapBytes;
        this.availableSwapBytes = availableSwapBytes;
        this.loadAverage = safe(loadAverage);
        this.cpuThrottleState = cpuThrottleState;
        this.diskThrottleState = diskThrottleState;
        this.policyViolation = policyViolation;
        this.suspended = suspended;
        this.suspensionCount = suspensionCount;
        this.totalAbusePoints = totalAbusePoints;
        this.maxAbusePoints = maxAbusePoints;
        this.nextDataResetAt = nextDataResetAt;
        this.dataUpdatedAt = dataUpdatedAt;
    }

    public static ServerInfo fromJson(JSONObject json, long now) {
        String status = first(json, "ve_status", "status", "state").toLowerCase();
        State state;
        if (truthy(json.opt("suspended")) || truthy(json.opt("is_suspended")) || status.contains("suspend")) state = State.SUSPENDED;
        else if (status.equals("running") || status.equals("online") || status.equals("1")) state = State.ONLINE;
        else if (status.equals("stopped") || status.equals("offline") || status.equals("0")) state = State.OFFLINE;
        else state = State.UNKNOWN;

        String ip = first(json, "ip_addresses", "ip_address", "main_ip");
        if (ip.startsWith("[") && ip.endsWith("]")) {
            ip = ip.substring(1, ip.length() - 1).replace("\"", "").split(",")[0].trim();
        }
        long plan = number(json, "plan_monthly_data", "monthly_data", "data_limit");
        long used = number(json, "data_counter", "data_used", "monthly_data_used");
        long swapTotalKb = optionalNumber(json, "swap_total_kb");
        long swapBytes = swapTotalKb >= 0 ? kilobytesToBytes(swapTotalKb) : optionalNumber(json, "plan_swap");
        return new ServerInfo(state, first(json, "hostname", "host_name"), ip,
                first(json, "node_location", "location", "dc"),
                first(json, "os", "os_name", "plan_os"), plan, used,
                number(json, "plan_ram", "ram", "memory"),
                kilobytesToBytes(optionalNumber(json, "mem_available_kb")),
                number(json, "plan_disk", "disk"),
                number(json, "ve_used_disk_space_b"), swapBytes,
                kilobytesToBytes(optionalNumber(json, "swap_available_kb")),
                normalizeLoadAverage(first(json, "load_average")), flag(json, "is_cpu_throttled"),
                flag(json, "is_disk_throttled"), truthy(json.opt("policy_violation")),
                truthy(json.opt("suspended")), number(json, "suspension_count"),
                number(json, "total_abuse_points"), number(json, "max_abuse_points"),
                optionalNumber(json, "data_next_reset"), now);
    }

    public long usedMemoryBytes() {
        if (memoryBytes <= 0 || availableMemoryBytes < 0) return -1;
        return Math.max(0, memoryBytes - Math.min(memoryBytes, availableMemoryBytes));
    }

    public long usedSwapBytes() {
        if (swapBytes < 0 || availableSwapBytes < 0) return -1;
        return Math.max(0, swapBytes - Math.min(swapBytes, availableSwapBytes));
    }

    private static String first(JSONObject json, String... keys) {
        for (String key : keys) {
            Object value = json.opt(key);
            if (value != null && value != JSONObject.NULL && !String.valueOf(value).isBlank()) return String.valueOf(value);
        }
        return "";
    }

    private static long number(JSONObject json, String... keys) {
        for (String key : keys) {
            Object value = json.opt(key);
            if (value instanceof Number) return ((Number) value).longValue();
            if (value != null) try { return (long) Double.parseDouble(String.valueOf(value).trim()); } catch (NumberFormatException ignored) {}
        }
        return 0;
    }

    private static long optionalNumber(JSONObject json, String key) {
        Object value = json.opt(key);
        if (value == null || value == JSONObject.NULL || String.valueOf(value).isBlank()) return -1;
        if (value instanceof Number) return ((Number) value).longValue();
        try { return (long) Double.parseDouble(String.valueOf(value).trim()); } catch (NumberFormatException ignored) { return -1; }
    }

    private static int flag(JSONObject json, String key) {
        Object value = json.opt(key);
        if (value == null || value == JSONObject.NULL || String.valueOf(value).isBlank()) return -1;
        return truthy(value) ? 1 : 0;
    }

    private static String normalizeLoadAverage(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String[] values = raw.trim().split("\\s+");
        return values.length >= 3 ? values[0] + " · " + values[1] + " · " + values[2] : raw.trim();
    }

    private static boolean truthy(Object value) {
        if (value instanceof Boolean) return (Boolean) value;
        if (value instanceof Number) return ((Number) value).longValue() != 0;
        return value != null && (String.valueOf(value).equals("1") || String.valueOf(value).equalsIgnoreCase("true") || String.valueOf(value).equalsIgnoreCase("yes"));
    }

    private static long kilobytesToBytes(long value) { if (value < 0) return -1; return value <= Long.MAX_VALUE / 1024 ? value * 1024 : -1; }

    private static String safe(String value) { return value == null ? "" : value; }
}
