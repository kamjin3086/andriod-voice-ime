# Android verification checklist

## Phone acceptance (arm64, Android 9+)

Use a test device and a non-sensitive multiline text app. Note the OS build, phone model, APK SHA-256, Fcitx5 version, and warm/cold state. Enable and grant permissions from Settings. In **unmodified** Fcitx5 enable its voice button and select **Offline Voice IME**. When applicable, run in airplane mode.

| Scenario | Required result |
|---|---|
| Cold process, then warm repeat | Tap Fcitx5 voice once. Loading is shown until ready; capture starts automatically. Speak after Listening appears. |
| Mixed statement (`请用 Android Studio 打开这个工程`) | Preview evolves in the panel, editor is unchanged until stop, then a single final insertion appears and Fcitx5 resumes. Check punctuation and English casing as well as words. |
| Pause and Stop | Short mid-sentence pause does not close; silence past the configured endpoint closes. Stop flushes short utterances, including the last word. |
| Cancel / stale editor | During audio, and again immediately after Stop, hit Back, hide the panel, switch apps or move to another field. No late text appears in either field. |
| Password / missing mic permission | Fcitx5 hides voice in password editors; switching directly must not capture. Missing permission must not start a recording or switch repeatedly. |
| Silence / grant / retry | Silence reaches an empty-result hint with no editor write; grant microphone permission from app settings, then retry. |
| Previous IME unavailable | A successful insertion is not repeated. Manual Back shows the system picker if Android history cannot switch. |
| Repeatability | Try 20 consecutive sessions with and without hotwords. Observe errors, crashes or substantial PSS growth. |
| Model residency | With the default Resident option, hide the panel, wait a few minutes, reopen: `MODEL_READY reused=true` with no reload and no new PSS climb. Switch to a shorter tier in Settings (effective without restarting), hide the panel past the window, then reopen: the panel shows loading and `dumpsys meminfo` shows the memory returned. Verify the same with the panel closed while the setting is changed from the app's Settings screen. |

For latency, time switch→Listening, utterance start→first visible partial, stop/last voiced frame→editor insertion and insertion→keyboard return. Use the same prerecorded fixtures/reading procedure for baseline and rebuild; mark warm/cold, collect logs with `adb logcat -s FCITX5-SENSEVOICE`, and use `adb shell dumpsys meminfo com.fcitx5sensevoice` for PSS. Do not log contents or record private dictation. Logs include `ASR_FIRST_PARTIAL`, `COMMIT_SUCCESS` and `IME_SWITCH_BACK`.

## Native replay smoke test (emulator or test phone)

Requires pinned assets and a local APK build; see README. On an x86_64 emulator use `-PvoiceImeAbi=x86_64`. Select the intended device explicitly if ADB has multiple targets. The test uses an eSpeak-generated fixture, not the host microphone.

```sh
python3 scripts/generate-asr-smoke-corpus.py /tmp/voice-fixtures
./gradlew -PvoiceImeAbi=x86_64 :app:assembleDebug :app:assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
ffmpeg -v error -i /tmp/voice-fixtures/case-0.wav -f s16le - | \
  adb shell -T 'run-as com.fcitx5sensevoice sh -c "mkdir -p cache && cat > cache/voice-smoke.pcm"'
adb shell am instrument -w -e class com.fcitx5sensevoice.XAsrNativeTest \
  com.fcitx5sensevoice.test/androidx.test.runner.AndroidJUnitRunner
adb shell run-as com.fcitx5sensevoice rm -f cache/voice-smoke.pcm
```

This covers Android model install, JNI initialization, partial, final and endpoint with/without hotwords. It does not by itself verify the microphone or Fcitx5/editor integration. See the separate [rebuild evidence](../REBUILD.md).
