package com.example.currenttimedialog;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class UsageChartView extends View {
    private final List<UsagePoint> points;
    private final Paint grid = new Paint(1), axisText = new Paint(1), inboundLine = new Paint(1), inboundFill = new Paint(1), outboundLine = new Paint(1), marker = new Paint(1), selectionLine = new Paint(1), tooltip = new Paint(1);
    private boolean showInbound = true, showOutbound = true;
    private int selectedIndex = -1;
    private float touchDownX, touchDownY;

    public UsageChartView(Context context, List<UsagePoint> values) {
        super(context);
        points = new ArrayList<>(values); points.sort(Comparator.comparingLong(point -> point.timestamp)); setMinimumHeight(dp(260));
        grid.setColor(0xffdfe5e3); grid.setStrokeWidth(dp(1));
        axisText.setColor(0xff737982); axisText.setTextSize(dp(10));
        inboundLine.setColor(0xff18a77a); inboundLine.setStrokeWidth(dp(2.4f)); inboundLine.setStyle(Paint.Style.STROKE); inboundLine.setStrokeCap(Paint.Cap.ROUND); inboundLine.setStrokeJoin(Paint.Join.ROUND);
        inboundFill.setColor(0x3218a77a); inboundFill.setStyle(Paint.Style.FILL);
        outboundLine.setColor(0xff315efb); outboundLine.setStrokeWidth(dp(2.2f)); outboundLine.setStyle(Paint.Style.STROKE); outboundLine.setStrokeCap(Paint.Cap.ROUND); outboundLine.setStrokeJoin(Paint.Join.ROUND);
        marker.setStyle(Paint.Style.FILL);
        selectionLine.setColor(0xff65736f); selectionLine.setStrokeWidth(dp(1));
        tooltip.setColor(0xee173f35); tooltip.setStyle(Paint.Style.FILL);
        setContentDescription("网络流量时间线，绿色面积与折线为入站流量，蓝色折线为出站流量，共 " + points.size() + " 个数据点");
    }

    public void setSeriesVisible(boolean inbound, boolean outbound) {
        if (!inbound && !outbound) return;
        showInbound = inbound; showOutbound = outbound;
        setContentDescription("网络流量时间线，" + (inbound ? "显示入站流量，" : "隐藏入站流量，") + (outbound ? "显示出站流量，" : "隐藏出站流量，") + "共 " + points.size() + " 个数据点");
        invalidate();
    }

    @Override protected void onMeasure(int width, int height) { setMeasuredDimension(MeasureSpec.getSize(width), resolveSize(dp(260), height)); }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float left = dp(48), right = getWidth() - dp(12), top = dp(20), bottom = getHeight() - dp(44);
        if (points.isEmpty()) { axisText.setTextAlign(Paint.Align.CENTER); axisText.setTextSize(dp(12)); canvas.drawText("暂无可绘制数据", getWidth() / 2f, getHeight() / 2f, axisText); return; }

        long max = 1; for (UsagePoint point : points) { if (showInbound) max = Math.max(max, point.inbound); if (showOutbound) max = Math.max(max, point.outbound); }
        drawHorizontalAxis(canvas, left, right, top, bottom, max);
        drawTimeline(canvas, left, right, top, bottom);
        if (points.size() < 2) return;

        long firstTime = points.get(0).timestamp, lastTime = points.get(points.size() - 1).timestamp;
        if (showInbound) { drawInboundArea(canvas, left, right, top, bottom, max, firstTime, lastTime); drawLine(canvas, inboundLine, true, left, right, top, bottom, max, firstTime, lastTime); }
        if (showOutbound) drawLine(canvas, outboundLine, false, left, right, top, bottom, max, firstTime, lastTime);
        drawLastMarkers(canvas, left, right, top, bottom, max, firstTime, lastTime);
        if (selectedIndex >= 0) drawSelection(canvas, left, right, top, bottom, max, firstTime, lastTime);
    }

    private void drawHorizontalAxis(Canvas canvas, float left, float right, float top, float bottom, long max) {
        axisText.setTextAlign(Paint.Align.RIGHT); axisText.setTextSize(dp(10));
        for (int i = 0; i <= 4; i++) {
            float y = top + (bottom - top) * i / 4f; canvas.drawLine(left, y, right, y, grid);
            long value = Math.round(max * (4 - i) / 4d); canvas.drawText(formatBytes(value), left - dp(6), y + dp(3), axisText);
        }
    }

    private void drawTimeline(Canvas canvas, float left, float right, float top, float bottom) {
        int count = Math.min(4, points.size()); long first = points.get(0).timestamp, last = points.get(points.size() - 1).timestamp;
        axisText.setTextSize(dp(10));
        for (int tick = 0; tick < count; tick++) {
            long timestamp = count == 1 ? first : first + Math.round((last - first) * tick / (count - 1d)); float x = count == 1 ? left : left + (right - left) * tick / (count - 1f);
            axisText.setTextAlign(tick == 0 ? Paint.Align.LEFT : tick == count - 1 ? Paint.Align.RIGHT : Paint.Align.CENTER);
            canvas.drawLine(x, top, x, bottom, grid); canvas.drawText(formatTime(timestamp, last - first), x, bottom + dp(22), axisText);
        }
    }

    private void drawInboundArea(Canvas canvas, float left, float right, float top, float bottom, long max, long first, long last) {
        Path area = new Path(); area.moveTo(left, bottom);
        for (UsagePoint point : points) area.lineTo(xFor(point.timestamp, first, last, left, right), yFor(point.inbound, max, top, bottom));
        area.lineTo(right, bottom); area.close(); canvas.drawPath(area, inboundFill);
    }

    private void drawLine(Canvas canvas, Paint paint, boolean incoming, float left, float right, float top, float bottom, long max, long first, long last) {
        Path line = new Path();
        for (int i = 0; i < points.size(); i++) {
            UsagePoint point = points.get(i); float x = xFor(point.timestamp, first, last, left, right); float y = yFor(incoming ? point.inbound : point.outbound, max, top, bottom);
            if (i == 0) line.moveTo(x, y); else line.lineTo(x, y);
        }
        canvas.drawPath(line, paint);
    }

    private void drawLastMarkers(Canvas canvas, float left, float right, float top, float bottom, long max, long first, long last) {
        UsagePoint point = points.get(points.size() - 1); float x = xFor(point.timestamp, first, last, left, right);
        if (showInbound) { marker.setColor(0xff18a77a); canvas.drawCircle(x, yFor(point.inbound, max, top, bottom), dp(3.5f), marker); }
        if (showOutbound) { marker.setColor(0xff315efb); canvas.drawCircle(x, yFor(point.outbound, max, top, bottom), dp(3.5f), marker); }
    }

    private void drawSelection(Canvas canvas, float left, float right, float top, float bottom, long max, long first, long last) {
        UsagePoint point = points.get(Math.min(selectedIndex, points.size() - 1)); float x = xFor(point.timestamp, first, last, left, right);
        canvas.drawLine(x, top, x, bottom, selectionLine);
        if (showInbound) { marker.setColor(0xff18a77a); canvas.drawCircle(x, yFor(point.inbound, max, top, bottom), dp(4.5f), marker); }
        if (showOutbound) { marker.setColor(0xff315efb); canvas.drawCircle(x, yFor(point.outbound, max, top, bottom), dp(4.5f), marker); }
        float width = Math.min(dp(232), right - left), height = dp(49); float boxLeft = Math.max(left, Math.min(x - width / 2f, right - width)); float boxTop = dp(5);
        canvas.drawRoundRect(new RectF(boxLeft, boxTop, boxLeft + width, boxTop + height), dp(8), dp(8), tooltip);
        int oldColor = axisText.getColor(); float oldSize = axisText.getTextSize(); Paint.Align oldAlign = axisText.getTextAlign();
        axisText.setColor(0xffffffff); axisText.setTextAlign(Paint.Align.LEFT); axisText.setTextSize(dp(10));
        canvas.drawText(formatExactTime(point.timestamp), boxLeft + dp(10), boxTop + dp(17), axisText);
        String values = (showInbound ? "入站 " + formatBytes(point.inbound) : "") + (showInbound && showOutbound ? "    " : "") + (showOutbound ? "出站 " + formatBytes(point.outbound) : "");
        canvas.drawText(values, boxLeft + dp(10), boxTop + dp(36), axisText);
        axisText.setColor(oldColor); axisText.setTextSize(oldSize); axisText.setTextAlign(oldAlign);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (points.isEmpty()) return false;
        float left = dp(48), right = getWidth() - dp(12);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> { touchDownX = event.getX(); touchDownY = event.getY(); selectNearest(event.getX(), left, right); return true; }
            case MotionEvent.ACTION_MOVE -> {
                float dx = Math.abs(event.getX() - touchDownX), dy = Math.abs(event.getY() - touchDownY);
                getParent().requestDisallowInterceptTouchEvent(dx > dp(4) && dx >= dy);
                selectNearest(event.getX(), left, right); return true;
            }
            case MotionEvent.ACTION_UP -> { selectNearest(event.getX(), left, right); performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); getParent().requestDisallowInterceptTouchEvent(false); return true; }
            case MotionEvent.ACTION_CANCEL -> { getParent().requestDisallowInterceptTouchEvent(false); return true; }
            default -> { return super.onTouchEvent(event); }
        }
    }

    private void selectNearest(float x, float left, float right) {
        float clamped = Math.max(left, Math.min(right, x)); float ratio = right <= left ? 0 : (clamped - left) / (right - left);
        int index = Math.round(ratio * (points.size() - 1));
        if (index != selectedIndex) { selectedIndex = index; invalidate(); }
    }

    private static float xFor(long timestamp, long first, long last, float left, float right) { return last <= first ? left : left + (right - left) * (timestamp - first) / (float) (last - first); }
    private static float yFor(long value, long max, float top, float bottom) { return bottom - (bottom - top) * value / Math.max(1f, max); }
    private static String formatTime(long timestamp, long span) { String pattern = span <= 2 * 86400L ? "HH:mm" : span <= 370 * 86400L ? "MM-dd" : "yyyy-MM"; return new SimpleDateFormat(pattern, Locale.getDefault()).format(new Date(normalizeTimestamp(timestamp))); }
    private static String formatExactTime(long timestamp) { return new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(new Date(normalizeTimestamp(timestamp))); }
    private static long normalizeTimestamp(long timestamp) { return timestamp > 10_000_000_000L ? timestamp : timestamp * 1000L; }
    private static String formatBytes(long value) { if (value <= 0) return "0 B"; String[] units = {"B", "K", "M", "G", "T"}; double amount = value; int unit = 0; while (amount >= 1024 && unit < units.length - 1) { amount /= 1024; unit++; } return String.format(Locale.US, amount >= 10 ? "%.0f %s" : "%.1f %s", amount, units[unit]); }
    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
