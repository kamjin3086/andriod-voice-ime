# 翻新方案 / 验证记录

参考 `6119808e8d0275e96ba855d8bf287ee49e2fca94`，原版基准见 [SPEC.md](SPEC.md)。目标是小企鹅旁边运行的独立 Android 离线语音输入法；不做键盘、云端识别、下载器或发布流程改造。

## 取舍与上游证据

- 保留系统 `voice` subtype、面板与设置壳、`AudioRecord`、ASR 串行线程、模型 SHA-256/私有目录安装与会话隔离。Fcitx5 `0f4ef1d597e399f72e6e1e7a684e990259eded60` 的 `KawaiiBarComponent` 和 `InputMethodUtil` 使用已启用 IME + 系统切换，不复制 Fcitx 代码，也不需要改原版。
- 替换默认推理为 sherpa-onnx `v1.13.8` / `11afbd009a7f8c08f4bcf2fc1b265d0df4670fbf` 的 `OnlineRecognizer` + X-ASR 中文/英文标点版 480ms INT8。480ms 是模型块长，不是实测首字延迟。保留 SenseVoice 作为原版基准及离线适配器参考，不在同一 APK 装两套模型。Qwen3-ASR 0.6B INT8 的上游压缩包已约 879 MB，是另一种离线 adapter，暂不装入 APK。
- 一个录音事务：ASR 返回可替换的预览、端点提示及最后文本；面板预览不修改宿主；正常结束才向仍有效的编辑器提交一次，再用系统历史切回。隐藏、编辑器变化、取消或失败不提交。密码编辑器或缺权限不自动录音。没有上一个 IME 时不强制弹框；保留手动返回/选择器。
- 默认使用 sherpa 四路径 modified beam search。在本次合成回放里它比 greedy 少错 24 个汉字，额外桌面解码耗时约 23 ms/条；手机的取舍还需实测。热词使用 sherpa 原生上下文偏置，使用随包 BPE 文本词表，不做识别后字符串强替换。不接受任意偏置语法。热词只保存在本设备。
- X-ASR 来源 [X-ASR](https://github.com/Gilgamesh-J/X-ASR/tree/838297cd47fed858e6cf72eaf5a52f948a3edd73) 和 [权重卡片](https://huggingface.co/GilgameshWind/X-ASR-zh-en)（Apache-2.0）；转换来自 sherpa 官方 asr-models release；归档固定 SHA-256，逐文件校验。

## 分阶段验收

1. 原版基准：锁版本、跑原版测试、构建带原模型 APK（26 个测试通过，APK 284,878,070 bytes）。
2. 流式竖切：真实 JNI 加载、PCM chunk、首个 partial、端点/手停 flush，单次 commit，含错误和无语音检查。包内模型与 native ABI 严格核对；保留 no-INTERNET。
3. 热词/体验：同一批 16 kHz 录音比较原版、X-ASR 与开热词 X-ASR；分别记中文 CER、英文 WER/术语召回、首个 partial 的音频时间、解码 CPU 时间。桌面回放不等于手机延迟。
4. 真机：飞行模式，授权麦克风后从未修改的小企鹅按钮进入，快速开口、停顿/手停、字段切换、密码框、无语音/拒绝授权、后台、原 IME 回归、连续 20 轮。记录型号、Android 版本、冷热启动、首字与结束延迟、峰值 PSS、CPU、APK 体积。若没有设备则明确未验证，不用模拟器代替真机。

## 2026-11-30 验证结果

**包与测试。** `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:bundleRelease` 成功：31 个 JVM 测试无失败，Lint 无错误（有警告）。`scripts/verify-release-package.sh` 通过；测试 APK `artifacts/offline-voice-ime-0.2.0-arm64-debug.apk` 为 Android 9+ / arm64，包含 X-ASR 全部五个文件、第三方声明；无 `INTERNET` 权限，APK v2 签名和 ZIP/ELF 的 16 KiB 对齐已核对。216,217,032 bytes（约 206.2 MiB），原版 284,878,070 bytes，减少 24.1%。本地调试签名，不是商店包。

**Android 路径。** Android 14 x86_64 测试 AVD，`XAsrNativeTest` 通过（有/无热词、partial、endpoint、final 与无语音）；该测试首先重现了无热词时 JNI 仍要求 `bpe_vocab`，现已修复。飞行模式下保留原版 Fcitx5 `0.1.3-0-g048f581c`。从系统设置搜索框点击小企鹅麦克风，冷启自动开始真实 `AudioRecord`，向模拟麦克风注入合成样本。见到面板 partial 且搜索框未改动；端点后搜索框中恰好一次出现 `请用 Android Studio 打开这个工程`，当前 IME 恢复成 Fcitx5。另一次在 partial 后按返回，搜索框保持空白，没有第二次提交。撤销麦克风权限后面板显示授权提示，无新 `RECORD_START`；恢复权限后，测得面板手动停止也会提交并返回小企鹅。该模拟器一轮 service 启动到开始采音约 3.8 秒（重建 native 会话）、录音开始到首个 partial 约 1.7 秒、结束到提交约 64 ms；只说明该回放，不代表 arm64 手机表现。

**桌面语料。** `scripts/generate-asr-smoke-corpus.py` 生成 6 条 eSpeak NG 1.52.0 合成语料，`scripts/benchmark-asr.py` 使用 sherpa-onnx 1.13.8 / Ryzen AI Max+ 395 / 单线程比较。首字为已喂入音频的时间，不是端上实时时延；SenseVoice 是整句 decode（对应手停比较），没有 partial，记录不包含原 IME 的 Silero 切分开销。英文错误数可能大于词数，包含插入。大小写与标点不计 CER/WER。

| 配置 | 汉字错误 / 57 | 英文错误 / 6 | 术语精确命中 / 6 | 首 partial 音频中位 | 解码耗时中位 |
|---|---:|---:|---:|---:|---:|
| SenseVoice INT8 | 21 | 6 | 0 | 无 | 117 ms |
| X-ASR greedy | 40 | 11 | 1 | 1.2 s（5/6 有 partial） | 211 ms |
| X-ASR beam 4 | 16 | 10 | 1 | 1.2 s | 231 ms |
| X-ASR beam 4 + 热词 | 16 | 6 | 3 | 1.2 s | 221 ms |

合成样本只证明数据流和热词机制，以及为何此版选择 beam；不证明真实说话人的整体准确率提升，未加热词时这组样本的英文错误还多于基准。手机尚未接入。后续需按 [手测清单](docs/manual-test.md) 用真实说话人、多机型和环境噪声测中英混说、冷启动、CPU/PSS/功耗和 20 轮稳定性；别据模拟器结果给出手机性能承诺。`replica/parity.md` 是参考能力和已验证范围的分数，不是质量或可公开发布的结论。

## 0.2.1：模型热驻留

热词空白框改为提示「每行输入一个词或短语」。native recognizer 改为进程级单实例，服务退出后主动丢弃 stream 并开始 10 分钟空闲计时。重进且识别配置不变时复用模型；旧服务的排队任务和解绑不得影响新会话。本功能没有前台服务、保活权限或后台录音。Android 杀进程、超时或配置变更时重新加载。

同一 Android 14 x86_64 AVD，安装后强停一次冷启动；由原版 Fcitx5 语音按钮启动，点面板返回并等待 `IME_DESTROYED`，再打开三次。比较 `IME_CREATED` 到 `RECORD_START`（发起采音，不包含按钮切换/UI 和硬件采音启动时间）：**0.2.0 再次打开 3039 / 3101 / 3111 ms；0.2.1 为 23 / 18 / 19 ms**，均记录 `MODEL_READY reused=true`。0.2.1 这轮冷启 4617 ms，冷加载未被消除。35 JVM 测试、Lint、Android JNI 回放、arm64 APK 签名和对齐通过。手机实际耗时与驻留情况仍需验收。

## 2026-12-05：模型常驻可配置

设置页「识别」卡片新增「模型常驻」下拉，默认常驻：收起语音面板后模型一直留在内存，不自动释放也不自动退出，重开面板直接复用。可改选收起面板后 60 / 15 / 5 / 1 分钟释放，或立即释放。选定即生效：`SettingsActivity` 写设置后直接调用 `ProcessAsr.configure()`，面板隐藏（`onFinishInputView` / `onFinishInput`）与服务销毁走同一条释放决策，0.2.1 的 10 分钟常量删除。空闲窗口内重开面板取消释放；真正释放会推进 `ProcessAsr.modelGeneration`，服务发现代次不符就重新加载，迟到的音频和 `finish()` 不会打到已释放的 native recognizer（`executeAsr` 一并校验代次）。仍然没有前台服务、保活权限或后台录音，Android 在内存紧张时依旧可以回收进程。

**验证（本机 JVM，未上手机）。** `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` 成功：41 个 JVM 测试通过（新增 6 个：常驻/空闲释放/代次行为 3 个、`ProcessAsrResidencyTest` 用真实 worker 驱动计时释放与常驻保留 2 个、下拉档位与枚举顺序一致性守卫 1 个），Lint 无错误（警告数未增加），debug 包可编。本机没有下载模型资源，该 debug 包不含模型，只证明代码与资源可编译；`IME_DESTROYED` 后的实际驻留时长、`dumpsys meminfo` 内存回落与重新加载耗时仍需按手测清单在 arm64 真机验收。
