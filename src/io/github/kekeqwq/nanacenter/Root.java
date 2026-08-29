// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kekeqwq.nanacenter;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.provider.Settings;

import java.io.InputStream;
import java.io.OutputStream;

/** Magisk/su is first-install + boot only. Runtime never calls su. No native keyd. */
final class Root {
    static final String PKG = "io.github.kekeqwq.nanacenter";
    static final String SVC = "io.github.kekeqwq.nanacenter/.OverlayService";
    static final int BACK = 4;
    static final int HOME = 3;

    static volatile String lastNote = "";
    private static Context app;
    private static final String[] SU = {
            "su", "/sbin/su", "/system/bin/su", "/system/xbin/su",
            "/debug_ramdisk/su", "/system/xbin/ksu",
    };
    private static Process proc;
    private static OutputStream in;

    private Root() {}

    static void bind(Context c) {
        if (c != null) app = c.getApplicationContext();
    }

    static String injectSh() {
        return "#!/system/bin/sh\n"
                + "exec >>/data/local/tmp/nana.log 2>&1\n"
                + "echo === NANA_INJECT $(date) uid=$(id -u) ===\n"
                + "setenforce 0 2>/dev/null\n"
                + "appops set " + PKG + " RUN_IN_BACKGROUND allow\n"
                + "appops set " + PKG + " RUN_ANY_IN_BACKGROUND allow\n"
                + "appops set " + PKG + " WRITE_SETTINGS allow\n"
                + "dumpsys deviceidle whitelist +" + PKG + "\n"
                + "chmod 660 /dev/input/event* 2>/dev/null\n"
                + "chown root:input /dev/input/event* 2>/dev/null\n"
                + "modprobe uinput 2>/dev/null\n"
                + "for k in /vendor/lib/modules/uinput.ko /system/lib/modules/uinput.ko /system/lib64/modules/uinput.ko; do [ -f \"$k\" ] && insmod \"$k\" 2>/dev/null; done\n"
                + "if [ ! -e /dev/uinput ]; then minor=$(awk '/uinput/{print $1}' /proc/misc); [ -n \"$minor\" ] && mknod /dev/uinput c 10 $minor; fi\n"
                + "chmod 666 /dev/uinput /dev/input/uinput 2>/dev/null\n"
                + "chmod 666 /sys/devices/platform/pwm-leds/leds/*/brightness 2>/dev/null\n"
                + "chmod 777 /data/local/tmp 2>/dev/null\n"
                + "if [ -f /data/local/tmp/nana-keyd.pid ]; then kill -9 $(cat /data/local/tmp/nana-keyd.pid) 2>/dev/null; fi\n"
                + "if [ -f /data/local/tmp/nana.jd.pid ]; then kill -9 $(cat /data/local/tmp/nana.jd.pid) 2>/dev/null; fi\n"
                + "for p in /proc/[0-9]*; do\n"
                + "  c=$(tr '\\0' ' ' <\"$p/cmdline\" 2>/dev/null)\n"
                + "  case \"$c\" in *nana-keyd*|*libnana-keyd*|*nanacenter.KeyDaemon*) kill -9 ${p#/proc/} 2>/dev/null;; esac\n"
                + "done\n"
                + "rm -f /data/local/tmp/nana-keyd /data/local/tmp/nana-keyd.pid\n"
                + "echo 3.12 >/data/local/tmp/nana.ver\n"
                + "chmod 666 /data/local/tmp/nana.ver\n"
                + "APK=\"$1\"\n"
                + "if [ -z \"$APK\" ] || [ ! -f \"$APK\" ]; then APK=$(pm path " + PKG + " 2>/dev/null | head -1 | cut -d: -f2); fi\n"
                + "echo APK=$APK\n"
                + "export CLASSPATH=\"$APK\"\n"
                + "PROC=/system/bin/app_process64\n"
                + "[ -x \"$PROC\" ] || PROC=/system/bin/app_process32\n"
                + "[ -x \"$PROC\" ] || PROC=/system/bin/app_process\n"
                + "$PROC /system/bin io.github.kekeqwq.nanacenter.KeyDaemon >>/data/local/tmp/nana.log 2>&1 &\n"
                + "echo $! >/data/local/tmp/nana.jd.pid\n"
                + "chmod 666 /data/local/tmp/nana.jd.pid\n"
                + "am start-foreground-service --user 0 -n " + SVC + " 2>/dev/null\n"
                + "am startservice --user 0 -n " + SVC + " 2>/dev/null\n"
                + "sleep 0.3\n"
                + "pid=$(cat /data/local/tmp/nana.jd.pid 2>/dev/null)\n"
                + "if [ -n \"$pid\" ] && [ -d /proc/$pid ]; then echo JD_OK pid=$pid >/data/local/tmp/nana.ready; echo JD_OK pid=$pid; else echo JD_FAIL >/data/local/tmp/nana.ready; echo JD_FAIL; fi\n"
                + "chmod 666 /data/local/tmp/nana.ready 2>/dev/null\n";
    }

    static String bootSh() {
        return "#!/system/bin/sh\n"
                + "exec >>/data/local/tmp/nana.log 2>&1\n"
                + "echo === NANA_BOOT $(date) ===\n"
                + "until [ \"$(getprop sys.boot_completed)\" = 1 ]; do sleep 2; done\n"
                + "sleep 8\n"
                + "setenforce 0 2>/dev/null\n"
                + "chmod 660 /dev/input/event* 2>/dev/null\n"
                + "chown root:input /dev/input/event* 2>/dev/null\n"
                + "modprobe uinput 2>/dev/null\n"
                + "for k in /vendor/lib/modules/uinput.ko /system/lib/modules/uinput.ko /system/lib64/modules/uinput.ko; do [ -f \"$k\" ] && insmod \"$k\" 2>/dev/null; done\n"
                + "if [ ! -e /dev/uinput ]; then minor=$(awk '/uinput/{print $1}' /proc/misc); [ -n \"$minor\" ] && mknod /dev/uinput c 10 $minor; fi\n"
                + "chmod 666 /dev/uinput /dev/input/uinput 2>/dev/null\n"
                + "if [ -f /data/local/tmp/nana-keyd.pid ]; then kill -9 $(cat /data/local/tmp/nana-keyd.pid) 2>/dev/null; fi\n"
                + "killall nana-keyd 2>/dev/null\n"
                + "n=0\n"
                + "until pm path " + PKG + " >/dev/null 2>&1; do n=$((n+1)); [ $n -gt 20 ] && break; sleep 2; done\n"
                + "APK=$(pm path " + PKG + " 2>/dev/null | head -1 | cut -d: -f2)\n"
                + "pid=$(cat /data/local/tmp/nana.jd.pid 2>/dev/null)\n"
                + "if [ -z \"$pid\" ] || [ ! -d /proc/$pid ]; then\n"
                + "  export CLASSPATH=\"$APK\"\n"
                + "  PROC=/system/bin/app_process64\n"
                + "  [ -x \"$PROC\" ] || PROC=/system/bin/app_process32\n"
                + "  [ -x \"$PROC\" ] || PROC=/system/bin/app_process\n"
                + "  $PROC /system/bin io.github.kekeqwq.nanacenter.KeyDaemon >>/data/local/tmp/nana.log 2>&1 &\n"
                + "  echo $! >/data/local/tmp/nana.jd.pid\n"
                + "fi\n"
                + "am start-foreground-service --user 0 -n " + SVC + " 2>/dev/null\n"
                + "am startservice --user 0 -n " + SVC + " 2>/dev/null\n"
                + "echo BOOT_JD pid=$(cat /data/local/tmp/nana.jd.pid 2>/dev/null)\n";
    }

    static String postFsSh() {
        return "#!/system/bin/sh\nexit 0\n";
    }

    static synchronized boolean inject(String apk) {
        if (!open()) {
            lastNote = "su 打不开";
            return false;
        }
        exec("mkdir -p /data/local/tmp /data/adb/service.d /data/adb/ksu/service.d /data/adb/modules/nanacenter");
        put("/data/local/tmp/nana-inject.sh", injectSh());
        put("/data/adb/service.d/99nanacenter.sh", bootSh());
        put("/data/adb/ksu/service.d/99nanacenter.sh", bootSh());
        put("/data/adb/modules/nanacenter/module.prop",
                "id=nanacenter\nname=NanaCenter\nversion=3.12\nversionCode=42\n"
                        + "author=kekeqwq\ndescription=pure Java KEY_F1, uid0 app_process, no keyd\n");
        put("/data/adb/modules/nanacenter/service.sh", bootSh());
        put("/data/adb/modules/nanacenter/post-fs-data.sh", postFsSh());
        exec("chmod 755 /data/local/tmp/nana-inject.sh /data/adb/service.d/99nanacenter.sh /data/adb/ksu/service.d/99nanacenter.sh /data/adb/modules/nanacenter/service.sh /data/adb/modules/nanacenter/post-fs-data.sh");
        exec("chmod 777 /data/local/tmp");
        String a = apk == null ? "" : apk.replace("'", "");
        exec("sh /data/local/tmp/nana-inject.sh '" + a + "'");
        lastNote = "已发出注入";
        return true;
    }

    static boolean daemonAlive() {
        return new java.io.File("/data/local/tmp/nana.jd.pid").exists();
    }

    static String readyText() {
        String s = readLine("/data/local/tmp/nana.ready");
        return s.length() > 0 ? s : lastNote;
    }

    private static String readLine(String path) {
        try {
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(path));
            String s = r.readLine();
            r.close();
            return s == null ? "" : s.trim();
        } catch (Exception e) {
            return "";
        }
    }

    static void key(int code) {
        Cmd.send("key " + code);
    }

    static int killBg() {
        try { new java.io.File("/data/local/tmp/nana.killed").delete(); } catch (Exception ignored) { }
        Cmd.send("kill");
        for (int i = 0; i < 50; i++) {
            String s = readLine("/data/local/tmp/nana.killed");
            if (s.length() > 0) {
                try { return Integer.parseInt(s.trim()); } catch (Exception ignored) { return 0; }
            }
            try { Thread.sleep(40); } catch (InterruptedException ignored) { return 0; }
        }
        return 0;
    }

    static void hint(String msg) {
        if (msg == null || msg.length() == 0 || app == null) return;
        try {
            Intent i = new Intent(app, OverlayService.class);
            i.putExtra("hint", msg);
            if (android.os.Build.VERSION.SDK_INT >= 26) app.startForegroundService(i);
            else app.startService(i);
        } catch (Exception ignored) { }
    }

    static boolean wifiOn() {
        if (app == null) return false;
        try {
            WifiManager w = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
            return w != null && w.isWifiEnabled();
        } catch (Exception e) {
            return false;
        }
    }

    static String ssid() {
        if (app == null) return "";
        try {
            WifiManager w = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
            if (w != null) {
                WifiInfo i = w.getConnectionInfo();
                if (i != null) {
                    String s = i.getSSID();
                    if (s == null) s = "";
                    if (s.length() >= 2 && s.charAt(0) == '"' && s.charAt(s.length() - 1) == '"') {
                        s = s.substring(1, s.length() - 1);
                    }
                    if (s.equals("<unknown ssid>") || s.equals("0x") || s.equals("<none>")) s = "";
                    if (s.length() > 0) return s;
                }
            }
        } catch (Exception ignored) { }
        String f = readLine("/data/local/tmp/nana.ssid");
        if (f.equals("<unknown ssid>") || f.equals("0x") || f.equals("<none>")) return "";
        return f;
    }

    static void wifiSet(boolean on) {
        if (app != null) {
            try {
                WifiManager w = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
                if (w != null) w.setWifiEnabled(on);
            } catch (Exception ignored) { }
        }
        Cmd.send("wifi " + (on ? "1" : "0"));
    }

    static boolean rotationLocked() {
        if (app == null) return false;
        try {
            return Settings.System.getInt(app.getContentResolver(),
                    Settings.System.ACCELEROMETER_ROTATION, 1) == 0;
        } catch (Exception e) {
            return false;
        }
    }

    static void rotationSet(boolean locked) {
        if (app != null) {
            try {
                Settings.System.putInt(app.getContentResolver(),
                        Settings.System.ACCELEROMETER_ROTATION, locked ? 0 : 1);
            } catch (Exception ignored) { }
        }
        Cmd.send("rot " + (locked ? "0" : "1"));
    }

    static int batteryPct() {
        if (app == null) return 0;
        try {
            if (android.os.Build.VERSION.SDK_INT >= 21) {
                BatteryManager b = (BatteryManager) app.getSystemService(Context.BATTERY_SERVICE);
                if (b != null) {
                    int v = b.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
                    if (v > 0) return v;
                }
            }
            Intent bat = app.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (bat == null) return 0;
            int level = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, 0);
            int scale = bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            if (scale <= 0) return level;
            return level * 100 / scale;
        } catch (Exception e) {
            return 0;
        }
    }

    private static synchronized void exec(String cmd) {
        if (!open()) return;
        try {
            in.write((cmd + "\n").getBytes("UTF-8"));
            in.flush();
        } catch (Exception e) {
            in = null;
            proc = null;
        }
    }

    private static void put(String path, String body) {
        try {
            if (!open()) return;
            in.write(("cat > " + path + " << 'END_NANA'\n").getBytes("UTF-8"));
            in.write(body.getBytes("UTF-8"));
            in.write("END_NANA\n".getBytes("UTF-8"));
            in.flush();
        } catch (Exception e) {
            in = null;
            proc = null;
        }
    }

    private static synchronized boolean open() {
        if (alive()) return true;
        in = null;
        proc = null;
        for (int i = 0; i < SU.length; i++) {
            if (trySu(new String[]{SU[i]})) return true;
            if (trySu(new String[]{SU[i], "0"})) return true;
        }
        return false;
    }

    private static boolean trySu(String[] cmd) {
        try {
            proc = Runtime.getRuntime().exec(cmd);
            in = proc.getOutputStream();
            drain(proc.getInputStream());
            drain(proc.getErrorStream());
            exec("id");
            if (alive()) return true;
        } catch (Exception e) {
            in = null;
            proc = null;
        }
        return false;
    }

    private static boolean alive() {
        if (proc == null || in == null) return false;
        try {
            proc.exitValue();
            proc = null;
            in = null;
            return false;
        } catch (IllegalThreadStateException e) {
            return true;
        }
    }

    private static void drain(final InputStream s) {
        Thread t = new Thread(new Runnable() {
            public void run() {
                byte[] b = new byte[256];
                try {
                    while (s.read(b) >= 0) { /* discard */ }
                } catch (Exception ignored) { }
            }
        }, "su-drain");
        t.setDaemon(true);
        t.start();
    }
}
