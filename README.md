# Offline Voice IME for Android

[中文](README.zh-CN.md) · [Rebuild plan and evidence](REBUILD.md)

An independent speech-only Android IME for the **unmodified Fcitx5 for Android** voice button. It does not replace your keyboard. A bundled sherpa-onnx X-ASR 480 ms INT8 model recognizes Mandarin and English, including mixed speech, without a network connection.

Download the signed, standalone `OfflineVoiceIME-*-arm64.apk` from [GitHub Releases](https://github.com/kamjin3086/andriod-voice-ime/releases/latest). The APK works on Android 9+ with arm64 and does not require Google Play. Debug or other builds with a different signing key cannot be upgraded in place; removing the old app clears its settings. There is no need to remove Fcitx5.

## Use

- On Android 9+ arm64, install the APK. Enable **Offline Voice IME** in system keyboard settings and grant microphone permission in its settings. Keep Fcitx5 as your typing keyboard.
- In Fcitx5's Virtual Keyboard settings, enable **Show voice input button** and select the new IME as **Preferred voice input**.
- Tap Fcitx5's mic, wait for **Listening**, then speak. The voice panel previews text without changing the editor. Pause or tap Stop to insert the result once. Android is then asked to return to the previous IME. The panel's Back button also offers the system picker if there is no previous IME.
- Optional hotwords are one phrase per line and stay on your device. They bias decoding, not text replacement. Empty speech or a failed insertion stays in the panel for retry.
- **Model residency** defaults to Resident: after the voice panel closes the recognizer stays loaded and is not released on its own, so the next recording is ready at once. Pick a timed option (as short as releasing the moment the panel closes) to give the memory back when you stop using the panel; the next opening reloads the model. The change applies immediately, without restarting anything.

## Build a sideloadable test APK

Use JDK 25, Android SDK 36 and Python 3. `ANDROID_HOME` should point to the SDK.

```sh
python3 -m venv .venv
.venv/bin/pip install sentencepiece==0.2.1
PYTHON="$PWD/.venv/bin/python" ./scripts/prepare-local-asr.sh
./scripts/prepare-legal-assets.sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

The debug APK contains the model and is signed with the local debug key. Android will reject an in-place update over a different signing key; uninstalling an older build clears its settings. An x86_64 emulator build is opt-in with `-PvoiceImeAbi=x86_64` and is not the arm64 deliverable. If upgrading a checkout with old model assets, move them out of the asset tree as directed by the preparation script.

[Reference behavior](SPEC.md) · [Architecture](docs/architecture.md) · [Test checklist](docs/manual-test.md) · [Third-party notices](THIRD_PARTY_NOTICES.md) · [Privacy](PRIVACY.md)
