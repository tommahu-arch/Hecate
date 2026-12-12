#!/usr/bin/env bash
# Builds the native AES and Argon2 libraries for this PC, so that unit tests run
# the same C code as the device. Usage: build-host-crypto.sh <output directory>
set -euo pipefail
out=$1
jni=$(cd "$(dirname "$0")/../crypto/src/main/jni" && pwd)
java_home=${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}
flags=(-shared -fPIC -O2 -w -I"$java_home/include" -I"$java_home/include/linux")
mkdir -p "$out"

cc "${flags[@]}" -DUSE_SHA256 -I"$jni/aes/aes" -I"$jni/aes/sha" -o "$out/libaes.so" \
    "$jni"/aes/aes_jni.c "$jni"/aes/aes/{aescrypt,aeskey,aes_modes,aestab}.c \
    "$jni"/aes/sha/{hmac,sha1,sha2}.c

cc "${flags[@]}" -pthread -I"$jni/argon2/include" -I"$jni/argon2/src" -o "$out/libargon2.so" \
    "$jni"/argon2/src/{argon2,core,encoding,ref,thread}.c "$jni"/argon2/src/blake2/blake2b.c \
    "$jni"/argon2/argon2_jni.c
