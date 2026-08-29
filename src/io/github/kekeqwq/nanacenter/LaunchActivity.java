// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kekeqwq.nanacenter;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Small dialog manual. Center key summons the panel. */
public class LaunchActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        Root.bind(this);
        try {
            Intent svc = new Intent(this, OverlayService.class);
            if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
            else startService(svc);
        } catch (Exception ignored) { }

        final String apk = getPackageCodePath();
        boolean nativeLeft = new java.io.File("/data/local/tmp/nana-keyd").exists()
                || new java.io.File("/data/local/tmp/nana-keyd.pid").exists();
        boolean jd = new java.io.File("/data/local/tmp/nana.jd.pid").exists();
        boolean need = nativeLeft || !jd;
        try {
            java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.FileReader("/data/local/tmp/nana.ver"));
            String v = r.readLine();
            r.close();
            if (v == null || !v.trim().equals("3.12")) need = true;
        } catch (Exception e) {
            need = true;
        }
        if (need) {
            new Thread(new Runnable() {
                public void run() { Root.inject(apk); }
            }, "nana-root").start();
        }

        String ver = "3.12";
        try {
            ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) { }

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(Color.WHITE);
        col.setPadding(28, 24, 28, 16);

        TextView t = new TextView(this);
        t.setTextColor(Color.BLACK);
        t.setTextSize(16f);
        t.setText("NanaCenter " + ver);
        col.addView(t);

        TextView body = new TextView(this);
        body.setTextColor(Color.BLACK);
        body.setTextSize(14f);
        body.setPadding(0, 10, 0, 14);
        body.setText("阅读时按中心键，顶部弹出控制中心。\n"
                + "再按中心键，或点面板下方空白，关闭。\n\n"
                + "中心键  " + (Root.daemonAlive() ? "uid0 Java 占用" : "首次将注入开机脚本") + "\n"
                + "GPL-3.0-or-later · kekeqwq\n"
                + "本弹窗必须写着版本 3.12。");
        col.addView(body);

        Button ok = new Button(this);
        ok.setText("确定");
        ok.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { finish(); }
        });
        col.addView(ok);

        setContentView(col);

        Window w = getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.WHITE));
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.width = WindowManager.LayoutParams.WRAP_CONTENT;
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            lp.gravity = Gravity.CENTER;
            lp.dimAmount = 0f;
            w.setAttributes(lp);
            w.setLayout(WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }
}
