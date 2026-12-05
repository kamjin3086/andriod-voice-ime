# 离线语音输入法

独立的 Android 语音输入法，配合原版 **小企鹅输入法（Fcitx5 for Android）** 的语音按钮使用，不替代键盘。使用 sherpa-onnx 与 **X-ASR 中英混说 480 ms INT8**，模型随包提供，识别不联网。

在 [GitHub Releases](https://github.com/kamjin3086/andriod-voice-ime/releases/latest) 下载 `OfflineVoiceIME-*-arm64.apk`（正式签名，Android 9+，不依赖 Google Play）。之前的调试包或其他来源同包名版本若签名不同，不能覆盖升级；卸载它会清除本应用设置，需要先记下热词。不用卸载小企鹅。

## 真机试用

1. 在 Android 9+、arm64 手机上的系统输入法设置中启用「离线语音输入法」。打开它的设置，授予麦克风权限。不要把它设为常驻键盘。
2. 在小企鹅的「虚拟键盘」设置里打开「显示语音输入按钮」，把「首选语音输入」设为本应用。
3. 在普通文本框里点小企鹅的麦克风。看到「正在聆听」后说话：文字会出现在语音面板，暂时不写入文本框。停顿约 1.5 秒（以端点检测为准）或点停止，识别结果提交一次，随后尝试通过 Android 的历史切回小企鹅。
4. 没有文本时可以重试；按返回会丢弃本次未提交的语音。如果系统无法自动找回上一个输入法，可点面板的返回按钮打开系统输入法选择器。

设置中的热词每行一条，例如 `鸿蒙系统`、`Android Studio`；词表只存在本机。热词用于偏置，不保证每次都命中。可调整停顿时长。「模型常驻」默认开启：收起语音面板后识别模型一直住在内存里，不自动释放也不自动退出，下次开口立即可识别。改选较短的档位（最短为收起面板立即释放）就会适时归还内存，重新打开面板时需要重新加载；选定就立即生效，不必重启应用。首次启动、系统回收进程、驻留窗口过期或修改识别设置后仍需重新加载。驻留的是模型，麦克风不会留在后台。本版主要面向普通话与英语；原版 SenseVoice 的日韩语、粤语和手动 ITN 选项没有被打入此 APK。

## 本地构建 arm64 APK

需要 Android SDK 36、JDK 25、Python 3，以及 `curl`、`tar`、`shasum`。

```sh
python3 -m venv .venv
.venv/bin/pip install sentencepiece==0.2.1
PYTHON="$PWD/.venv/bin/python" ./scripts/prepare-local-asr.sh
./scripts/prepare-legal-assets.sh
export ANDROID_HOME="$HOME/Android/Sdk"  # 按本机路径修改
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

APK 为调试签名、预装模型，支持 `arm64-v8a`。如手机已有不同签名的同包名原版，Android 不允许直接覆盖；卸载旧版会清掉该应用设置，请先备份/记下热词。无需卸载小企鹅。若原 checkout 中有旧 SenseVoice 资源，准备脚本会提示先把旧资源移出 assets，避免打入两套模型。

参见 [翻新方案与实测](REBUILD.md)、[原版规格](SPEC.md)、[Android 手测清单](docs/manual-test.md) 和 [第三方许可](THIRD_PARTY_NOTICES.md)。
