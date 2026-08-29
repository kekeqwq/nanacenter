# SPDX-License-Identifier: GPL-3.0-or-later
{
  description = "NanaCenter — tiny e-ink control center";

  inputs.nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable-small";

  outputs = { self, nixpkgs }:
    let
      system = "x86_64-linux";
      pkgs = import nixpkgs {
        inherit system;
        config = {
          allowUnfree = true;
          android_sdk.accept_license = true;
        };
      };
      android = pkgs.androidenv.composeAndroidPackages {
        buildToolsVersions = [ "34.0.0" ];
        platformVersions = [ "34" ];
        includeEmulator = false;
        includeNDK = false;
        includeCmake = false;
        includeSources = false;
        includeSystemImages = false;
      };
      sdk = "${android.androidsdk}/libexec/android-sdk";
      buildTools = "${sdk}/build-tools/34.0.0";
      androidJar = "${sdk}/platforms/android-34/android.jar";
      nanacenter = pkgs.stdenvNoCC.mkDerivation {
        pname = "nanacenter";
        version = "3.11";
        src = pkgs.lib.cleanSourceWith {
          src = ./.;
          filter = path: type:
            let b = baseNameOf path;
            in b != "build"
            && b != "result"
            && b != ".git"
            && b != "native"
            && !(pkgs.lib.hasSuffix ".keystore" b)
            && !(pkgs.lib.hasSuffix ".apk" b)
            && !(pkgs.lib.hasSuffix ".idsig" b);
        };
        nativeBuildInputs = [
          pkgs.jdk17
          pkgs.gnumake
          pkgs.findutils
        ];
        ANDROID_HOME = sdk;
        ANDROID_SDK_ROOT = sdk;
        ANDROID_BUILD_TOOLS = buildTools;
        ANDROID_JAR = androidJar;
        dontConfigure = true;
        dontPatchELF = true;
        dontStrip = true;
        dontUpdateAutotoolsGnuConfigScripts = true;
        buildPhase = ''
          runHook preBuild
          export PATH="${buildTools}:$PATH"
          export LD_LIBRARY_PATH="${buildTools}/lib64''${LD_LIBRARY_PATH:+:}$LD_LIBRARY_PATH"
          make apk
          runHook postBuild
        '';
        installPhase = ''
          mkdir -p $out
          cp build/NanaCenter.apk $out/NanaCenter.apk
        '';
        meta = {
          description = "uid-0 e-ink control center for Android 11, grabs KEY_F1";
          license = pkgs.lib.licenses.gpl3Plus;
          platforms = [ system ];
        };
      };
    in {
      packages.${system} = {
        inherit nanacenter;
        default = nanacenter;
      };
      devShells.${system} = {
        default = pkgs.mkShell {
          packages = [
            pkgs.jdk17
            pkgs.gnumake
            pkgs.findutils
            pkgs.android-tools
            android.androidsdk
          ];
          ANDROID_HOME = sdk;
          ANDROID_SDK_ROOT = sdk;
          ANDROID_BUILD_TOOLS = buildTools;
          ANDROID_JAR = androidJar;
          shellHook = ''
            export PATH="${buildTools}:$PATH"
            export LD_LIBRARY_PATH="${buildTools}/lib64''${LD_LIBRARY_PATH:+:}$LD_LIBRARY_PATH"
            echo "NanaCenter 3.11  GPL-3.0-or-later"
            echo "  make apk       -> build/NanaCenter.apk"
            echo "  nix build      -> result/NanaCenter.apk"
          '';
        };
      };
    };
}
