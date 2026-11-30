# Release checklist

Source publication and APK publication have different legal and operational gates.

## GitHub source repository

- [x] Original source is licensed under Apache-2.0.
- [x] `NOTICE`, third-party notices, privacy, security, and contribution guidance are present.
- [x] Models, tokens, APKs, signing files, local paths, and build output are ignored.
- [x] Model files are pinned by URL, version, and SHA-256; sherpa-onnx is resolved from JitPack at `v1.13.8`.
- [x] CI builds and tests but does not upload APK artifacts.
- [x] Initialize Git, inspect the exact staged file list, and scan it for secrets and machine-specific paths.
- [ ] Create the GitHub repository, enable private vulnerability reporting, and configure default-branch protection.

## Build a signed standalone GitHub APK

Prepare the model assets as described in the README. Keep the GitHub APK signing key and its password in protected storage outside the checkout; for updates use the same key. Keep an encrypted backup under the repository owner's control. A different signer breaks in-place Android upgrades and Play may use its own signing key.

```sh
export ANDROID_HOME=/path/to/Android/Sdk
export VOICE_IME_SIGNING_PROPERTIES=/private/path/github-release.properties
./gradlew --no-configuration-cache -PstandaloneApk=true :app:assembleRelease
./scripts/verify-standalone-apk.sh app/build/outputs/apk/release/app-release.apk
```

`keystore.properties.example` documents the property names; use an absolute `storeFile` for an external key. Verify the certificate SHA-256 against the previous GitHub release before publishing an update. Never upload the key or properties. Do not upload a debug, unsigned, emulator, or Play asset-pack APK to GitHub Releases. The default Gradle configuration retains Play's install-time asset-pack layout for AAB distribution.

## Public release checks

Confirm the package and smoke-test the standalone path before publishing. Keep any untested production scenarios explicit in release notes; the full device matrix is a store-release gate.

- [x] Record Apache-2.0 for the exact X-ASR 480 ms INT8 model from its source model card and preserve attribution in the package.
- [x] Freeze and include the applicable model license, source/author attribution, and required model name in the APK and release materials.
- [x] Bundle Apache-2.0, X-ASR and sherpa-onnx attribution, ONNX Runtime's MIT license, and the pinned ONNX Runtime 1.28.2 `ThirdPartyNotices.txt`.
- [x] Reconfirm that every visual asset is original or has a documented redistributable source; retain the non-affiliation/trademark notice.
- [x] Choose a stable application ID and versioning policy before the first public installable release.
- [x] Store the GitHub signing credentials outside Git; the repository owner is responsible for encrypted backup and future updates.
- [ ] Run the full Gradle validation and the manual matrix in [`manual-test.md`](manual-test.md), including airplane mode, focus loss, gesture cancellation, and long-press deletion.
- [ ] Inspect the final signed package: only intended permissions, `arm64-v8a` libraries, notices, model hashes, and no debug data.
- [ ] Publish SHA-256 checksums and release notes when authorized; retain a rollback copy of the signing and source revision metadata.

The `0.2.0` and `0.2.1` debug APKs were local test artifacts. The GitHub signing key is different. The following are historical original-project Play tracking items; this GitHub release does not update Play:
- [x] Upload version code `1` to Google Play Internal testing.
- [ ] Upload version code `2` to Google Play Closed testing (Alpha).
- [x] Record Alpha tester links:
  - Web: https://play.google.com/apps/testing/com.fcitx5sensevoice
  - Android: https://play.google.com/store/apps/details?id=com.fcitx5sensevoice

The repository can be made public before the APK gate is complete because ignored third-party binaries are not part of the source distribution.
