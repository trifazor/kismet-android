{
  description = "kismet - tasks, reminders and calendar in one Android app";
  inputs.nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";
  outputs = { nixpkgs, ... }:
    let
      system = "x86_64-linux";
      pkgs = import nixpkgs {
        inherit system;
        config = { allowUnfree = true; android_sdk.accept_license = true; };
      };
      jdk = pkgs.jdk21;
      buildTools = "37.0.0";
      sdk = emulator: (pkgs.androidenv.composeAndroidPackages {
        platformVersions = [ "37.2" ] ++ pkgs.lib.optional emulator "36";
        buildToolsVersions = [ buildTools ];
        includeEmulator = emulator;
        includeSystemImages = emulator;
        systemImageTypes = [ "google_apis" ];
        abiVersions = [ "x86_64" ];
      }).androidsdk;
      shell = emulator:
        let home = "${sdk emulator}/libexec/android-sdk";
        in pkgs.mkShell {
          packages = [ jdk (sdk emulator) pkgs.android-tools pkgs.just ];
          JAVA_HOME = jdk.home;
          ANDROID_HOME = home;
          ANDROID_SDK_ROOT = home;
          # Google's prebuilt aapt2 does not run on NixOS, so use the patched one.
          shellHook = ''
            export GRADLE_OPTS="-Dorg.gradle.project.android.aapt2FromMavenOverride=${home}/build-tools/${buildTools}/aapt2 ''${GRADLE_OPTS:-}"
          '';
        };
    in {
      devShells.${system} = {
        default = shell false;
        emulator = shell true;
      };
    };
}
