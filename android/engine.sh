#!/bin/sh
# Builds the Rust engine for Android. Needs ANDROID_NDK_HOME.
set -e
cd "$(dirname "$0")/native"
bin=$(ls -d "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin)
build() { # Rust's name, Android's name, compiler prefix
  upper=$(echo "$1" | tr a-z- A-Z_)
  env "CARGO_TARGET_${upper}_LINKER=$bin/$3-clang" cargo build -q --release --target "$1"
  mkdir -p "../app/src/main/jniLibs/$2"
  cp "target/$1/release/liblull.so" "../app/src/main/jniLibs/$2/"
}
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
build aarch64-linux-android arm64-v8a aarch64-linux-android26
build armv7-linux-androideabi armeabi-v7a armv7a-linux-androideabi26
build x86_64-linux-android x86_64 x86_64-linux-android26
