# Third-party notices

This repository's original source and documentation are Apache-2.0 ([LICENSE](LICENSE), [NOTICE](NOTICE)). That does not relicense third-party runtimes, models, weights, names, or marks.

| Component | Pinned dependency | License |
|---|---|---|
| [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx/tree/v1.13.8) | Android AAR `v1.13.8` via JitPack | Apache-2.0 |
| [ONNX Runtime](https://github.com/microsoft/onnxruntime/tree/v1.28.2) | `1.28.2` native library inside sherpa-onnx AAR; version confirmed in arm64 binary and in its CMake pin | MIT |
| [X-ASR-zh-en](https://huggingface.co/GilgameshWind/X-ASR-zh-en) | sherpa-onnx official 480 ms streaming punctuation INT8 conversion `2026-06-05`; original weights and token list, with derived text vocabulary | Apache-2.0 per the model card |
| [SentencePiece](https://github.com/google/sentencepiece/tree/v0.2.1) | `0.2.1`, build-time vocabulary export only | Apache-2.0 |

[Model attribution](app/src/main/assets/legal/model_attribution.txt), [runtime notices and MIT text](app/src/main/assets/legal/third_party_notices.txt), [ONNX Runtime third-party notices](app/src/main/assets/legal/onnxruntime_third_party_notices.txt), and [Apache-2.0 text](app/src/main/assets/legal/apache_2_0.txt) ship in the APK. X-ASR does not ship upstream WAV files. Source URLs and checksums are pinned in `scripts/prepare-local-asr.sh`.

The prior SenseVoice / WSYue and Silero weights are not part of the rebuilt APK. Their notices and exact terms remain in the [original tree](https://github.com/kamjin3086/andriod-voice-ime/blob/6119808e8d0275e96ba855d8bf287ee49e2fca94/THIRD_PARTY_NOTICES.md). The Fcitx5 Android code was inspected for its standard Android integration contract; no Fcitx source or APK is included in this distribution. This project is independent and Apache-2.0 does not grant rights to use upstream trademarks.
