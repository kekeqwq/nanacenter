// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kekeqwq.nanacenter;

import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;

import java.io.FileDescriptor;
import java.io.FileReader;
import java.io.FileWriter;
import java.lang.reflect.Method;

/**
 * uid0: EVIOCGRAB the gpio-keys node (whole device), swallow KEY_F1,
 * re-inject every other event via uinput so page-up/down still work.
 */
final class KeyGrab implements Runnable {
    static final int KEY_F1 = 59;
    static final int EV_SYN = 0;
    static final int EV_KEY = 1;
    static final int EV_MSC = 4;
    static final int EVIOCGRAB = 0x40044590;
    static final int UI_DEV_CREATE = 0x5501;
    static final int UI_DEV_DESTROY = 0x5502;
    static final int UI_SET_EVBIT = 0x40045564;
    static final int UI_SET_KEYBIT = 0x40045565;
    static final int UI_SET_MSCBIT = 0x40045568;

    volatile boolean ok;
    private final Runnable fire;
    private long last;
    private FileDescriptor uinput;

    KeyGrab(Runnable fire) {
        this.fire = fire;
    }

    public void run() {
        while (!Thread.currentThread().isInterrupted()) {
            uinput = openUinput();
            boolean grab = uinput != null;
            if (!grab) log("uinput fail, listen without grab");
            FileDescriptor[] fds = openAll(grab);
            if (fds.length > 0) {
                ok = true;
                log(grab ? "grab+pass KEY_F1 steal 20ms" : "nograb listen KEY_F1");
                loop(fds, grab);
                ok = false;
            }
            closeUinput();
            try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
        }
    }

    private void loop(FileDescriptor[] fds, boolean steal) {
        StructPollfd[] pf = new StructPollfd[fds.length];
        byte[][] buf = new byte[fds.length][256];
        int[] fill = new int[fds.length];
        int[] evsz = new int[fds.length];
        for (int i = 0; i < fds.length; i++) {
            pf[i] = new StructPollfd();
            pf[i].fd = fds[i];
            pf[i].events = (short) OsConstants.POLLIN;
        }
        Thread thief = null;
        if (steal) {
            thief = new Thread(new Runnable() {
                public void run() {
                    while (!Thread.currentThread().isInterrupted()) {
                        for (int i = 0; i < fds.length; i++) grab(fds[i]);
                        try { Thread.sleep(20); } catch (InterruptedException e) { return; }
                    }
                }
            }, "nana-steal");
            thief.start();
        }
        try {
        while (!Thread.currentThread().isInterrupted()) {
            try {
                Os.poll(pf, 2000);
            } catch (Exception e) {
                break;
            }
            boolean dead = false;
            for (int i = 0; i < fds.length; i++) {
                int re = pf[i].revents;
                if ((re & (OsConstants.POLLERR | OsConstants.POLLHUP | OsConstants.POLLNVAL)) != 0) {
                    dead = true;
                    break;
                }
                if ((re & OsConstants.POLLIN) == 0) continue;
                try {
                    int n = Os.read(fds[i], buf[i], fill[i], buf[i].length - fill[i]);
                    if (n <= 0) continue;
                    fill[i] += n;
                } catch (Exception e) {
                    dead = true;
                    break;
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
            if (dead) break;
        }
        } finally {
            if (thief != null) thief.interrupt();
            for (int i = 0; i < fds.length; i++) {
                try { Os.close(fds[i]); } catch (Exception ignored) { }
            }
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
        if (type == EV_KEY && code == KEY_F1) {
            if (value == 1) {
                long now = android.os.SystemClock.uptimeMillis();
                if (now - last >= 180) {
                    last = now;
                    fire.run();
                }
            }
            return;
        }
        if (uinput != null) {
            try { Os.write(uinput, b, off, sz); } catch (Exception ignored) { }
        }
    }

    private FileDescriptor openUinput() {
        String[] paths = { "/dev/uinput", "/dev/input/uinput" };
        for (int p = 0; p < paths.length; p++) {
            FileDescriptor fd = null;
            try {
                fd = Os.open(paths[p], OsConstants.O_RDWR, 0);
                ioctl(fd, UI_SET_EVBIT, EV_SYN);
                ioctl(fd, UI_SET_EVBIT, EV_KEY);
                ioctl(fd, UI_SET_EVBIT, EV_MSC);
                for (int k = 1; k < 256; k++) {
                    if (k == KEY_F1) continue;
                    ioctl(fd, UI_SET_KEYBIT, k);
                }
                for (int m = 0; m < 8; m++) ioctl(fd, UI_SET_MSCBIT, m);
                byte[] udev = new byte[1116];
                byte[] name = "nana-pass".getBytes("UTF-8");
                System.arraycopy(name, 0, udev, 0, name.length);
                udev[80] = 0x19;
                udev[82] = 0x4e;
                udev[84] = 0x01;
                udev[86] = 0x01;
                Os.write(fd, udev, 0, udev.length);
                ioctl(fd, UI_DEV_CREATE, 0);
                log("uinput ok " + paths[p]);
                return fd;
            } catch (Exception e) {
                log("uinput " + paths[p] + " " + e);
                if (fd != null) try { Os.close(fd); } catch (Exception ignored) { }
            }
        }
        return null;
    }

    private void closeUinput() {
        FileDescriptor fd = uinput;
        uinput = null;
        if (fd == null) return;
        try { ioctl(fd, UI_DEV_DESTROY, 0); } catch (Exception ignored) { }
        try { Os.close(fd); } catch (Exception ignored) { }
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

    private FileDescriptor[] openAll(boolean grab) {
        java.util.ArrayList<FileDescriptor> gpio = new java.util.ArrayList<FileDescriptor>();
        java.util.ArrayList<FileDescriptor> other = new java.util.ArrayList<FileDescriptor>();
        for (int i = 0; i < 32; i++) {
            String name = readLine("/sys/class/input/event" + i + "/device/name");
            if (name.length() == 0) continue;
            String low = name.toLowerCase();
            if (low.contains("nana") || low.contains("pass")) continue;
            if (low.contains("touch") || low.contains("elan") || low.contains("goodix")
                    || low.contains("fts") || low.contains("synaptics")
                    || low.contains("focaltech") || low.contains("gt9")) continue;
            if (low.contains("pwr") || low.contains("power") || low.contains("adc-keys")) continue;
            boolean keys = low.contains("gpio") || low.contains("rk_keys")
                    || low.contains("hotkey") || low.contains("funkey") || low.contains("rk805");
            boolean f1 = capHasF1("/sys/class/input/event" + i + "/device/capabilities/key");
            if (!f1 && !(keys && i == 6)) continue;
            FileDescriptor fd = openDev("/dev/input/event" + i, grab);
            if (fd == null) continue;
            if (keys) gpio.add(fd);
            else other.add(fd);
        }
        if (gpio.isEmpty() && other.isEmpty()) {
            FileDescriptor fd = openDev("/dev/input/event6", grab);
            if (fd != null) gpio.add(fd);
        }
        if (!gpio.isEmpty()) {
            for (int i = 0; i < other.size(); i++) {
                try { Os.close(other.get(i)); } catch (Exception ignored) { }
            }
            return gpio.toArray(new FileDescriptor[gpio.size()]);
        }
        return other.toArray(new FileDescriptor[other.size()]);
    }

    private static FileDescriptor openDev(String path, boolean grab) {
        FileDescriptor fd = null;
        try {
            fd = Os.open(path, OsConstants.O_RDONLY, 0);
            if (grab) {
                grab(fd);
                lockNode(path);
            }
            return fd;
        } catch (Exception e) {
            if (fd != null) try { Os.close(fd); } catch (Exception ignored) { }
            return null;
        }
    }

    private static void lockNode(String path) {
        try { Os.chown(path, 0, 1004); } catch (Exception ignored) { }
        try { Os.chmod(path, 0660); } catch (Exception ignored) { }
        log("lock " + path + " 660 input");
    }

    private static void grab(FileDescriptor fd) {
        try { ioctl(fd, EVIOCGRAB, 1); } catch (Throwable ignored) { }
    }

    private static void ioctl(FileDescriptor fd, int req, int val) {
        try {
            Class<?> ref = Class.forName("android.system.Int32Ref");
            Object arg = ref.getConstructor(int.class).newInstance(Integer.valueOf(val));
            Method m = Os.class.getMethod("ioctlInt", FileDescriptor.class, int.class, ref);
            m.invoke(null, fd, Integer.valueOf(req), arg);
        } catch (Throwable t) {
            throw new RuntimeException(t);
        }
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

    private static void log(String s) {
        try {
            FileWriter w = new FileWriter("/data/local/tmp/nana.log", true);
            w.write(s + "\n");
            w.close();
        } catch (Exception ignored) { }
    }
}
