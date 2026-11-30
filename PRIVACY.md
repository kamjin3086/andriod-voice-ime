# Privacy

Offline Voice IME performs speech recognition locally on the Android device.

- With microphone permission, showing the voice panel for an eligible text field starts capture when the model is ready. Hiding the panel, changing editors or cancelling stops capture. Password fields do not start voice input.
- Audio is held in bounded memory. The app does not save or upload recordings. Partial results stay in the voice panel and the final result goes only to the active Android `InputConnection`.
- Optional hotwords are stored in app-private preferences; app backup is disabled. Hotwords are used to bias local decoding, not sent to a third party. Avoid putting secrets in the hotword list.
- Diagnostic logs record metadata such as durations, sample counts, result lengths and errors, not raw audio or transcripts.

The app has no analytics, advertising, telemetry, accounts, cloud ASR, runtime model downloader, or Android `INTERNET` permission. Destination apps and Android system services operate under their own privacy terms. This document describes only Offline Voice IME.

Project home: https://github.com/kamjin3086/andriod-voice-ime
