# Architecture

The app is a standalone voice IME. Unmodified Fcitx5 finds the enabled Android `voice` subtype, then calls the platform IME-switch API. No Fcitx code or Fcitx-specific IPC is required.

| Thread | Work |
|---|---|
| Android main | IME lifecycle, preview, recording controls, final `InputConnection` write and OS switch-back. |
| Audio worker | 16 kHz, mono, PCM16 `AudioRecord` with ~100 ms reads; copies only the samples read. |
| ASR executor | Installs/verifies models, owns sherpa JNI handles, accepts PCM in order, decodes and releases. A backlog cap aborts the utterance rather than losing speech silently or growing a queue. |

## One recording transaction

A newly visible eligible input view arms one automatic recording. Recognition waits for the engine; missing microphone permission or a password field disarms auto-start. Tap in the panel can retry; hold-to-talk is available on retry, with release instead of automatic endpoint. The recording is capped at 30 seconds.

The service calls the `AsrEngine` contract from its dedicated executor. `AsrEngines` chooses the installed model and adapter; an adapter owns its own model settings, waveform processing, native streams and endpoint policy. A future offline recognizer can return a preview only when a segment completes and aggregate it on finish; the retained SenseVoice adapter illustrates this. The APK ships only X-ASR.

The X-ASR adapter uses an online Zipformer stream and `modified_beam_search` with four active paths and one CPU thread. It returns replacement hypotheses (not deltas), which go to the voice panel only. sherpa's endpoint rules detect no speech, trailing blank frames after speech, and the duration limit. On accepted stop the service drains ordered work, pads 800 ms to make the last chunk decodable, marks end of input and reads the final result. Every utterance owns a new `OnlineStream`; cancellation or completion releases it. Hotwords use a verified text vocabulary exported from the pinned SentencePiece model, not the binary protobuf or a Java-side rewrite.

The captured `(editor session, recording generation)` must match for both preview and final delivery. Restarting or finishing the editor, hiding the input view, manually editing with the panel controls, or cancelling invalidates the target. The final path consumes the generation before editor IPC and calls `commitText` only once for a non-empty result. A successful commit requests `switchToPreviousInputMethod`; no retry or picker pop-up occurs on automatic failure. Manual Back cancels, then offers the picker if switching fails.

## Model lifetime and offline behavior

Since 0.2.1, the ASR worker and one initialized recognizer are process-scoped. Hiding the voice panel or destroying the IME service stops microphone capture and discards the recording stream; the settings-matched recognizer itself stays warm for as long as the **model residency** setting allows. Residency is chosen in Settings and applies immediately: `Resident` (default) never releases the model on its own, while the timed options release it that long after the panel was last hidden. Reopening the panel cancels a pending release and reuses the native model without rereading the assets. A changed recognition configuration or a process restart always requires a fresh load. Release after a timed window bumps a model generation counter, and the service reloads whenever its handle's generation no longer matches, so no audio or `finish()` can reach a released recognizer. The cache does not keep an IME service, editor, transcript, or microphone alive; there is no foreground service or keep-alive permission, so Android may reclaim the process earlier.

The pinned archive and each output file are verified at build time. The SHA-256 descriptor in Kotlin independently verifies on-device files before native loading. Installation uses a private staging directory and a rename after verification; the checked files are read-only. Model pack module name `sensevoice_models` is kept for the existing delivery setup; it contains X-ASR assets for this build. Debug embeds the same files in the APK. The manifest has no `INTERNET` permission and no runtime model download. The transcript and audio are not persisted; hotwords and pause settings use app-private preferences.
