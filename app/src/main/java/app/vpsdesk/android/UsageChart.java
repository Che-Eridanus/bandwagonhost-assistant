package app.vpsdesk.android;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

import java.util.List;

// Constructed programmatically with the actual data series.
@SuppressLint("ViewConstructor")
final class UsageChart extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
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
        float stroke = getResources().getDisplayMetrics().density;
        float left = stroke * 3;
        float top = stroke * 4;
        float width = getWidth() - 2 * left;
        float height = getHeight() - 2 * top;
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(grid);
        paint.setStrokeWidth(stroke);
        if (compact) {
            canvas.drawLine(left, top + height, left + width, top + height, paint);
        } else {
            for (int i = 0; i < 3; i++) {
                float y = top + height * i / 2;
                canvas.drawLine(left, y, left + width, y, paint);
            }
        }
        if (pair) {
            drawSeries(canvas, firstSeries + 1, secondary, left, top, width, height, stroke);
        }
        drawSeries(canvas, firstSeries, accent, left, top, width, height, stroke);
    }

    private void drawSeries(Canvas canvas, int series, int color, float left, float top,
                            float width, float height, float stroke) {
        long first = points.get(0).time();
        long span = points.get(points.size() - 1).time() - first;
        Path path = new Path();
        boolean previous = false;
        paint.setColor(color);
        paint.setStrokeWidth(2 * stroke);
        paint.setStrokeCap(Paint.Cap.ROUND);
        for (KiwiData.Sample point : points) {
            double value = point.values()[series];
            if (!Double.isFinite(value)) {
                previous = false;
                continue;
            }
            float x = left + width * (span == 0 ? 0.5f : (float) (point.time() - first) / span);
            float y = top + height * (1 - (float) (value / max));
            if (previous) {
                path.lineTo(x, y);
            } else {
                path.moveTo(x, y);
                canvas.drawPoint(x, y, paint);
            }
            previous = true;
        }
        canvas.drawPath(path, paint);
    }
}
