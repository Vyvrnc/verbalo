#!/usr/bin/env bash
# Builds libtinyasr.a (arm64 Android) + tinyasr.h into $1, from a pinned commit. Runs on the
# host; needs git and Docker. A finished build is reused.
#
# tinyasr (github.com/dkaraush/tinyasr, Apache 2.0) is pure Rust without dependencies, so the
# build itself runs offline; only the source and the Rust Android target are downloaded.
set -euo pipefail
DEST="${1:?output directory}"
COMMIT=caecfc07cc1ebc5cc13337642ae7641c56455a6d
RUST_IMAGE=rust@sha256:80ef3a39857119e38e07dec5b547e64e0834a0454a94786fd3b4addf82d18f97   # 1.101.0

if [[ -f "$DEST/.complete-$COMMIT" ]]; then exit 0; fi
to_host() { if command -v cygpath >/dev/null 2>&1; then cygpath -m "$1"; else echo "$1"; fi; }
echo ">> building libtinyasr.a ($COMMIT)"
rm -rf "$DEST.tmp" && mkdir -p "$DEST.tmp/src"
# The commit id covers the content. Blobs are fetched on demand, so the models stay out.
git -C "$DEST.tmp/src" init -q
git -C "$DEST.tmp/src" config core.autocrlf false
git -C "$DEST.tmp/src" remote add origin https://github.com/dkaraush/tinyasr
git -C "$DEST.tmp/src" sparse-checkout set src include   # plus the files in the root
git -C "$DEST.tmp/src" fetch -q --depth 1 --filter=blob:none origin "$COMMIT"
git -C "$DEST.tmp/src" checkout -q FETCH_HEAD
MSYS_NO_PATHCONV=1 docker run --rm -v "$(to_host "$DEST.tmp"):/out" "$RUST_IMAGE" bash -c '
    set -euo pipefail
    rustup target add aarch64-linux-android
    cp -r /out/src /build && cd /build
    cargo rustc --release --offline --lib --features c-api --target aarch64-linux-android --crate-type staticlib
    cp target/aarch64-linux-android/release/libtinyasr.a include/tinyasr.h /out/'
rm -rf "$DEST.tmp/src" "$DEST" && mv "$DEST.tmp" "$DEST" && touch "$DEST/.complete-$COMMIT"
