// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kekeqwq.nanacenter;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.FileWriter;

/** Dual PWM: cold_bar + warm_bar. Brightness × mix; off writes both 0. */
final class Backlight {
    static final String COLD =
            "/sys/devices/platform/pwm-leds/leds/cold_bar/brightness";
    static final String WARM =
            "/sys/devices/platform/pwm-leds/leds/warm_bar/brightness";
    static final String COLD_MAX =
            "/sys/devices/platform/pwm-leds/leds/cold_bar/max_brightness";
    static final String WARM_MAX =
            "/sys/devices/platform/pwm-leds/leds/warm_bar/max_brightness";
    static final String STATE = "/data/local/tmp/nana.light";

    boolean on;
    int bright = 70;
    int temp = 42;
    private int maxC = 255;
    private int maxW = 255;

    void loadMax() {
        int c = readInt(COLD_MAX, -1);
        int w = readInt(WARM_MAX, -1);
        if (c > 0) maxC = c;
        if (w > 0) maxW = w;
    }

    void read() {
        loadMax();
        int c = readInt(COLD, 0);
        int w = readInt(WARM, 0);
        if (c <= 0 && w <= 0) {
            on = false;
            loadSaved();
            return;
        }
        on = true;
        float cn = c / (float) maxC;
        float wn = w / (float) maxW;
        float sum = cn + wn;
        int b = Math.round(sum * 100f);
        if (b < 0) b = 0;
        if (b > 100) b = 100;
        int t = sum <= 0.0001f ? temp : Math.round(wn / sum * 100f);
        if (t < 0) t = 0;
        if (t > 100) t = 100;
        bright = b;
        temp = t;
        save();
    }

    void apply() {
        loadMax();
        if (!on) {
            writeInt(COLD, 0);
            writeInt(WARM, 0);
            save();
            return;
        }
        float b = bright / 100f;
        float t = temp / 100f;
        int c = Math.round(b * (1f - t) * maxC);
        int w = Math.round(b * t * maxW);
        if (c < 0) c = 0;
        if (c > maxC) c = maxC;
        if (w < 0) w = 0;
        if (w > maxW) w = maxW;
        writeInt(COLD, c);
        writeInt(WARM, w);
        save();
    }

    private void save() {
        try {
            FileWriter f = new FileWriter(STATE);
            f.write(bright + " " + temp + "\n");
            f.close();
        } catch (Exception ignored) { }
    }

    private void loadSaved() {
        try {
            BufferedReader r = new BufferedReader(new FileReader(STATE));
            String line = r.readLine();
            r.close();
            if (line == null) return;
            String[] p = line.trim().split(" ");
            if (p.length < 2) return;
            bright = clamp(Integer.parseInt(p[0]));
            temp = clamp(Integer.parseInt(p[1]));
        } catch (Exception ignored) { }
    }

    private static int clamp(int v) {
        if (v < 0) return 0;
        if (v > 100) return 100;
        return v;
    }

    private static int readInt(String path, int fallback) {
        try {
            BufferedReader r = new BufferedReader(new FileReader(path));
            String s = r.readLine();
            r.close();
            if (s == null) return fallback;
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private static boolean writeInt(String path, int v) {
        try {
            FileWriter f = new FileWriter(path);
            f.write(String.valueOf(v));
            f.close();
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
