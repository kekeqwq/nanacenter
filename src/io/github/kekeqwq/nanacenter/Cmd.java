// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kekeqwq.nanacenter;

import java.io.FileOutputStream;

/** One-way IPC to uid0 KeyDaemon. App never calls su. */
final class Cmd {
    static final String PATH = "/data/local/tmp/nana.cmd";

    private Cmd() {}

    static void send(String line) {
        if (line == null || line.length() == 0) return;
        try {
            FileOutputStream f = new FileOutputStream(PATH, true);
            f.write((line + "\n").getBytes("UTF-8"));
            f.close();
        } catch (Exception ignored) { }
    }
}
