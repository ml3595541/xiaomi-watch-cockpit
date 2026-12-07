package com.dsh.cockpit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** 卫星天空图：方位角/高度角，实心=参与定位，空心=未参与 */
public class SkyView extends View {
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint satPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private List<BridgeService.SatInfo> sats = new ArrayList<BridgeService.SatInfo>();

    public SkyView(Context context) {
        super(context);
        init();
    }

    public SkyView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(2f);
        ringPaint.setColor(0xFF2A2E34);

        textPaint.setColor(0xFF6B7078);
        textPaint.setTextSize(30f);
    }

    public void setSats(List<BridgeService.SatInfo> list) {
        sats = list == null ? new ArrayList<BridgeService.SatInfo>() : list;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        float cx = w / 2f;
        float cy = h / 2f;
        float r = Math.min(w, h) / 2f - 36f;

        canvas.drawCircle(cx, cy, r, ringPaint);
        canvas.drawCircle(cx, cy, r * 2f / 3f, ringPaint);
        canvas.drawCircle(cx, cy, r / 3f, ringPaint);
        canvas.drawLine(cx - r, cy, cx + r, cy, ringPaint);
        canvas.drawLine(cx, cy - r, cx, cy + r, ringPaint);
        canvas.drawText("N", cx - 9f, cy - r - 12f, textPaint);

        for (BridgeService.SatInfo s : sats) {
            double az = Math.toRadians(s.az > 0 ? s.az : 0);
            float el = Math.max(0f, Math.min(90f, s.el));
            float rr = r * (90f - el) / 90f;
            float x = (float) (cx + rr * Math.sin(az));
            float y = (float) (cy - rr * Math.cos(az));

            int color = colorFor(s.constellation);
            satPaint.setColor(s.used ? color : 0xFF5A6068);
            satPaint.setStyle(s.used ? Paint.Style.FILL : Paint.Style.STROKE);
            satPaint.setStrokeWidth(3f);
            canvas.drawCircle(x, y, s.used ? 10f : 7f, satPaint);

            if (s.used) {
                satPaint.setStyle(Paint.Style.STROKE);
                satPaint.setStrokeWidth(2f);
                satPaint.setColor(Color.WHITE);
                canvas.drawCircle(x, y, 14f, satPaint);
            }
        }
    }

    private int colorFor(int constellation) {
        switch (constellation) {
            case 1:
                return 0xFF00E676; // GPS
            case 3:
                return 0xFF4FA3FF; // GLONASS
            case 5:
                return 0xFFFFB300; // BeiDou
            case 6:
                return 0xFFB388FF; // Galileo
            case 4:
                return 0xFF26C6DA; // QZSS
            default:
                return 0xFF9AA0A8;
        }
    }
}
