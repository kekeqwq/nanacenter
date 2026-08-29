// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kekeqwq.nanacenter;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;

import java.io.File;
import java.io.FileWriter;

/**
 * Top strip only. Floating dialog-themed Activity so the reader stays visible
 * below; no status bar. Center key again (close extra) finishes.
 */
public class PanelActivity extends Activity implements CenterView.Host {
    static final String SHOWING = "/data/local/tmp/nana.showing";
    static volatile PanelActivity live;

    private final Handler h = new Handler();
    private CenterView panel;
    private final Backlight light = new Backlight();
    private final java.text.SimpleDateFormat hhmm =
            new java.text.SimpleDateFormat("HH:mm", java.util.Locale.US);
    private int sw, sh;
    private boolean front;

    private final Runnable tick = new Runnable() {
        public void run() {
            if (isFinishing() || panel == null || !front) return;
            pull();
            panel.invalidate();
            h.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        Root.bind(this);
        if (closeRequested(getIntent())) {
            finish();
            return;
        }
        live = this;
        try {
            Intent svc = new Intent(this, OverlayService.class);
            if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
            else startService(svc);
        } catch (Exception ignored) { }
        floatWindow();

        DisplayMetrics m = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(m);
        sw = m.widthPixels;
        sh = m.heightPixels;

        panel = new CenterView(this);
        panel.host = this;
        panel.scrW = sw;
        panel.scrH = sh;
        panel.open = true;
        pull();

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.TRANSPARENT);
        root.addView(panel, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, panel.panelHeight(),
                Gravity.TOP));
        setContentView(root);
        setFinishOnTouchOutside(true);
        floatWindow();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_OUTSIDE) {
            finish();
            return true;
        }
        return super.dispatchTouchEvent(e);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getAction();
        if (a == MotionEvent.ACTION_OUTSIDE) {
            finish();
            return true;
        }
        if (a == MotionEvent.ACTION_DOWN && panel != null && e.getY() > panel.getHeight()) {
            finish();
            return true;
        }
        return super.onTouchEvent(e);
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        finish();
    }

    @Override
    protected void onResume() {
        super.onResume();
        front = true;
        markShowing(true);
        floatWindow();
        pull();
        if (panel != null) panel.invalidate();
        h.removeCallbacks(tick);
        h.postDelayed(tick, 500);
    }

    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has) floatWindow();
    }

    @Override
    protected void onPause() {
        front = false;
        markShowing(false);
        h.removeCallbacks(tick);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        markShowing(false);
        super.onDestroy();
        if (live == this) live = null;
    }

    @Override
    public void finish() {
        markShowing(false);
        super.finish();
        overridePendingTransition(0, 0);
    }

    private boolean closeRequested(Intent i) {
        return i != null && i.getBooleanExtra("close", false);
    }

    private void floatWindow() {
        Window w = getWindow();
        if (w == null) return;
        try { w.setWindowAnimations(0); } catch (Exception ignored) { }
        try { w.setDimAmount(0f); } catch (Exception ignored) { }
        try { w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT)); } catch (Exception ignored) { }
        w.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH);
        w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_FORCE_NOT_FULLSCREEN);
        int ui = View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
        try { w.getDecorView().setSystemUiVisibility(ui); } catch (Exception ignored) { }
        WindowManager.LayoutParams lp = w.getAttributes();
        lp.gravity = Gravity.TOP | Gravity.FILL_HORIZONTAL;
        lp.width = WindowManager.LayoutParams.MATCH_PARENT;
        lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
        lp.x = 0;
        lp.y = 0;
        lp.dimAmount = 0f;
        lp.flags |= WindowManager.LayoutParams.FLAG_FULLSCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        lp.flags &= ~WindowManager.LayoutParams.FLAG_DIM_BEHIND;
        w.setAttributes(lp);
        int ph = panel != null ? panel.panelHeight() : WindowManager.LayoutParams.WRAP_CONTENT;
        try { w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, ph); } catch (Exception ignored) { }
        try { w.setGravity(Gravity.TOP | Gravity.FILL_HORIZONTAL); } catch (Exception ignored) { }
    }

    private static void markShowing(boolean on) {
        File f = new File(SHOWING);
        if (!on) {
            try { f.delete(); } catch (Exception ignored) { }
            return;
        }
        try {
            FileWriter w = new FileWriter(f);
            w.write("1");
            w.close();
            f.setReadable(true, false);
            f.setWritable(true, false);
        } catch (Exception ignored) { }
    }

    private void pull() {
        if (panel == null) return;
        panel.setNight(Dark.night(this));
        panel.wifiOn = Root.wifiOn();
        panel.ssid = Root.ssid();
        panel.battery = Root.batteryPct();
        panel.rotLock = Root.rotationLocked();
        light.read();
        panel.lightOn = light.on;
        panel.bright = light.bright;
        panel.temp = light.temp;
        java.util.Date now = new java.util.Date();
        panel.time = hhmm.format(now);
        java.util.Calendar cal = java.util.Calendar.getInstance();
        String wk = "日一二三四五六".substring(cal.get(java.util.Calendar.DAY_OF_WEEK) - 1,
                cal.get(java.util.Calendar.DAY_OF_WEEK) - 1 + 1);
        panel.date = (cal.get(java.util.Calendar.MONTH) + 1) + "月"
                + cal.get(java.util.Calendar.DAY_OF_MONTH) + "日 " + wk;
    }

    public int screenW() { return sw; }
    public int screenH() { return sh; }

    public void onToggleWifi() {
        final boolean next = !panel.wifiOn;
        new Thread(new Runnable() {
            public void run() {
                Root.wifiSet(next);
                h.post(new Runnable() {
                    public void run() { pull(); panel.invalidate(); }
                });
            }
        }).start();
    }

    public void onLight(boolean on) {
        light.on = on;
        light.bright = panel.bright;
        light.temp = panel.temp;
        light.apply();
        panel.lightOn = on;
        panel.invalidate();
    }

    public void onBright(int v) {
        light.on = true;
        light.bright = v;
        light.temp = panel.temp;
        panel.lightOn = true;
        panel.bright = v;
        light.apply();
    }

    public void onTemp(int v) {
        light.temp = v;
        light.bright = panel.bright;
        panel.temp = v;
        if (panel.lightOn) light.apply();
    }

    public void onNav(int which) {
        if (which == 0) { Root.key(Root.BACK); finish(); return; }
        if (which == 1) {
            try {
                Intent home = new Intent(Intent.ACTION_MAIN);
                home.addCategory(Intent.CATEGORY_HOME);
                home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(home);
            } catch (Exception ignored) { }
            finish();
            return;
        }
        if (which == 2) {
            new Thread(new Runnable() {
                public void run() {
                    final int n = Root.killBg();
                    Root.hint("已关闭后台应用 " + n + " 个");
                }
            }).start();
            try {
                Intent home = new Intent(Intent.ACTION_MAIN);
                home.addCategory(Intent.CATEGORY_HOME);
                home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(home);
            } catch (Exception ignored) { }
            finish();
            return;
        }
        if (which == 4) {
            Cmd.send("epd");
            finish();
            return;
        }
        final boolean next = !panel.rotLock;
        new Thread(new Runnable() {
            public void run() { Root.rotationSet(next); }
        }).start();
    }

    public void onDismiss() { finish(); }
}
