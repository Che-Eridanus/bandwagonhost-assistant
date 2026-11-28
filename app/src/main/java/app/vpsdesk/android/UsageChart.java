package app.vpsdesk.android;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.*;
import android.view.View;

import java.util.List;

// Constructed programmatically with the actual data series.
@SuppressLint("ViewConstructor")
final class UsageChart extends View {
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<KiwiData.Sample> points;
    private final int firstSeries;
    private final boolean pair;
    private final double max;
    private final int accent;
    private final int secondary;
    private final int grid;
    private final boolean compact;

    UsageChart(Context context, List<KiwiData.Sample> points, int firstSeries, boolean pair,
               double max, int accent, int secondary, int grid, boolean compact) {
        super(context);
        this.points = points;
        this.firstSeries = firstSeries;
        this.pair = pair;
        this.max = max;
        this.accent = accent;
        this.secondary = secondary;
        this.grid = grid;
        this.compact = compact;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (points == null || points.isEmpty()) return;
        float d = getResources().getDisplayMetrics().density;
        float left = d * 2;
        float top = d * 4;
        float width = Math.max(1f, getWidth() - 2 * left);
        float height = Math.max(1f, getHeight() - 2 * top);

        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setColor(grid);
        strokePaint.setStrokeWidth(Math.max(1f, d));
        if (compact) {
            canvas.drawLine(left, top + height, left + width, top + height, strokePaint);
        } else {
            for (int i = 0; i < 3; i++) {
                float y = top + height * i / 2f;
                canvas.drawLine(left, y, left + width, y, strokePaint);
            }
        }
        if (pair) {
            drawSeries(canvas, firstSeries + 1, secondary, left, top, width, height, d, false);
        }
        drawSeries(canvas, firstSeries, accent, left, top, width, height, d, true);
    }

    private void drawSeries(Canvas canvas, int series, int color, float left, float top,
                            float width, float height, float d, boolean withArea) {
        long first = points.get(0).time();
        long span = points.get(points.size() - 1).time() - first;
        Path linePath = new Path();
        Path areaPath = new Path();
        boolean started = false;
        float prevX = 0f, prevY = 0f, segStartX = 0f;
        float bottomY = top + height;

        for (KiwiData.Sample point : points) {
            double value = point.values()[series];
            if (!Double.isFinite(value)) {
                if (started && withArea) {
                    areaPath.lineTo(prevX, bottomY);
                    areaPath.lineTo(segStartX, bottomY);
                    areaPath.close();
                }
                started = false;
                continue;
            }
            float x = left + width * (span == 0 ? 0.5f : (float) (point.time() - first) / span);
            float ratio = (float) Math.max(0.0, Math.min(1.0, value / max));
            float y = top + height * (1f - ratio);
            if (started) {
                float midX = (prevX + x) / 2f;
                linePath.cubicTo(midX, prevY, midX, y, x, y);
                if (withArea) areaPath.cubicTo(midX, prevY, midX, y, x, y);
            } else {
                linePath.moveTo(x, y);
                if (withArea) areaPath.moveTo(x, y);
                segStartX = x;
            }
            prevX = x;
            prevY = y;
            started = true;
        }
        if (started && withArea) {
            areaPath.lineTo(prevX, bottomY);
            areaPath.lineTo(segStartX, bottomY);
            areaPath.close();
            fillPaint.setStyle(Paint.Style.FILL);
            fillPaint.setShader(new LinearGradient(
                    0, top, 0, bottomY,
                    (0x42 << 24) | (color & 0xffffff),
                    (0x00 << 24) | (color & 0xffffff),
                    Shader.TileMode.CLAMP));
            canvas.drawPath(areaPath, fillPaint);
        }

        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setColor(color);
        strokePaint.setStrokeWidth((compact ? 1.8f : 2.2f) * d);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        canvas.drawPath(linePath, strokePaint);
    }
}
