#!/bin/sh
# Build PRoot 5.5.0 (arm64, bionic PIE) + static loader for the
# Opus IDE Console Linux, and install them as jniLibs executables:
#
#   app/src/main/jniLibs/arm64-v8a/libproot.so
#   app/src/main/jniLibs/arm64-v8a/libproot-loader.so
#
# They are executables, not JNI libraries: the .so name is what
# makes Android extract them to nativeLibraryDir (the manifest
# already has extractNativeLibs=true), where W^X still allows
# exec.  The app must run libproot.so with
# PROOT_LOADER=<nativeLibraryDir>/libproot-loader.so so PRoot does
# not try to extract its embedded loader into filesDir.
#
# Proven on-device (Termux, clang 21.1.8, aarch64).  For a cross
# build set CC/AR/STRIP/OBJCOPY/OBJDUMP to the NDK tools, eg.
#   CC=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android26-clang \
#   AR=llvm-ar STRIP=llvm-strip OBJCOPY=llvm-objcopy OBJDUMP=llvm-objdump \
#   sh native/proot/build.sh
# The loader link needs lld (patch 0001 uses --image-base).
#
# Sources are pinned and sha256-checked.  See README.md for the
# license / corresponding-source offer.
set -eu

PROOT_VERSION=5.5.0
PROOT_URL=https://github.com/proot-me/proot/archive/refs/tags/v$PROOT_VERSION.tar.gz
PROOT_SHA256=287cfb27f58e100b0153006cb352268225bb9ad9d41d9b52ed56d01a22c13e6f
TALLOC_VERSION=2.4.2
TALLOC_URL=https://www.samba.org/ftp/talloc/talloc-$TALLOC_VERSION.tar.gz
TALLOC_SHA256=85ecf9e465e20f98f9950a52e9a411e14320bc555fa257d87697b7e7a9b1d8a6

DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
IDE=$(dirname "$(dirname "$DIR")")
WORK=${PROOT_BUILD_DIR:-$DIR/.build}
OUT=${1:-$IDE/app/src/main/jniLibs/arm64-v8a}
CC=${CC:-clang}
AR=${AR:-llvm-ar}
STRIP=${STRIP:-llvm-strip}
JOBS=${JOBS:-$(nproc 2>/dev/null || echo 4)}

mkdir -p "$WORK" "$OUT"
cd "$WORK"

fetch() { # url file sha256
    if [ ! -f "$2" ]; then
        echo "[proot] downloading $1"
        curl -fL -o "$2.tmp" "$1"
        mv "$2.tmp" "$2"
    fi
    echo "$3  $2" | sha256sum -c -
}
fetch "$PROOT_URL" "proot-$PROOT_VERSION.tar.gz" "$PROOT_SHA256"
fetch "$TALLOC_URL" "talloc-$TALLOC_VERSION.tar.gz" "$TALLOC_SHA256"

rm -rf "proot-$PROOT_VERSION" "talloc-$TALLOC_VERSION"
tar xzf "proot-$PROOT_VERSION.tar.gz"
tar xzf "talloc-$TALLOC_VERSION.tar.gz"

echo "[proot] applying Opus/Android patches"
for p in "$DIR"/patches/*.patch; do
    echo "  $p"
    patch -d "proot-$PROOT_VERSION" -p1 < "$p"
done

# talloc, static: the Termux/NDK package only ships a shared
# libtalloc.so, which would not exist inside the APK.  talloc.c
# compiles standalone against lib/replace/replace.h with the
# hand-written config in ../talloc-config.h (bionic feature set).
echo "[proot] building static talloc $TALLOC_VERSION"
TALLOC_DIR=$WORK/talloc-$TALLOC_VERSION
mkdir -p "$TALLOC_DIR/build-static"
cp "$DIR/talloc-config.h" "$TALLOC_DIR/build-static/config.h"
$CC -O2 -fPIC -D__STDC_WANT_LIB_EXT1__=1 \
    -I"$TALLOC_DIR/build-static" -I"$TALLOC_DIR/lib/replace" \
    -I"$TALLOC_DIR" \
    -c "$TALLOC_DIR/talloc.c" -o "$TALLOC_DIR/build-static/talloc.o"
$AR rcs "$TALLOC_DIR/build-static/libtalloc.a" \
    "$TALLOC_DIR/build-static/talloc.o"

# The upstream makefile insists on finding talloc via pkg-config
# even though we link the static archive by path; give it a .pc
# that points at the tree above.
mkdir -p "$WORK/pkgconfig"
cat > "$WORK/pkgconfig/talloc.pc" <<EOF
prefix=$TALLOC_DIR
libdir=$TALLOC_DIR/build-static
includedir=$TALLOC_DIR
Name: talloc
Description: hierarchical pool based memory system
Version: $TALLOC_VERSION
Libs: -L\${libdir} -ltalloc
Cflags: -I\${includedir}
EOF
PKG_CONFIG_PATH=$WORK/pkgconfig${PKG_CONFIG_PATH:+:$PKG_CONFIG_PATH}
export PKG_CONFIG_PATH

echo "[proot] building PRoot $PROOT_VERSION with $CC"
make -C "proot-$PROOT_VERSION/src" -j"$JOBS" \
    CC="$CC" WITHOUT_PYTHON=1 \
    CFLAGS="-O2 -Wall -I$TALLOC_DIR" \
    LDFLAGS="-Wl,-z,noexecstack $TALLOC_DIR/build-static/libtalloc.a" \
    ${OBJCOPY:+OBJCOPY="$OBJCOPY"} ${OBJDUMP:+OBJDUMP="$OBJDUMP"}

cp "proot-$PROOT_VERSION/src/proot" "$OUT/libproot.so"
cp "proot-$PROOT_VERSION/src/loader/loader" "$OUT/libproot-loader.so"
$STRIP "$OUT/libproot.so" "$OUT/libproot-loader.so"
chmod 755 "$OUT/libproot.so" "$OUT/libproot-loader.so"

echo "[proot] installed:"
ls -l "$OUT/libproot.so" "$OUT/libproot-loader.so"
sha256sum "$OUT/libproot.so" "$OUT/libproot-loader.so"
if command -v readelf >/dev/null 2>&1; then
    readelf -d "$OUT/libproot.so" | grep NEEDED || true
    readelf -lW "$OUT/libproot-loader.so" | grep LOAD || true
fi
