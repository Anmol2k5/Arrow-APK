#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
pin=c2e03f26442ab2e4b9e14c3919a85eede2f86d84
src=${1:-$(mktemp -d)}
if [[ -z ${1:-} ]]; then
  git -C "$src" init -q
  git -C "$src" fetch --depth=1 --filter=blob:none https://github.com/dkaraush/tinyasr.git "$pin"
  git -C "$src" sparse-checkout set src include
  git -C "$src" checkout --detach FETCH_HEAD
fi
[[ $(git -C "$src" rev-parse HEAD) == "$pin" ]]
git -C "$src" diff --exit-code HEAD -- src include Cargo.toml
ndk=${ANDROID_NDK_HOME:-$ANDROID_HOME/ndk/27.1.12297006}
target=aarch64-linux-android
cargo build --manifest-path "$src/Cargo.toml" --offline --release --features c-api --target "$target"
out=../../mobile/modules/arrow-phone-guide/android/src/main/jniLibs/arm64-v8a
mkdir -p "$out"
"$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/${target}26-clang" -O2 -shared -fPIC -I"$src/include" bridge.c \
  "$src/target/$target/release/libtinyasr.a" -Wl,--exclude-libs,ALL,-z,max-page-size=16384,-z,defs,-soname,libarrow_asr.so \
  -lm -ldl -llog -s -o "$out/libarrow_asr.so"
