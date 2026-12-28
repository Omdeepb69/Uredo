#!/bin/bash
# Build Uredo from nothing.   build.sh [aarch64|x86_64] [--debug]
#
# Needs: the Rust in toolchain/RUST_VERSION with the <arch>-linux-android target, Java 21, the Android SDK
# (platform 36, build-tools; an NDK helps), Python 3.11, xz, ar, readelf. The first run downloads about
# 170 MB of packages and crates; after that everything is cached in build/.
set -euo pipefail
cd "$(dirname "$0")"; A=${1:-aarch64}; K=release; [ "${2:-}" = --debug ] && K=debug
D=$PWD/build/debs-$A; S=$PWD/build/stage-$A; B=$PWD/build/stubs; H=$PWD/build/shelf; mkdir -p build dist "$B"
export ANDROID_HOME=${ANDROID_HOME:-$HOME/Android/Sdk}

V=$(cat toolchain/RUST_VERSION); [[ "$(rustc -V)" == "rustc $V "* ]] || { echo "This needs Rust $V, and rustc here is $(rustc -V)"; exit 1; }

step() { printf '\n== %s\n' "$*"; }

if [ ! -f "$S/sysroot.tar.xz" ]; then
  step "Rust for $A, built for Android by Termux"; python3 toolchain/fetch.py $A "$D"
  python3 toolchain/stage.py $A "$D" "$S"
  step "The shelf: crates that work offline"; [ -d "$H" ] || bash toolchain/shelf.sh "$H"
  tar -cf - -C "$S/sysroot" . -C "$(dirname "$H")" --transform 's#^shelf#./shelf#' shelf | xz -T3 -6 > "$S/sysroot.part"
  mv "$S/sysroot.part" "$S/sysroot.tar.xz"
fi

# The linker only needs the names that bionic exports. Any copy of the three libraries will do.
N=$(ls -d "$ANDROID_HOME"/ndk/*/toolchains/llvm/prebuilt/*/sysroot/usr/lib/$A-linux-android/29 2>/dev/null | tail -1 || true)
for l in libc libm libdl; do [ -f "$B/$l.real.so" ] || [ -z "$N" ] || cp "$N/$l.so" "$B/$l.real.so"; [ -f "$B/$l.real.so" ] || { echo "Install an NDK, or copy $l.so into $B/$l.real.so first:  adb pull /system/lib64/$l.so $B/$l.real.so"; exit 1; }; done
step "The lens, the exec shim and the profiler"; bash toolchain/cross.sh $A "$S" "$B"

step "The course: every claim in it is checked with rustc"
(cd lens && cargo build -q --release); python3 course/compile.py

step "The app"; ./gradlew --console=plain -q :app:testDebugUnitTest :app:assemble${K^}
python3 toolchain/pack.py $A "$S" app/build/outputs/apk/$K/app-$K.apk dist/uredo-${A/aarch64/arm64}$([ $K = debug ] && echo -debug || true).apk
