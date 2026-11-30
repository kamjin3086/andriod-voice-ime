## Parity: 75.0 / 100

features 75.0  (9 counted, must-haves 4 of 7 done)

Not shippable yet: 3 must-have features are not done.

## By area, weakest first
- Voice capture                 50.0  (1 features)
- Input safety                  50.0  (1 features)
- Settings                      50.0  (1 features)
- Android integration           71.4  (3 features)
- Recognition                  100.0  (1 features)
- Model                        100.0  (1 features)
- Privacy                      100.0  (1 features)

## Missing, in build order
- [must] Android integration: FR-005 Back to previous IME, partial  (Manual and automatic previous-IME path passed with Fcitx5 in emulator; no-history picker needs device walkthrough)
- [must] Input safety: FR-004 Invalidate stale speech callbacks, partial  (Generation unit tests and Back after partial passed; focus/background during finalization still pending)
- [must] Voice capture: FR-002 Dedicated PCM capture and in-panel stop/hold, partial  (Real AudioRecord with emulator mic passed automatic start and both pause and manual-stop paths; hold still needs phone coverage)
- [should] Settings: FR-006 Theme/locale and legal/setup UI, partial  (Locale/legal unit suite and lint passed; no all-locale runtime walkthrough)
- [could] Android integration: FR-007 Backspace repeat and enter/editor action, partial  (Existing implementations retained with cancel-before-edit; actual editing controls not rerun)

## Left out on purpose (not scored)
- FR-006 Manual SenseVoice language/ITN/VAD controls: Replaced with bilingual model and applicable hotword/pause controls; legacy adapter retained but weights not shipped

## Yours, not in the original (not scored)
- NEW-001 Auto-start on panel activation and live preview
- NEW-002 Exactly one final commit then automatically return
- NEW-003 Local bilingual hotword bias
- NEW-004 Test-ready signed arm64 bundle in one APK
- NEW-005 Real-device mixed-speech quality and latency target
