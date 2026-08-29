# NanaCenter 3.12

给阉割了系统控制中心的 **Android 11 墨水屏阅读器** 用的根权限控制中心。

物理 **中心键 KEY_F1**（`gpio-keys`）呼出；再按或点面板下方空白处关闭。无浮动图标。无动画。黑白线稿。点按反色只作瞬间反馈。

纯 Java。Magisk 只负责开机后用 `app_process` 拉起 **uid 0** 的 `KeyDaemon`：对 `gpio-keys` 做 `EVIOCGRAB`，只吞 **KEY_F1**，上下翻页等其它键经 `/dev/uinput` 回注。面板用 `am start`。运行时按键不走 `su`，没有 native。`post-fs-data.sh` 为空，不会卡开机动画。

- 返回 `‹`  → `KEYCODE_BACK`，立刻关面板
- 主页 `□`  → 回桌面，立刻关面板
- 清进程 `×`  → `am force-stop` 第三方 + 最近任务 + Readmoo/mooInk 系统阅读器（留桌面、Magisk、自己）
- 自动旋转 / 已锁定 → 只写 `Settings.System.ACCELEROMETER_ROTATION`
- 刷新 → 先关面板，等 800ms 后再全刷（sysfs + 反色一闪）

包名：`io.github.kekeqwq.nanacenter`  
版本：**3.12**（versionCode 42）  
日期：2026-08-29  
许可：GNU GPL v3 或更新版本

## 依赖

- 已 root 的 Android 11（Magisk 或 KernelSU）
- USB 调试已开
- 第一次运行必须在 Magisk / KSU 里 **永久允许 NanaCenter**
- 构建：NixOS（`flake.nix`）或 Linux + JDK 17 + Android build-tools 34

不走「显示在其他应用上层」，不走无障碍。

---

## 用 adb 安装

```
包名           io.github.kekeqwq.nanacenter
说明书         io.github.kekeqwq.nanacenter/.LaunchActivity
面板           io.github.kekeqwq.nanacenter/.PanelActivity
服务           io.github.kekeqwq.nanacenter/.OverlayService
中心键         gpio-keys  KEY_F1  （uid0 EVIOCGRAB，其它键 uinput 回注）
冷光           /sys/devices/platform/pwm-leds/leds/cold_bar/brightness
暖光           /sys/devices/platform/pwm-leds/leds/warm_bar/brightness
字体           /system/fonts/NotoSansCJK-Regular.ttc  第 2 面（简体）
```

```bash
adb uninstall io.github.kekeqwq.nanacenter   # 签名不同时
adb install build/NanaCenter.apk
adb shell am start -n io.github.kekeqwq.nanacenter/.LaunchActivity
```

**说明书必须写着版本 3.12。** 打开一次以注入开机脚本。Magisk 永久放行。

直接弹出面板：

```bash
adb shell am start -n io.github.kekeqwq.nanacenter/.PanelActivity
```

回桌面：

```bash
adb shell input keyevent 3
```

## 开机

注入后写入：

- `/data/adb/service.d/99nanacenter.sh`
- `/data/adb/modules/nanacenter/service.sh`（等 `sys.boot_completed`）
- `/data/adb/modules/nanacenter/post-fs-data.sh`（`exit 0`）

不要把读键放进 `post-fs-data`。输入节点保持 `660 root:input`（不再 666），应用进程打不开 gpio-keys，无法抢 grab。KeyDaemon 另有 20ms 线程反复 `EVIOCGRAB`，已打开的阅读器 fd 也会被抢回来。

上下翻页键与中心键在同一 `gpio-keys` 节点。整设备 `EVIOCGRAB` 后，非 F1 事件写入虚拟键 `nana-pass`。每轮 poll（≤2s）再 `EVIOCGRAB` 一次，把 mooInk 等后抢的占用抢回来。若日志出现 `uinput fail`，则退化为不 grab。

清进程 = `pm list packages -3` + 下列精确系统包（机内全单筛出，不是模糊匹配）。跳过桌面、Magisk、`com.android.*`（名单内除外）、`com.rockchip.*`、`com.tpv*`。

## 日志

```bash
adb shell su -c 'tail -50 /data/local/tmp/nana.log'
adb shell su -c 'cat /data/local/tmp/nana.jd.pid; cat /data/local/tmp/nana.ready'
```

| 日志 | 含义 |
| --- | --- |
| `KeyDaemon start pid=… uid=0` | uid0 Java 读键已起来 |
| `uinput ok /dev/uinput` | 翻页键回注已建立 |
| `grab+pass KEY_F1 only` | 只吞中心键，其它键回注 |
| `JD_OK pid=…` | 注入成功 |
| `kill n=N` | 清进程个数 |

## 卸载与清理

卸 APK **不会**清 Magisk 脚本和 `/data/local/tmp/nana*`。只删相关文件，**不要** `rm -rf /data/local/tmp`。

```bash
adb shell su -c '
killall nana-keyd 2>/dev/null
pid=$(cat /data/local/tmp/nana.jd.pid 2>/dev/null)
[ -n "$pid" ] && kill -9 $pid 2>/dev/null
rm -rf /data/adb/modules/nanacenter /data/adb/modules_update/nanacenter
rm -f /data/adb/service.d/99nanacenter.sh
rm -f /data/adb/ksu/service.d/99nanacenter.sh
rm -f /data/adb/post-fs-data.d/99nanacenter.sh
rm -f /data/local/tmp/nana*
pm uninstall io.github.kekeqwq.nanacenter
'
```

Magisk 若显示安全模式：正常重启，开机不要按音量键。不要再启用旧版 NanaCenter 模块。

---

## 在 NixOS 上构建

`nixpkgs`：`nixos-unstable-small`。Android 套件：nixpkgs `androidenv`（build-tools 34 + `android.jar` 34）。只支持 **x86_64-linux**。纯 Java，无 NDK。

```bash
unzip NanaCenter-3.12-src.zip
cd NanaCenter-3.12
nix develop          # 第一次拉 SDK
make apk             # build/NanaCenter.apk
```

或：

```bash
nix build            # result/NanaCenter.apk
```

## 不用 Nix

```bash
export ANDROID_SDK_ROOT=/path/to/android-sdk
export ANDROID_BUILD_TOOLS=$ANDROID_SDK_ROOT/build-tools/34.0.0
export ANDROID_JAR=$ANDROID_SDK_ROOT/platforms/android-34/android.jar
make apk
```

无 Gradle：`javac -g:none`、`d8 --release`、`aapt`、`zipalign`、`apksigner`。

## 源码结构

```
Makefile
flake.nix
AndroidManifest.xml
src/io/github/kekeqwq/nanacenter/
  LaunchActivity.java    说明书；必要时注入
  PanelActivity.java     顶部浮窗 Dialog
  OverlayService.java    前台保活 + Toast
  CenterView.java        四区线稿
  KeyDaemon.java         uid0 app_process：占键、清进程、SSID
  KeyGrab.java           EVIOCGRAB gpio-keys；吞 KEY_F1，其它键 uinput 回注
  Root.java              开机脚本、su 仅首次注入
  Cmd.java               写 nana.cmd fifo
  Backlight.java         cold_bar / warm_bar
  BootReceiver.java
  Dark.java
res/drawable/ic_launcher.xml
LICENSE / COPYING
```

## 许可

Copyright (C) 2026 kekeqwq

NanaCenter is free software: you can redistribute it and/or modify it under
the terms of the GNU General Public License as published by the Free
Software Foundation, either version 3 of the License, or (at your
option) any later version.

完整文本见 [`LICENSE`](LICENSE)。

SPDX-License-Identifier: GPL-3.0-or-later
