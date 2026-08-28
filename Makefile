# NanaCenter — GPL-3.0-or-later. See LICENSE.
# Tiny APK: javac + d8 + aapt + apksigner. No Gradle, no AndroidX.
# Flake exports ANDROID_BUILD_TOOLS and ANDROID_JAR (nixpkgs androidenv).
# POSIX sh only — Nix sandbox has no /bin/bash.
SHELL := /bin/sh
SRC := src/io/github/kekeqwq/nanacenter
OBJ := build/obj
GEN := build/gen
OUT := build
APK := $(OUT)/NanaCenter.apk

SDK ?= $(or $(ANDROID_SDK_ROOT),$(ANDROID_HOME))
BT  ?= $(ANDROID_BUILD_TOOLS)
ifeq ($(strip $(BT)),)
BT := $(shell if [ -n "$(SDK)" ]; then ls -d $(SDK)/build-tools/*/ 2>/dev/null | sort | tail -1; fi)
endif
BT := $(patsubst %/,%,$(strip $(BT)))
ifndef ANDROID_JAR
ANDROID_JAR := $(wildcard $(SDK)/platforms/android-34/android.jar)
ifeq ($(ANDROID_JAR),)
ANDROID_JAR := $(shell if [ -n "$(SDK)" ]; then ls $(SDK)/platforms/android-*/android.jar 2>/dev/null | sort | tail -1; fi)
endif
endif
JAVAC ?= javac
KEYSTORE := debug.keystore

JAVA_SRC := $(wildcard $(SRC)/*.java)

.PHONY: all apk clean check-sdk

all: apk

check-sdk:
	@if [ ! -f "$(ANDROID_JAR)" ] || [ ! -x "$(BT)/aapt" ]; then \
	  echo "SDK tools not found. nix develop / nix build, or set ANDROID_SDK_ROOT."; \
	  echo "  SDK=$(SDK)"; echo "  JAR=$(ANDROID_JAR)"; echo "  BT=$(BT)"; \
	  exit 1; fi
	@echo "SDK         $(SDK)"
	@echo "JAR         $(ANDROID_JAR)"
	@echo "build-tools $(BT)"

$(OUT)/res.apk $(GEN)/io/github/kekeqwq/nanacenter/R.java: AndroidManifest.xml $(wildcard res/mipmap-*/*) $(wildcard res/drawable/*) | check-sdk
	mkdir -p $(GEN) $(OUT)
	$(BT)/aapt package -f -m -J $(GEN) -M AndroidManifest.xml -S res \
	  -I $(ANDROID_JAR) -F $(OUT)/res.apk

$(OBJ)/.compiled: $(JAVA_SRC) $(GEN)/io/github/kekeqwq/nanacenter/R.java | check-sdk
	rm -rf $(OBJ)
	mkdir -p $(OBJ)
	$(JAVAC) -encoding UTF-8 -source 1.8 -target 1.8 -g:none -Xlint:-options \
	  -bootclasspath $(ANDROID_JAR) \
	  -classpath $(ANDROID_JAR) \
	  -d $(OBJ) $(JAVA_SRC) $(GEN)/io/github/kekeqwq/nanacenter/R.java
	touch $@

$(OUT)/classes.dex: $(OBJ)/.compiled
	mkdir -p $(OUT)
	find $(OBJ) -name '*.class' > $(OUT)/classes.list
	$(BT)/d8 --release --min-api 21 --lib $(ANDROID_JAR) --output $(OUT) $$(cat $(OUT)/classes.list)

$(OUT)/unsigned.apk: $(OUT)/res.apk $(OUT)/classes.dex
	cp $(OUT)/res.apk $@
	(cd $(OUT) && $(BT)/aapt add unsigned.apk classes.dex)

$(KEYSTORE):
	keytool -genkeypair -keystore $@ -storepass android -alias androiddebugkey \
	  -keypass android -dname "CN=NanaCenter,O=kekeqwq,C=US" \
	  -keyalg RSA -keysize 2048 -validity 10000

$(APK): $(OUT)/unsigned.apk $(KEYSTORE)
	$(BT)/zipalign -f 4 $(OUT)/unsigned.apk $(OUT)/aligned.apk
	$(BT)/apksigner sign --ks $(KEYSTORE) --ks-pass pass:android \
	  --key-pass pass:android --out $@ $(OUT)/aligned.apk
	@ls -l $@
	@echo "APK -> $@"

apk: $(APK)

clean:
	rm -rf $(OUT)
