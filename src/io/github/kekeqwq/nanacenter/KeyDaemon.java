// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kekeqwq.nanacenter;

import android.system.Os;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.InputStreamReader;

/**
 * uid 0 Java process started by Magisk via app_process.
 * EVIOCGRAB KEY_F1 + fifo commands. Never su, never native.
 */
public final class KeyDaemon {
    static final String PKG = "io.github.kekeqwq.nanacenter";
    static final String CMD = "/data/local/tmp/nana.cmd";

    public static void main(String[] args) {
        write("/data/local/tmp/nana.jd.pid", String.valueOf(android.os.Process.myPid()), false);
        log("KeyDaemon start pid=" + android.os.Process.myPid()
                + " uid=" + android.os.Process.myUid());
        fifo();
        new Thread(new Runnable() {
            public void run() { cmds(); }
        }, "nana-cmd").start();
        new Thread(new Runnable() {
            public void run() { ssidLoop(); }
        }, "nana-ssid").start();
        KeyGrab g = new KeyGrab(new Runnable() {
            public void run() { summon(); }
        });
        g.run();
    }

    /** uid0 am start bypasses Android 10+ background activity block. */
    private static void summon() {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{
                    "am", "start", "--user", "0",
                    "-n", PKG + "/.PanelActivity",
                    "-f", "0x30000000",
                    "--ez", "nana_toggle", "true",
                    "--ei", "t", String.valueOf((int) (System.currentTimeMillis() & 0x7fffffff)),
                    "--activity-no-animation"
            });
            drain(p);
        } catch (Exception e) {
            log("summon " + e);
        }
    }

    private static void drain(final Process p) {
        Thread t = new Thread(new Runnable() {
            public void run() {
                try { p.getInputStream().close(); } catch (Exception ignored) { }
                try { p.getErrorStream().close(); } catch (Exception ignored) { }
                try { p.getOutputStream().close(); } catch (Exception ignored) { }
            }
        }, "am-drain");
        t.setDaemon(true);
        t.start();
    }

    private static void fifo() {
        try { Os.remove(CMD); } catch (Exception ignored) { }
        try { new File(CMD).delete(); } catch (Exception ignored) { }
        try { Os.mkfifo(CMD, 0666); } catch (Exception ignored) { }
        try { new File(CMD).setReadable(true, false); new File(CMD).setWritable(true, false); } catch (Exception ignored) { }
    }

    private static void cmds() {
        for (;;) {
            BufferedReader r = null;
            try {
                r = new BufferedReader(new InputStreamReader(new FileInputStream(CMD), "UTF-8"));
                String line;
                while ((line = r.readLine()) != null) doCmd(line);
            } catch (Exception e) {
                log("cmd " + e);
            }
            try { if (r != null) r.close(); } catch (Exception ignored) { }
            try { Thread.sleep(200); } catch (InterruptedException e) { return; }
        }
    }

    private static void doCmd(String line) {
        line = line.trim();
        if (line.length() == 0) return;
        if (line.startsWith("kill")) doKill();
        else if (line.equals("wifi 1")) sh("svc wifi enable");
        else if (line.equals("wifi 0")) sh("svc wifi disable");
        else if (line.startsWith("key ")) sh("input keyevent " + line.substring(4).trim());
        else if (line.startsWith("rot ")) sh("settings put system accelerometer_rotation " + line.substring(4).trim());
        else if (line.equals("epd")) doEpd();
    }

    /** Close panel first; wait until it is gone; then GC the e-ink. */
    private static void doEpd() {
        try { Thread.sleep(800); } catch (InterruptedException e) { return; }
        String[] paths = {
                "/sys/class/graphics/fb0/epd_refresh",
                "/sys/class/graphics/fb0/refresh",
                "/sys/class/graphics/fb0/epd_force_update",
                "/sys/devices/platform/rk-fb/graphics/fb0/epd_refresh"
        };
        for (int i = 0; i < paths.length; i++) {
            if (new File(paths[i]).exists()) write(paths[i], "1", false);
        }
        sh("settings put secure accessibility_display_inversion_enabled 1");
        try { Thread.sleep(400); } catch (InterruptedException ignored) { }
        sh("settings put secure accessibility_display_inversion_enabled 0");
        log("epd");
    }

    /** Exact extras from device dump. Not guessed. Skip does not apply to these. */
    static final String[] EXTRA = {
            "com.readmoo.mooreader.eink",
            "com.readmoo.dict",
            "com.readmoo.upgrade",
            "acr.browser.barebones",
            "net.toload.main.hd",
            "com.android.music",
            "com.android.musicfx",
            "com.android.gallery3d",
            "com.DeviceTest",
            "com.product.test",
            "com.cghs.stresstest",
            "com.android.egg",
            "com.android.dreams.basic",
            "com.android.bips",
            "com.android.printspooler",
            "com.android.printservice.recommendation",
            "com.android.traceur",
            "com.android.cts.ctsshim",
            "com.android.cts.priv.ctsshim",
            "com.android.bookmarkprovider",
            "com.android.htmlviewer",
            "com.android.wallpaper.livepicker"
    };

    private static void doKill() {
        int n = 0;
        String home = homePkg();
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<String>();
        addPkgs(set, out(new String[]{"pm", "list", "packages", "-3"}));
        for (int i = 0; i < EXTRA.length; i++) set.add(EXTRA[i]);
        addCmp(set, out(new String[]{"dumpsys", "activity", "recents"}));
        java.util.Iterator<String> it = set.iterator();
        while (it.hasNext()) {
            String p = it.next();
            if (skipKill(p, home)) {
                it.remove();
                continue;
            }
            sh("am force-stop " + p);
            n++;
            log("kill " + p);
        }
        write("/data/local/tmp/nana.killed", String.valueOf(n), false);
        try { new File("/data/local/tmp/nana.killed").setReadable(true, false); } catch (Exception ignored) { }
        log("kill n=" + n);
    }

    private static boolean skipKill(String p, String home) {
        if (p.length() == 0 || p.equals(PKG) || p.equals(home)) return true;
        if (extraPkg(p)) return false;
        if (p.equals("io.github.kekeqwq.nanaclean")) return true;
        if (p.contains("magisk") || p.contains("kernelsu") || p.contains(".ksu")) return true;
        if (p.startsWith("com.android.") || p.startsWith("com.google.android.")) return true;
        if (p.equals("android") || p.startsWith("android.")) return true;
        if (p.startsWith("com.qualcomm.") || p.startsWith("com.rockchip.") || p.startsWith("com.tpv")) return true;
        return false;
    }

    private static boolean extraPkg(String p) {
        for (int i = 0; i < EXTRA.length; i++) if (EXTRA[i].equals(p)) return true;
        return false;
    }

    private static void addPkgs(java.util.Set<String> set, String list) {
        if (list == null || list.length() == 0) return;
        String[] lines = list.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String p = stripPkg(lines[i]);
            if (p.length() > 0) set.add(p);
        }
    }

    private static String stripPkg(String line) {
        String p = line.trim();
        if (p.startsWith("package:")) p = p.substring(8);
        int c = p.indexOf(':');
        if (c > 0 && p.startsWith("package")) p = p.substring(c + 1);
        return p.trim();
    }

    private static void addCmp(java.util.Set<String> set, String dump) {
        if (dump == null) return;
        int i = 0;
        while (true) {
            int p = dump.indexOf("cmp=", i);
            if (p < 0) break;
            int sl = dump.indexOf('/', p);
            if (sl < 0) break;
            String pkg = dump.substring(p + 4, sl).trim();
            int sp = pkg.lastIndexOf(' ');
            if (sp >= 0) pkg = pkg.substring(sp + 1);
            if (pkg.length() > 0) set.add(pkg);
            i = sl + 1;
        }
    }

    private static String homePkg() {
        String s = out(new String[]{"cmd", "package", "resolve-activity", "--brief",
                "-a", "android.intent.action.MAIN", "-c", "android.intent.category.HOME"});
        String[] lines = s.split("\n");
        if (lines.length == 0) return "";
        String last = lines[lines.length - 1].trim();
        int sl = last.indexOf('/');
        return sl > 0 ? last.substring(0, sl) : last;
    }

    private static void sh(String cmd) {
        try {
            Runtime.getRuntime().exec(new String[]{"sh", "-c", cmd}).waitFor();
        } catch (Exception ignored) { }
    }

    private static String out(String[] cmd) {
        try {
            Process p = Runtime.getRuntime().exec(cmd);
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
            StringBuilder b = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) {
                if (b.length() > 0) b.append('\n');
                b.append(line);
            }
            r.close();
            p.waitFor();
            return b.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static void log(String s) {
        write("/data/local/tmp/nana.log", s + "\n", true);
    }

    private static void ssidLoop() {
        for (;;) {
            String s = findSsid(out(new String[]{"sh", "-c",
                    "iw dev wlan0 link 2>/dev/null || iw wlan0 link 2>/dev/null"}));
            if (s.length() == 0) {
                s = findSsid(out(new String[]{"sh", "-c",
                        "dumpsys wifi 2>/dev/null | grep -m 1 'SSID:'"}));
            }
            write("/data/local/tmp/nana.ssid", s, false);
            try {
                new File("/data/local/tmp/nana.ssid").setReadable(true, false);
            } catch (Exception ignored) { }
            try { Thread.sleep(5000); } catch (InterruptedException e) { return; }
        }
    }

    private static String findSsid(String raw) {
        if (raw == null) return "";
        String[] keys = {"SSID:", "ssid="};
        for (int k = 0; k < keys.length; k++) {
            int i = 0;
            while (true) {
                int p = raw.indexOf(keys[k], i);
                if (p < 0) break;
                String rest = raw.substring(p + keys[k].length()).trim();
                int end = rest.length();
                for (int j = 0; j < rest.length(); j++) {
                    char c = rest.charAt(j);
                    if (c == '\n' || c == '\r' || c == ',' || c == ' ') {
                        end = j;
                        break;
                    }
                }
                String s = rest.substring(0, end).replace("\"", "").trim();
                if (s.length() > 0 && !s.equals("<unknown") && !s.equals("<none>")
                        && !s.equals("0x") && !s.equals("null") && !s.startsWith("<unknown")) {
                    return s;
                }
                i = p + keys[k].length();
            }
        }
        return "";
    }

    private static void write(String path, String s, boolean append) {
        try {
            FileWriter w = new FileWriter(path, append);
            w.write(s);
            w.close();
        } catch (Exception ignored) { }
    }
}
