#!/bin/sh
set -eu

root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
legal_dir="$root/app/src/main/assets/legal"
onnx_notices="$legal_dir/onnxruntime_third_party_notices.txt"
onnx_url="https://cdn.jsdelivr.net/gh/microsoft/onnxruntime@v1.28.2/ThirdPartyNotices.txt"
onnx_sha256=0e07b95f3a8d6230037707c5c4a2b554d12c4cb67369669ac255635528ffcee2
mkdir -p "$legal_dir"

sha256() {
    shasum -a 256 "$1" | awk '{print $1}'
}

download_if_missing() {
    url=$1
    destination=$2
    if [ -f "$destination" ]; then
        return
    fi
    partial="$destination.part"
    curl --fail --location --retry 3 --output "$partial" "$url"
    mv "$partial" "$destination"
}

download_if_missing "$onnx_url" "$onnx_notices"

if [ "$(sha256 "$onnx_notices")" != "$onnx_sha256" ]; then
    printf 'ONNX Runtime ThirdPartyNotices.txt checksum mismatch\n' >&2
    exit 1
fi

printf '%s\n' "Prepared legal assets in $legal_dir"
