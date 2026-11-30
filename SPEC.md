# Product Specification

Reference: `6119808e8d0275e96ba855d8bf287ee49e2fca94` (`origin/main`). This file describes the original, not the rebuilt behavior. Evidence below is source/static unless designated as executed.

## 1. Purpose and Scope
Independent, offline Android voice IME used alongside Fcitx5 through a standard `voice` subtype. It is neither a Fcitx plugin nor a typing keyboard.

## 2. Product Definition (PRD)
Dictate directly to the focused Android editor without a network service. Minimum release is an arm64 Android 9+ app with settings, voice panel and packaged models; Play distribution is optional. Original success criteria are accepted text in the active editor, no late writes after cancellation, and no connection dependency.

## 3. Users, Actors, and Use Cases
User enables the service and grants microphone permission in Settings, selects it as preferred voice IME in Fcitx5, dictates into a host editor, and manually returns. Android owns permission, lifecycle, and editor IPC. No first-party backend exists.

## 4. Functional Requirements
| ID | Preconditions / trigger | Expected output and acceptance test |
|---|---|---|
| FR-001 | Enabled in Android; tap Fcitx5's bound voice button | Show independent input view; verify `voice` subtype and no need to change Fcitx5 APK. |
| FR-002 | Model and permission ready; tap mic, or hold and release | Record 16 kHz mono PCM16; tap again or release hold to stop. Check denial routes to settings and cannot record. |
| FR-003 | Feed audible speech followed by a pause or press stop | VAD closes a segment; SenseVoice decodes and commits nonblank text. With no VAD segment, explicit stop uses the bounded full recording. Check two utterances and one explicit-stop short utterance. |
| FR-004 | Hide view, change editor, or cancel the recording gesture before decode callback | Invalidate session/generation and never write late results into the new editor. Already committed segments are not reverted. |
| FR-005 | Tap back in panel | Switch to prior IME, or show Android picker if there is no usable prior IME. |
| FR-006 | Change settings and reopen view | Language/ITN/VAD settings update engine; UI locale and theme are independent; app displays privileges and legal docs. |
| FR-007 | Use panel edit controls | Backspace sends a delete key (repeated on hold); enter invokes editor action when allowed, otherwise sends enter. |
| FR-008 | Start with fresh, missing or corrupt installed model | Install verified bundled models atomically; no bad native input; report failure and offer retry if asset missing. |

## 5. Non-Functional Requirements
- NFR-001: No Internet permission, audio files, server, or transcript logging.
- NFR-002: Main thread performs UI/editor IPC only; audio reads and ASR JNI are off-main.
- NFR-003: 30-second bounded full-recording fallback; no reference device latency or memory budget was specified.
- NFR-004: Status text and content descriptions, light/dark, en/zh/ja/ko UI, SDK 28 through target 36.

## 6. System Architecture
`SettingsActivity` sets preferences/permission, `VoiceInputMethodService` coordinates on Android main, `PcmAudioRecorder` reads on a dedicated worker, single ASR executor serializes model install, VAD, decode and native release. `SenseVoiceEngine` uses sherpa-onnx v1.13.8 CPU single thread. Silero scores 512-sample frames; Kotlin `SileroVadSegmenter` starts with ~256 ms high probability, includes pre-roll (~224 ms), closes after default ~704 ms silence, and caps individual speech segments at ~15 seconds. Each segment has a separate `OfflineStream` released in `finally`.

## 7. Data Model and State
Preferences `voice_settings`: recognition language (auto/zh/yue/en/ja/ko), ITN (true), VAD threshold (0.25), silence (0.7 s), theme; AppCompat owns app locale. Installed files `filesDir/models/sensevoice`: `model.int8.onnx`, `tokens.txt`, `silero_vad.onnx`. Audio, model handle and transcript are ephemeral. Panel state: IDLE → STARTING → RECORDING → STOPPING → PROCESSING → RESULT/IDLE or ERROR. Separate generation counters gate input session, recording, and settings reinitialization.

## 8. Interfaces and Integrations
Manifest exposes permission-protected `InputMethodService` plus `@xml/input_method` with `voice`/`zh_CN`. Android `InputConnection.commitText(trimmed, 1)` must return true; null/false/exception are errors. Android previous-IME switch uses its service token; no explicit app-to-app protocol. `AsrEngine` initializes/resets/releases native state and consumes PCM chunks, returning lists of completed segments. `prepare-local-asr.sh` pins archive and individual model hashes. Debug puts assets in APK; original release bundle uses install-time asset pack.

## 9. Core Workflows
Activation initializes or reloads settings and waits for manual mic start. Start clears ASR, snapshots input/recording IDs, streams frames to ASR, and commits each pause-delimited nonblank segment as soon as ready. On stop, finish after queued audio then flush. Back uses OS history; successful recognition itself never changes IME. On finish-view it invalidates input and recording and stops capture instead of flushing.

## 10. Edge Cases and Failure Handling
Hold touch cancel discards not-yet-committed data; empty recognition presents retry hint. Permission denied, loading and model failures show distinct status. Unavailable current connection, rejected commit or stale callback is not redirected. Native and recorder errors stop/reset; destruction releases resources.

## 11. Security, Privacy, and Safety
`BIND_INPUT_METHOD` guards binding, microphone is runtime granted; app backup disabled. Verify SHA-256 before native init, no runtime downloader, logs counts/timing rather than PCM/text. Original service does not independently gate password fields; Fcitx5 hides its button there.

## 12. UX, Content, and Writing Style
Compact Material panel: mic/wave, back/delete/enter, one-line state and fixed-height hint or loading animation. No original word-by-word preview. Settings groups appearance, setup, recognition, VAD, about/legal.

## 13. Build, Run, and Operations
Apache-2.0 source (`LICENSE`, `NOTICE`); third-party terms documented separately. JDK 25 works with wrapper; set `ANDROID_HOME` for SDK 36. `./scripts/prepare-local-asr.sh`; `./gradlew :app:testDebugUnitTest :app:assembleDebug`. Original APK is arm64-v8a, debug signed. AAB files are not installable directly via `adb install`.

## 14. Testing and Verification
Executed baseline: 26 local unit tests passed and arm64 debug APK built (284,878,070 bytes). Fixtures cover `VoiceBehaviorTest`, `AudioBufferTest`, locale resources/switch and legal assets. Device gates: real Fcitx5 button, actual mic, editor changes, OS picker fallback and offline use (`docs/manual-test.md`). ADB had no connected phone at baseline.

## 15. Reimplementation Plan
Register the service and panel; add permission/status; implement capture and serial inference with fixed bundles; isolate editor/recording generations; add settings and navigation; run unit then real-editor/device checks.

## 16. Traceability Matrix
| ID | Source evidence at pinned revision | Verification / risk |
|---|---|---|
| FR-001,005,007 | manifest, `res/xml/input_method.xml`; service `inflateInputView`, `returnToPreviousInputMethod` | Device button/back/edit controls; wrong current IME. |
| FR-002,004 | `PcmAudioRecorder.record`, service `onFinishInputView`, `cancelRecording`, `commitSegment` | Permission/stale-target races; recording or editor corruption. |
| FR-003 | `SenseVoiceEngine.acceptAudio/finish`, `SileroVadSegmenter`, `VoiceBehaviorTest` | PCM and mixed transcript, endpoint and fallback; delayed/missing text. |
| FR-006,008 | `SettingsActivity`, `AppSettings`, `ModelManager`, `prepare-local-asr.sh` | Apply settings, tamper a model, reinstall; wrong config/native failure. |
| NFR-001–004 | manifest; ASR/recorder executors; `AudioBuffer`; locale/legal tests | Permission/archive/runtime/profile inspection. |

## 17. Open Questions and Unknowns
No baseline phone observations or real-device audio/performance metrics; run shared corpus and `docs/manual-test.md` on the same phone. Exact previous-IME history depends on Android/OEM and enabled IMEs. Codec/profiling beyond 16 kHz PCM and Play delivery outside local builds not exercised here.
