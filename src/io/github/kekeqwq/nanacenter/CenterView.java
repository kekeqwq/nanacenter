// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kekeqwq.nanacenter;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/**
 * Full-screen overlay: top panel, blank dismiss.
 * Press invert is momentary: set on DOWN, cleared on UP / CANCEL / hide / show.
 * Never stored; reopen always draws paper.
 */
public final class CenterView extends View {
    static final int NONE = 0, WIFI = 1, SW = 2, BR = 3, TP = 4;
    static final int BACK = 5, HOME = 6, KILL = 7, LOCK = 8, EPD = 9;
    static final float STROKE_DP = 2.25f;

    interface Host {
        void onToggleWifi();
        void onLight(boolean on);
        void onBright(int v);
        void onTemp(int v);
        void onNav(int which);
        void onDismiss();
        int screenW();
        int screenH();
    }

    Host host;
    boolean open;
    boolean night, wifiOn, lightOn, rotLock;
    String ssid = "", time = "--:--", date = "";
    int battery, bright = 70, temp = 42;
    int scrW, scrH;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(0);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final RectF panel = new RectF();
    private final RectF wifiR = new RectF();
    private final RectF swR = new RectF();
    private final RectF brTrack = new RectF();
    private final RectF tpTrack = new RectF();
    private final RectF[] keys = { new RectF(), new RectF(), new RectF(), new RectF(), new RectF() };
    private final Path heart = new Path();
    private final Path heartSrc = new Path();
    private final Matrix heartM = new Matrix();
    private final float d;
    private final float sw;
    private int press = NONE;
    private float downX, downY;
    private boolean moved;

    CenterView(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        sw = STROKE_DP * d;
        fill.setStyle(Paint.Style.FILL);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(sw);
        line.setStrokeCap(Paint.Cap.SQUARE);
        line.setStrokeJoin(Paint.Join.MITER);
        line.setAntiAlias(false);
        text.setStyle(Paint.Style.FILL);
        text.setTextAlign(Paint.Align.LEFT);
        Typeface face = pickFont();
        if (face != null) text.setTypeface(face);
        buildHeart();
        setNight(false);
        setWillNotDraw(false);
        setBackgroundColor(Color.TRANSPARENT);
    }

    private void buildHeart() {
        heartSrc.reset();
        heartSrc.moveTo(12f, 21.35f);
        heartSrc.lineTo(10.55f, 20.03f);
        heartSrc.cubicTo(5.4f, 15.36f, 2f, 12.28f, 2f, 8.5f);
        heartSrc.cubicTo(2f, 5.42f, 4.42f, 3f, 7.5f, 3f);
        heartSrc.cubicTo(9.24f, 3f, 10.91f, 3.81f, 12f, 5.09f);
        heartSrc.cubicTo(13.09f, 3.81f, 14.76f, 3f, 16.5f, 3f);
        heartSrc.cubicTo(19.58f, 3f, 22f, 5.42f, 22f, 8.5f);
        heartSrc.cubicTo(22f, 12.28f, 18.6f, 15.36f, 13.45f, 20.03f);
        heartSrc.close();
    }

    int panelHeight() {
        int min = Math.round(380 * d);
        int frac = Math.round(sh() * 0.40f);
        return Math.max(min, frac);
    }

    private static Typeface pickFont() {
        String cjk = "/system/fonts/NotoSansCJK-Regular.ttc";
        java.io.File f = new java.io.File(cjk);
        if (f.exists()) {
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                try {
                    Typeface.Builder b = new Typeface.Builder(cjk);
                    b.setTtcIndex(2);
                    Typeface t = b.build();
                    if (t != null) return t;
                } catch (Exception ignored) { }
            }
            try {
                return Typeface.createFromFile(f);
            } catch (Exception ignored) { }
        }
        return Typeface.SANS_SERIF;
    }

    private int sw() {
        if (host != null) {
            int v = host.screenW();
            if (v > 0) return v;
        }
        return scrW > 0 ? scrW : 600;
    }

    private int sh() {
        if (host != null) {
            int v = host.screenH();
            if (v > 0) return v;
        }
        return scrH > 0 ? scrH : 800;
    }

    void setNight(boolean n) {
        night = n;
        int ink = n ? Color.WHITE : Color.BLACK;
        line.setColor(ink);
        text.setColor(ink);
        invalidate();
    }

    static String clipSsid(String s) {
        if (s == null || s.length() == 0) return "";
        if (s.length() <= 8) return s;
        return s.substring(0, 8) + "..";
    }

    private int ink() { return night ? Color.WHITE : Color.BLACK; }
    private int paper() { return night ? Color.BLACK : Color.WHITE; }

    @Override
    protected void onDraw(Canvas c) {
        float W = getWidth();
        float H = getHeight();
        if (W < 32 && scrW > 0) W = scrW;
        if (H < 32 && scrH > 0) H = scrH;
        if (W <= 0 || H <= 0) return;
        if (!open) return;
        int ink = ink();
        int paper = paper();
        float pad = 16 * d;
        float inner = H - 2 * pad;
        float z1 = inner * 0.24f;
        float z2 = inner * 0.30f;
        float z3 = inner * 0.34f;
        float z4 = inner - z1 - z2 - z3;
        panel.set(pad, pad, W - pad, H - pad);
        fill.setColor(paper);
        c.drawRect(panel, fill);
        line.setColor(ink);
        c.drawRect(panel, line);

        float y = panel.top;
        float x0 = panel.left;
        float x1 = panel.right;
        drawZone1(c, x0, y, x1, y + z1, ink, paper);
        y += z1;
        c.drawLine(x0, y, x1, y, line);
        drawZone2(c, x0, y, x1, y + z2, ink, paper);
        y += z2;
        c.drawLine(x0, y, x1, y, line);
        drawZone3(c, x0, y, x1, y + z3, ink, paper);
        y += z3;
        c.drawLine(x0, y, x1, y, line);
        text.setColor(ink);
        text.setTextSize(12 * d);
        text.setTextAlign(Paint.Align.CENTER);
        String foot = "NanaCenter 3.12 · GPL-3.0-or-later · © 2026 kekeqwq";
        c.drawText(foot, (x0 + x1) / 2f, y + z4 * 0.68f, text);
        text.setTextAlign(Paint.Align.LEFT);
    }

    private void drawZone1(Canvas c, float l, float t, float r, float b, int ink, int paper) {
        float leftW = 150 * d;
        float rightW = 130 * d;
        wifiR.set(l + 8 * d, t + 8 * d, l + leftW, b - 8 * d);
        boolean inv = press == WIFI;
        if (inv) {
            fill.setColor(ink);
            c.drawRect(wifiR, fill);
        }
        int fg = inv ? paper : ink;
        line.setColor(fg);
        text.setColor(fg);
        text.setTextSize(16 * d);
        float y1 = t + (b - t) * 0.38f;
        float y2 = t + (b - t) * 0.72f;
        float ix = l + 28 * d;
        wifiIcon(c, ix, y1 - 2 * d, 14 * d, wifiOn);
        String ss;
        if (!wifiOn) ss = "已关闭";
        else if (ssid == null || ssid.length() == 0) ss = "已开启";
        else ss = clipSsid(ssid);
        c.drawText(ss, ix + 22 * d, y1 + 6 * d, text);
        batteryIcon(c, ix, y2 - 2 * d, 14 * d, battery, fg);
        c.drawText(battery + "%", ix + 22 * d, y2 + 6 * d, text);

        line.setColor(ink);
        text.setColor(ink);
        float mid = (l + leftW + r - rightW) / 2f;
        float hs = 22 * d;
        text.setTextSize(24 * d);
        text.setFakeBoldText(true);
        text.setTextAlign(Paint.Align.CENTER);
        float tw = text.measureText("Nana控制中心");
        heartAt(c, mid - tw / 2f - 18 * d, (t + b) / 2f, hs, ink);
        c.drawText("Nana控制中心", mid, (t + b) / 2f + 9 * d, text);
        heartAt(c, mid + tw / 2f + 18 * d, (t + b) / 2f, hs, ink);
        text.setFakeBoldText(false);

        text.setTextAlign(Paint.Align.RIGHT);
        text.setFakeBoldText(true);
        text.setTextSize(24 * d);
        c.drawText(time, r - 20 * d, t + (b - t) * 0.40f, text);
        text.setFakeBoldText(false);
        text.setTextSize(16 * d);
        c.drawText(date, r - 20 * d, t + (b - t) * 0.74f, text);
        text.setTextAlign(Paint.Align.LEFT);
        line.setColor(ink);
    }

    private void drawZone2(Canvas c, float l, float t, float r, float b, int ink, int paper) {
        float y1 = t + (b - t) * 0.34f;
        float y2 = t + (b - t) * 0.72f;
        float swsz = 32 * d;
        swR.set(l + 20 * d, y1 - swsz / 2f, l + 20 * d + swsz, y1 + swsz / 2f);
        boolean invS = press == SW;
        fill.setColor(invS ? ink : paper);
        c.drawRect(swR, fill);
        line.setColor(invS ? paper : ink);
        c.drawRect(swR, line);
        if (lightOn) {
            fill.setColor(invS ? paper : ink);
            box.set(swR.left + 6 * d, swR.top + 6 * d, swR.right - 6 * d, swR.bottom - 6 * d);
            c.drawRect(box, fill);
        }
        line.setColor(ink);
        text.setColor(ink);
        text.setTextSize(16 * d);
        float labelX = swR.right + 16 * d;
        c.drawText("背光", labelX, y1 + 6 * d, text);
        float labelW = text.measureText("背光");
        float numW = 44 * d;
        float trackL = labelX + labelW + 16 * d;
        float trackR = r - 20 * d - numW - 12 * d;
        if (trackR < trackL + 80 * d) trackR = trackL + 80 * d;
        brTrack.set(trackL, y1 - 12 * d, trackR, y1 + 12 * d);
        drawSlider(c, brTrack, bright, press == BR, ink, paper);
        text.setTextAlign(Paint.Align.RIGHT);
        c.drawText(String.valueOf(bright), r - 20 * d, y1 + 6 * d, text);

        text.setTextAlign(Paint.Align.LEFT);
        c.drawText("色温", labelX, y2 + 6 * d, text);
        tpTrack.set(trackL, y2 - 12 * d, trackR, y2 + 12 * d);
        drawSlider(c, tpTrack, temp, press == TP, ink, paper);
        text.setTextAlign(Paint.Align.RIGHT);
        c.drawText(String.valueOf(temp), r - 20 * d, y2 + 6 * d, text);
        text.setTextAlign(Paint.Align.LEFT);
    }

    private void drawSlider(Canvas c, RectF track, int v, boolean inv, int ink, int paper) {
        float cy = track.centerY();
        line.setColor(ink);
        c.drawLine(track.left, cy, track.right, cy, line);
        float x = track.left + (track.right - track.left) * (v / 100f);
        float th = 7 * d;
        box.set(x - th, cy - th, x + th, cy + th);
        fill.setColor(inv ? ink : paper);
        c.drawRect(box, fill);
        line.setColor(inv ? paper : ink);
        c.drawRect(box, line);
        line.setColor(ink);
    }

    private void drawZone3(Canvas c, float l, float t, float r, float b, int ink, int paper) {
        float cw = (r - l) / 5f;
        String[] labels = {
                "返回", "主页", "清进程", rotLock ? "锁定" : "旋转", "刷新"
        };
        for (int i = 0; i < 5; i++) {
            keys[i].set(l + i * cw, t, l + (i + 1) * cw, b);
            boolean inv = press == BACK + i;
            if (inv) {
                fill.setColor(ink);
                c.drawRect(keys[i], fill);
            }
            int fg = inv ? paper : ink;
            line.setColor(fg);
            glyph(c, i, keys[i], fg);
            text.setColor(fg);
            text.setTextSize(16 * d);
            text.setTextAlign(Paint.Align.CENTER);
            c.drawText(labels[i], keys[i].centerX(), b - 14 * d, text);
            if (i > 0) {
                line.setColor(ink);
                c.drawLine(l + i * cw, t + sw, l + i * cw, b - sw, line);
            }
        }
        text.setTextAlign(Paint.Align.LEFT);
        line.setColor(ink);
        text.setColor(ink);
    }

    private void glyph(Canvas c, int which, RectF cell, int fg) {
        float mx = cell.centerX();
        float my = cell.top + cell.height() * 0.34f;
        float s = Math.min(cell.width(), cell.height()) * 0.15f;
        line.setColor(fg);
        if (which == 0) {
            c.drawLine(mx + s * 0.45f, my - s, mx - s * 0.55f, my, line);
            c.drawLine(mx - s * 0.55f, my, mx + s * 0.45f, my + s, line);
        } else if (which == 1) {
            box.set(mx - s, my - s, mx + s, my + s);
            c.drawRect(box, line);
        } else if (which == 2) {
            c.drawLine(mx - s, my - s, mx + s, my + s, line);
            c.drawLine(mx + s, my - s, mx - s, my + s, line);
        } else if (which == 3) {
            box.set(mx - s * 1.1f, my - s * 0.2f, mx + s * 1.1f, my + s * 1.3f);
            c.drawRect(box, line);
            if (rotLock) {
                c.drawLine(mx - s * 0.7f, my - s * 0.2f, mx - s * 0.7f, my - s, line);
                c.drawLine(mx - s * 0.7f, my - s, mx + s * 0.7f, my - s, line);
                c.drawLine(mx + s * 0.7f, my - s, mx + s * 0.7f, my - s * 0.2f, line);
            } else {
                c.drawLine(mx - s * 0.7f, my - s * 0.2f, mx - s * 0.7f, my - s, line);
                c.drawLine(mx - s * 0.7f, my - s, mx + s * 0.7f, my - s, line);
            }
        } else {
            c.drawLine(mx - s, my + s * 0.25f, mx - s, my - s, line);
            c.drawLine(mx - s, my - s, mx + s, my - s, line);
            c.drawLine(mx + s, my - s, mx + s, my + s * 0.25f, line);
            c.drawLine(mx - s, my + s * 0.25f, mx - s * 0.4f, my - s * 0.15f, line);
            c.drawLine(mx - s, my + s * 0.25f, mx - s * 1.6f, my - s * 0.15f, line);
        }
    }

    private void heartAt(Canvas c, float cx, float cy, float size, int color) {
        heart.set(heartSrc);
        float sc = size / 24f;
        heartM.reset();
        heartM.setScale(sc, sc);
        heartM.postTranslate(cx - 12f * sc, cy - 12f * sc);
        heart.transform(heartM);
        fill.setColor(color);
        fill.setAntiAlias(false);
        c.drawPath(heart, fill);
        fill.setAntiAlias(true);
    }

    private void wifiIcon(Canvas c, float cx, float cy, float s, boolean on) {
        line.setStrokeWidth(sw);
        c.drawLine(cx - s, cy, cx + s, cy - s * 0.15f, line);
        c.drawLine(cx - s * 0.65f, cy + s * 0.35f, cx + s * 0.65f, cy + s * 0.2f, line);
        fill.setColor(line.getColor());
        c.drawRect(cx - 1.5f * d, cy + s * 0.55f, cx + 1.5f * d, cy + s * 0.8f, fill);
        if (!on) {
            c.drawLine(cx - s, cy + s * 0.8f, cx + s, cy - s * 0.5f, line);
        }
    }

    private void batteryIcon(Canvas c, float cx, float cy, float s, int pct, int fg) {
        line.setColor(fg);
        box.set(cx - s, cy - s * 0.45f, cx + s * 0.7f, cy + s * 0.45f);
        c.drawRect(box, line);
        fill.setColor(fg);
        c.drawRect(cx + s * 0.7f, cy - s * 0.2f, cx + s, cy + s * 0.2f, fill);
        float inner = Math.max(0, Math.min(100, pct)) / 100f * (s * 1.5f);
        if (inner > 0) {
            c.drawRect(cx - s + 2, cy - s * 0.28f, cx - s + 2 + inner, cy + s * 0.28f, fill);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_OUTSIDE) {
            if (open && host != null) host.onDismiss();
            return true;
        }
        if (!open) return false;
        float x = e.getX();
        float y = e.getY();
        switch (a) {
            case MotionEvent.ACTION_DOWN:
                downX = x;
                downY = y;
                moved = false;
                press = hit(x, y);
                if (press == BR) slideBright(x);
                else if (press == TP) slideTemp(x);
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (Math.abs(x - downX) > 6 * d || Math.abs(y - downY) > 6 * d) moved = true;
                if (press == BR) {
                    slideBright(x);
                    invalidate();
                } else if (press == TP) {
                    slideTemp(x);
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                int p = press;
                press = NONE;
                invalidate();
                if (a == MotionEvent.ACTION_CANCEL) return true;
                if (p == BR) { slideBright(x); return true; }
                if (p == TP) { slideTemp(x); return true; }
                if (p == NONE) {
                    return true;
                }
                if (p < 0) return true; // inside panel, not a control
                if (!moved) fire(p);
                return true;
            }
        }
        return super.onTouchEvent(e);
    }

    private void slideBright(float x) {
        bright = along(brTrack, x);
        if (host != null) {
            if (!lightOn) {
                lightOn = true;
                host.onLight(true);
            }
            host.onBright(bright);
        }
    }

    private void slideTemp(float x) {
        temp = along(tpTrack, x);
        if (host != null) host.onTemp(temp);
    }

    private void fire(int p) {
        if (host == null) return;
        if (p == WIFI) { host.onToggleWifi(); return; }
        if (p == SW) {
            lightOn = !lightOn;
            host.onLight(lightOn);
            return;
        }
        if (p >= BACK && p <= EPD) {
            host.onNav(p - BACK);
        }
    }

    private int hit(float x, float y) {
        if (!panel.contains(x, y)) return NONE;
        if (wifiR.contains(x, y)) return WIFI;
        if (swR.contains(x, y)) return SW;
        if (brTrack.contains(x, y) || (x >= brTrack.left && x <= brTrack.right
                && Math.abs(y - brTrack.centerY()) < 22 * d)) return BR;
        if (tpTrack.contains(x, y) || (x >= tpTrack.left && x <= tpTrack.right
                && Math.abs(y - tpTrack.centerY()) < 22 * d)) return TP;
        for (int i = 0; i < 5; i++) if (keys[i].contains(x, y)) return BACK + i;
        return -1; // inside panel but not a control: swallow, no dismiss
    }

    private int along(RectF track, float x) {
        float t = (x - track.left) / (track.right - track.left);
        if (t < 0) t = 0;
        if (t > 1) t = 1;
        return Math.round(t * 100);
    }
}
