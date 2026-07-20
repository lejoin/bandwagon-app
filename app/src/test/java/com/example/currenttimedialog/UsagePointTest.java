package com.example.currenttimedialog;

import org.json.JSONObject;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class UsagePointTest {
    @Test public void parsesObjectPoints() throws Exception {
        List<UsagePoint> points = UsagePoint.parse(new JSONObject("{\"data\":[{\"timestamp\":10,\"network_in_bytes\":20,\"network_out_bytes\":30}]}"));
        assertEquals(1, points.size()); assertEquals(10, points.get(0).timestamp); assertEquals(20, points.get(0).inbound); assertEquals(30, points.get(0).outbound);
    }
    @Test public void parsesCompactArrayPoints() throws Exception {
        List<UsagePoint> points = UsagePoint.parse(new JSONObject("{\"usage\":[[10,20,30],[11,40,50]]}"));
        assertEquals(2, points.size()); assertEquals(50, points.get(1).outbound);
    }
    @Test public void handlesMissingData() { assertTrue(UsagePoint.parse(new JSONObject()).isEmpty()); }
    @Test public void clampsNegativeCounters() throws Exception {
        UsagePoint point = UsagePoint.parse(new JSONObject("{\"data\":[[10,-1,-2]]}")).get(0); assertEquals(0, point.inbound); assertEquals(0, point.outbound);
    }
    @Test public void sortsPointsByTimestampForTimeline() throws Exception {
        List<UsagePoint> points = UsagePoint.parse(new JSONObject("{\"data\":[[30,1,2],[10,3,4],[20,5,6]]}"));
        assertEquals(10, points.get(0).timestamp); assertEquals(20, points.get(1).timestamp); assertEquals(30, points.get(2).timestamp);
    }
}
