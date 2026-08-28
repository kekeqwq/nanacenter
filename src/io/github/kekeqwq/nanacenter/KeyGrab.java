// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kekeqwq.nanacenter;

import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;

import java.io.FileDescriptor;
import java.io.FileReader;
import java.lang.reflect.Method;

/**
 * uid0 EVIOCGRAB KEY_F1. Fire on key down. No su, no native.
 */
final class KeyGrab implements Runnable {
    static final int KEY_F1 = 59;
    static final int EV_KEY = 1;
    static final int EVIOCGRAB = 0x40044590;

    volatile boolean ok;
    private final Runnable fire;
    private long last;

    KeyGrab(Runnable fire) {
        this.fire = fire;
    }

    public void run() {
        while (!Thread.currentThread().isInterrupted()) {
            FileDescriptor[] fds = openAll();
            if (fds.length > 0) {
                ok = true;
                loop(fds);
                ok = false;
            }
            try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
        }
    }

    private void loop(FileDescriptor[] fds) {
        StructPollfd[] pf = new StructPollfd[fds.length];
        byte[][] buf = new byte[fds.length][256];
        int[] fill = new int[fds.length];
        int[] evsz = new int[fds.length];
        for (int i = 0; i < fds.length; i++) {
            pf[i] = new StructPollfd();
            pf[i].fd = fds[i];
            pf[i].events = (short) OsConstants.POLLIN;
        }
        while (!Thread.currentThread().isInterrupted()) {
            try {
                Os.poll(pf, 2000);
            } catch (Exception e) {
                break;
            }
            for (int i = 0; i < fds.length; i++) {
                if ((pf[i].revents & OsConstants.POLLIN) == 0) continue;
                try {
                    int n = Os.read(fds[i], buf[i], fill[i], buf[i].length - fill[i]);
                    if (n <= 0) continue;
                    fill[i] += n;
                } catch (Exception e) {
                    continue;
                }
                if (evsz[i] == 0) evsz[i] = detect(buf[i], fill[i]);
                int sz = evsz[i] == 0 ? 0 : evsz[i];
                int pos = 0;
                while (sz > 0 && fill[i] - pos >= sz) {
                    handle(buf[i], pos, sz);
                    pos += sz;
                }
                if (pos > 0) {
                    System.arraycopy(buf[i], pos, buf[i], 0, fill[i] - pos);
                    fill[i] -= pos;
                }
            }
        }
        for (int i = 0; i < fds.length; i++) {
            try { Os.close(fds[i]); } catch (Exception ignored) { }
        }
    }

    private void handle(byte[] b, int off, int sz) {
        int toff = sz == 16 ? 8 : 16;
        int type = (b[off + toff] & 255) | ((b[off + toff + 1] & 255) << 8);
        int code = (b[off + toff + 2] & 255) | ((b[off + toff + 3] & 255) << 8);
        int value = (b[off + toff + 4] & 255)
                | ((b[off + toff + 5] & 255) << 8)
                | ((b[off + toff + 6] & 255) << 16)
                | ((b[off + toff + 7] & 255) << 24);
        if (type != EV_KEY || code != KEY_F1 || value != 1) return;
        long now = android.os.SystemClock.uptimeMillis();
        if (now - last < 180) return;
        last = now;
        fire.run();
    }

    private static int detect(byte[] b, int n) {
        boolean ok24 = n >= 24 && valid(b, 16);
        boolean ok16 = n >= 16 && valid(b, 8);
        if (ok24 && !ok16) return 24;
        if (ok16 && !ok24) return 16;
        if (ok24) return 24;
        return 0;
    }

    private static boolean valid(byte[] b, int toff) {
        int t = (b[toff] & 255) | ((b[toff + 1] & 255) << 8);
        int c = (b[toff + 2] & 255) | ((b[toff + 3] & 255) << 8);
        if (t == 0 && c <= 8) return true;
        if (t == 1 && c < 768) return true;
        if (t == 4 && c < 16) return true;
        if (t == 20 && c <= 1) return true;
        return t == 17;
    }

    private FileDescriptor[] openAll() {
        java.util.ArrayList<FileDescriptor> out = new java.util.ArrayList<FileDescriptor>();
        for (int i = 0; i < 32; i++) {
            String name = readLine("/sys/class/input/event" + i + "/device/name");
            if (name.length() == 0) continue;
            String low = name.toLowerCase();
            if (low.contains("touch") || low.contains("elan") || low.contains("goodix")
                    || low.contains("fts") || low.contains("synaptics")
                    || low.contains("focaltech") || low.contains("gt9")) continue;
            if (low.contains("pwr") || low.contains("power") || low.contains("adc-keys")) continue;
            boolean keys = low.contains("gpio") || low.contains("rk_keys")
                    || low.contains("hotkey") || low.contains("funkey") || low.contains("rk805");
            boolean f1 = capHasF1("/sys/class/input/event" + i + "/device/capabilities/key");
            if (!f1 && !(keys && i == 6)) continue;
            FileDescriptor fd = openGrab("/dev/input/event" + i);
            if (fd != null) out.add(fd);
        }
        if (out.isEmpty()) {
            FileDescriptor fd = openGrab("/dev/input/event6");
            if (fd != null) out.add(fd);
        }
        return out.toArray(new FileDescriptor[out.size()]);
    }

    private static FileDescriptor openGrab(String path) {
        try {
            FileDescriptor fd = Os.open(path, OsConstants.O_RDONLY, 0);
            grab(fd);
            return fd;
        } catch (Exception e) {
            return null;
        }
    }

    /** Runtime ioctl — SDK stub android.jar hides ioctlInt. */
    private static void grab(FileDescriptor fd) {
        try {
            Class<?> ref = Class.forName("android.system.Int32Ref");
            Object arg = ref.getConstructor(int.class).newInstance(1);
            Method m = Os.class.getMethod("ioctlInt", FileDescriptor.class, int.class, ref);
            m.invoke(null, fd, Integer.valueOf(EVIOCGRAB), arg);
        } catch (Throwable ignored) { }
    }

    private static boolean capHasF1(String path) {
        String s = readLine(path);
        if (s.length() == 0) return false;
        String[] parts = s.trim().split("\\s+");
        int nw = parts.length;
        if (nw == 0) return false;
        int wordBits = 32;
        for (int i = 0; i < nw; i++) if (parts[i].length() > 8) wordBits = 64;
        int fromLow = KEY_F1 / wordBits;
        int idx = nw - 1 - fromLow;
        if (idx < 0 || idx >= nw) return false;
        try {
            long w = Long.parseLong(parts[idx], 16);
            return ((w >> (KEY_F1 % wordBits)) & 1L) != 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static String readLine(String path) {
        try {
            FileReader r = new FileReader(path);
            char[] c = new char[256];
            int n = r.read(c);
            r.close();
            if (n <= 0) return "";
            while (n > 0 && (c[n - 1] == '\n' || c[n - 1] == '\r')) n--;
            return new String(c, 0, n);
        } catch (Exception e) {
            return "";
        }
    }
}
