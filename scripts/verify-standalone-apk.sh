#!/bin/sh
# Verify a signed, model-inclusive GitHub release APK. No signing secrets required.
set -eu

root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
: "${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}"
: "${1:?Usage: verify-standalone-apk.sh PATH_TO_APK}"
asset_tools=${ANDROID_BUILD_TOOLS:-"$ANDROID_HOME/build-tools/36.0.0"}
apk=$1

"$asset_tools/apksigner" verify --verbose --print-certs "$apk"
"$asset_tools/zipalign" -c -P 16 4 "$apk"
badging=$("$asset_tools/aapt" dump badging "$apk")
printf '%s\n' "$badging" | grep '^package: '
printf '%s\n' "$badging" | grep -qx "native-code: 'arm64-v8a'"
if printf '%s\n' "$badging" | grep -q '^application-debuggable'; then
    echo 'Refusing a debuggable APK' >&2
    exit 1
fi
permissions=$("$asset_tools/aapt" dump permissions "$apk")
printf '%s\n' "$permissions" | grep -q "uses-permission: name='android.permission.RECORD_AUDIO'"
if printf '%s\n' "$permissions" | grep -q 'android.permission.INTERNET'; then
    echo 'Unexpected INTERNET permission' >&2
    exit 1
fi

python3 - "$apk" "$root" <<'PY'
import hashlib
from pathlib import Path
import re
import sys
import zipfile

apk, root = Path(sys.argv[1]), Path(sys.argv[2])
descriptor = (root / 'app/src/main/java/com/fcitx5sensevoice/XAsrEngine.kt').read_text(encoding='utf-8')
directory = re.search(r'directory = "([^"]+)"', descriptor)[1]
models = {f'assets/{directory}/{name}': digest for name, digest in re.findall(r'"([^"\n]+)" to "([0-9a-f]{64})"', descriptor)}
if set(p.rsplit('/', 1)[1] for p in models) != {'encoder.int8.onnx', 'decoder.onnx', 'joiner.int8.onnx', 'tokens.txt', 'bpe.vocab'}:
    raise SystemExit('Unexpected X-ASR descriptor')
with zipfile.ZipFile(apk) as archive:
    paths = set(archive.namelist())
    if {p for p in paths if p.startswith('assets/models/') and not p.endswith('/')} != set(models):
        raise SystemExit('Missing or unexpected ASR assets')
    for path, expected in models.items():
        with archive.open(path) as source:
            sha = hashlib.sha256()
            for block in iter(lambda: source.read(1024 * 1024), b''):
                sha.update(block)
        if sha.hexdigest() != expected:
            raise SystemExit(f'Unexpected model checksum: {path}')
    legal = {'apache_2_0.txt', 'model_attribution.txt', 'onnxruntime_third_party_notices.txt',
             'privacy_policy.txt', 'third_party_notices.txt'}
    if not {f'assets/legal/{p}' for p in legal} <= paths:
        raise SystemExit('Missing bundled legal notices')
print('Verified five model assets, legal notices, signing, ABI, alignment and offline permissions.')
PY
