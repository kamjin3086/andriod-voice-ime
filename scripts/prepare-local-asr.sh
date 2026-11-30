#!/bin/sh
set -eu

root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
name=sherpa-onnx-x-asr-480ms-streaming-zipformer-transducer-zh-en-punct-int8-2026-06-05
cache="$root/local-deps/downloads"
archive="$cache/$name.tar.bz2"
asset_root="$root/sensevoice_models/src/main/assets/models"
target="$asset_root/xasr-480ms-2026-06-05"
url="https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/$name.tar.bz2"
archive_sha256=fa5f63d618e5a01526e275a358bb7772e403f84808a4769fba52cffd8160bf74

verify() {
    actual=$(shasum -a 256 "$2" | awk '{print $1}')
    if [ "$actual" != "$1" ]; then
        printf 'SHA-256 mismatch: %s\n' "$2" >&2
        exit 1
    fi
}

mkdir -p "$cache" "$asset_root"
if [ ! -f "$archive" ]; then
    curl --fail --location --retry 3 --output "$archive.part" "$url"
    verify "$archive_sha256" "$archive.part"
    mv "$archive.part" "$archive"
else
    verify "$archive_sha256" "$archive"
fi

workdir=$(mktemp -d "$cache/xasr.XXXXXXXX")
trap 'rm -rf "$workdir"' EXIT
# Only package inference files, not upstream test recordings or Python code.
tar -xjf "$archive" -C "$workdir" \
    "$name/encoder.int8.onnx" "$name/decoder.onnx" "$name/joiner.int8.onnx" "$name/tokens.txt" "$name/bpe.model"
source="$workdir/$name"
verify 908596dcc137a73b95be908ca55e88caa1b3dbbe8027c171615f4b0609c5eb1e "$source/encoder.int8.onnx"
verify a1cbc9eac2d5e3fb6617a218c67ad6daaa7f4e0fd225f08b2c22ab0413c8c257 "$source/decoder.onnx"
verify aedb7fa697b2ab43f20499826fff7c997eea7d67db77be97769aeeeb726e63b3 "$source/joiner.int8.onnx"
verify b818a60878b9aae978cbb8ad594acbd403d76d1af2e31ef4197c84e2dbdba27c "$source/tokens.txt"
verify f87a38025a5fdd1e4e9591f6a44bb81295097ce0b80df6f4ab9f44e52c64ca5f "$source/bpe.model"
"${PYTHON:-python3}" "$root/scripts/export-xasr-vocab.py" "$source/bpe.model" "$source/bpe.vocab"
verify 4bd5e99eff7234648615bf1403906745a5d5699e486bd07c495c149e77c1cac0 "$source/bpe.vocab"

# Avoid accidentally bundling old local assets when upgrading the reference checkout.
for legacy in "$asset_root/sensevoice" "$root/app/src/main/assets/models/sensevoice"; do
    if [ -e "$legacy" ]; then
        printf 'Move legacy model out of the asset tree: %s\n' "$legacy" >&2
        exit 1
    fi
done
mkdir -p "$target"
cp "$source/encoder.int8.onnx" "$source/decoder.onnx" "$source/joiner.int8.onnx" \
    "$source/tokens.txt" "$source/bpe.vocab" "$target/"
# Older local rebuilds packed the incompatible protobuf; sherpa needs the text export.
rm -f "$target/bpe.model"
printf 'Prepared pinned X-ASR assets in %s\n' "$target"
