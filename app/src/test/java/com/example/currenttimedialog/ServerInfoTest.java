package com.example.currenttimedialog;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

public class ServerInfoTest {
    @Test public void parsesOnlineServerAndUsage() throws Exception {
        ServerInfo info = ServerInfo.fromJson(new JSONObject("{\"ve_status\":\"running\",\"hostname\":\"vps1\",\"ip_addresses\":[\"1.2.3.4\",\"::1\"],\"node_location\":\"USCA_9\",\"plan_monthly_data\":1000,\"data_counter\":200,\"data_next_reset\":1735689600}"), 99);
        assertEquals(ServerInfo.State.ONLINE, info.state); assertEquals("vps1", info.hostname); assertEquals("1.2.3.4", info.ipAddress); assertEquals(1000, info.planBytes); assertEquals(1735689600, info.nextDataResetAt); assertEquals(99, info.dataUpdatedAt);
    }
    @Test public void parsesOfflineServer() throws Exception { assertEquals(ServerInfo.State.OFFLINE, ServerInfo.fromJson(new JSONObject("{\"status\":\"stopped\"}"), 0).state); }
    @Test public void suspendedTakesPriority() throws Exception { assertEquals(ServerInfo.State.SUSPENDED, ServerInfo.fromJson(new JSONObject("{\"status\":\"running\",\"is_suspended\":true}"), 0).state); }
    @Test public void parsesRealSuspendedFieldAndLiveUsage() throws Exception {
        ServerInfo info = ServerInfo.fromJson(new JSONObject("{\"ve_status\":\"running\",\"suspended\":1,\"plan_ram\":1073741824,\"mem_available_kb\":524288,\"plan_disk\":21474836480,\"ve_used_disk_space_b\":1073741824}"), 0);
        assertEquals(ServerInfo.State.SUSPENDED, info.state); assertEquals(536870912, info.availableMemoryBytes); assertEquals(536870912, info.usedMemoryBytes()); assertEquals(1073741824, info.usedDiskBytes);
    }
    @Test public void zeroAvailableMemoryMeansAllMemoryIsUsed() throws Exception { ServerInfo info = ServerInfo.fromJson(new JSONObject("{\"plan_ram\":536870912,\"mem_available_kb\":0}"), 0); assertEquals(536870912, info.usedMemoryBytes()); }
    @Test public void decimalMemoryValueIsParsed() throws Exception { ServerInfo info = ServerInfo.fromJson(new JSONObject("{\"plan_ram\":536870912,\"mem_available_kb\":\"262144.0\"}"), 0); assertEquals(268435456, info.usedMemoryBytes()); }
    @Test public void parsesRuntimeAndComplianceFields() throws Exception {
        ServerInfo info = ServerInfo.fromJson(new JSONObject("{\"swap_total_kb\":262144,\"swap_available_kb\":65536,\"load_average\":\"0.10 0.20 0.30\",\"is_cpu_throttled\":1,\"is_disk_throttled\":0,\"policy_violation\":true,\"suspended\":1,\"suspension_count\":2,\"total_abuse_points\":3,\"max_abuse_points\":5}"), 0);
        assertEquals(201326592, info.usedSwapBytes()); assertEquals("0.10 · 0.20 · 0.30", info.loadAverage); assertEquals(1, info.cpuThrottleState); assertEquals(0, info.diskThrottleState); assertTrue(info.policyViolation); assertTrue(info.suspended); assertEquals(2, info.suspensionCount); assertEquals(3, info.totalAbusePoints); assertEquals(5, info.maxAbusePoints);
    }
    @Test public void missingRuntimeFieldsRemainUnknown() { ServerInfo info = ServerInfo.fromJson(new JSONObject(), 0); assertEquals(-1, info.swapBytes); assertEquals(-1, info.usedSwapBytes()); assertEquals(-1, info.cpuThrottleState); assertEquals(-1, info.diskThrottleState); }
    @Test public void loadAverageDropsProcessCounters() throws Exception { ServerInfo info = ServerInfo.fromJson(new JSONObject("{\"load_average\":\"0.10 0.20 0.30 3/14 1234\"}"), 0); assertEquals("0.10 · 0.20 · 0.30", info.loadAverage); }
    @Test public void unknownResponseIsSafe() { ServerInfo info = ServerInfo.fromJson(new JSONObject(), 0); assertEquals(ServerInfo.State.UNKNOWN, info.state); assertEquals("", info.ipAddress); assertEquals(-1, info.availableMemoryBytes); assertEquals(-1, info.usedMemoryBytes()); }
}
