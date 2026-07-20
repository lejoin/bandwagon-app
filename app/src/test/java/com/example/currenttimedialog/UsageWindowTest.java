package com.example.currenttimedialog;

import org.junit.Test;

import java.util.List;
import java.util.TimeZone;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class UsageWindowTest {
    @Test public void filtersCurrentCalendarDay() {
        List<UsagePoint> values = List.of(new UsagePoint(1717977599, 1, 2), new UsagePoint(1717977600, 3, 4), new UsagePoint(1718020800, 5, 6));
        List<UsagePoint> result = UsageWindow.today(values, TimeZone.getTimeZone("UTC"));
        assertEquals(2, result.size()); assertEquals(1717977600, result.get(0).timestamp);
    }

    @Test public void filtersTrailingSevenDaysFromLatestSample() {
        long latest = 2_000_000_000L; List<UsagePoint> values = List.of(new UsagePoint(latest - 8 * 86400, 1, 1), new UsagePoint(latest - 7 * 86400, 2, 2), new UsagePoint(latest, 3, 3));
        assertEquals(2, UsageWindow.trailingDays(values, 7).size());
    }

    @Test public void supportsMillisecondTimestamps() {
        long latest = 2_000_000_000_000L; List<UsagePoint> values = List.of(new UsagePoint(latest - 31L * 86400 * 1000, 1, 1), new UsagePoint(latest, 2, 2));
        assertEquals(1, UsageWindow.trailingDays(values, 30).size());
    }

    @Test public void totalsInboundAndOutbound() {
        List<UsagePoint> values = List.of(new UsagePoint(1, 10, 20), new UsagePoint(2, 30, 40));
        assertEquals(40, UsageWindow.inboundTotal(values)); assertEquals(60, UsageWindow.outboundTotal(values)); assertTrue(UsageWindow.today(List.of()).isEmpty());
    }
}
