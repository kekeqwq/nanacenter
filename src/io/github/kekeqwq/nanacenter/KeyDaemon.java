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
    }

    private static void doKill() {
        int n = 0;
        String home = homePkg();
        String list = out(new String[]{"pm", "list", "packages", "-3"});
        String[] lines = list.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String p = lines[i].trim();
            if (p.startsWith("package:")) p = p.substring(8);
            if (p.length() == 0 || p.equals(PKG) || p.equals(home)) continue;
            if (p.equals("io.github.kekeqwq.nanaclean")) continue;
            if (p.contains("magisk") || p.contains("kernelsu") || p.contains(".ksu")) continue;
            if (p.startsWith("com.android.") || p.startsWith("com.google.android.")) continue;
            sh("am force-stop " + p);
            n++;
        }
        write("/data/local/tmp/nana.killed", String.valueOf(n), false);
        try { new File("/data/local/tmp/nana.killed").setReadable(true, false); } catch (Exception ignored) { }
        log("kill n=" + n);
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
