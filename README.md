# 拾音手记

**[直接下载最新 Android APK](https://github.com/hkysxm/whatstheinstrumenttttt/releases/latest/download/shiyin-debug.apk)** · [查看构建进度](https://github.com/hkysxm/whatstheinstrumenttttt/actions/workflows/android.yml)

面向 Android 8.0（API 26）及以上设备的原生乐器录音器。本版本按上一轮对话的功能记录重建。离线运行，仅申请麦克风权限。

## 录音和回放

点击「开始识别并录音」并允许麦克风权限。应用采集 16 kHz 单声道 PCM，每 0.975 秒用 YAMNet 分析一次，末窗不足时补零。同一时刻可以显示多种乐器和乐器组。具体乐器达到阈值后，隐藏对应的上级分类，避免重复计数。

每个候选旁的百分数是独立的模型置信分数，尚未按真机识别正确率校准。没有候选达到 10% 时显示「未可靠识别」及最高分，分数大于零时也显示候选名称。旧录音保留原始标签，并注明「未记录置信度」。

回放或拖动进度条可以查看对应时刻的结果。色带随乐器组合变化，灰色表示未可靠识别。外观默认跟随系统，也可以点右上角的外观按钮手动切换浅色或深色。

停止录音后，WAV、时间标签和声部保存在应用私有目录。回到后台也会结束当前录音并保存。点选历史录音即可回放、拖动进度、重命名、删除或用 Android 文件选择器导出当前声部。清除应用数据或卸载会删除私有目录。

## 交响乐模式

录音前勾选「交响乐模式」。应用会记住选择。录制时同步显示原声、低音、中音、高音的识别结果。回放时，四行色带按相同顺序排列。可在声部菜单单独试听或导出。开启后会增加运算量，包含原声和全部声部的 WAV 每分钟约占 11.5 MB。

应用对重叠的 128 毫秒音频窗做频谱分析，按估算的基频和泛音归属分配声音。低音、中音、高音以 220 Hz 和 523 Hz 为界，每个活跃声部分别运行识别。相对原声低于约 −24 dB 的声部显示「—」。同音域的乐器、交叠的泛音和打击瞬态可能串入其他声部，同一件乐器也可能随音高跨越声部。

谐波／打击声部使用短时傅里叶变换、时间和频率方向的中值滤波及互补掩码生成，用于粗略区分持续音与瞬态音。多件乐器可以共存于同一声部。

## 麦克风降噪

默认尽可能使用设备的未处理采集源，否则使用语音识别采集源，并请求关闭可控降噪。实际处理取决于手机。支持 Android NoiseSuppressor 的设备提供环境降噪开关。系统算法可能同时削弱气声、起音和弱泛音。按乐器细分预设需要在同一设备、曲目和背景噪声下对比每类识别结果后再决定。

## 自动构建

推送到 `main` 或在 GitHub Actions 的 Android APK 页面选择 `main` 并点击 Run workflow，都会触发构建。签名校验通过后，工作流会将 `shiyin-debug.apk` 发布到 GitHub Releases。上方链接指向最新发布的安装包。

默认情况下，每次云端构建都会生成新的调试密钥。Android 要求覆盖安装时签名一致。若需要卸载旧版，请先导出重要录音。卸载会清除历史记录和识别标签。

要让后续版本沿用同一签名，仓库管理员可以将构建脚本生成的 `debug.jks` 用 Base64 编码后保存到 GitHub Actions 仓库密钥 `SHIYIN_DEBUG_KEYSTORE`。使用已安装版本对应的密钥即可保留覆盖安装能力。

## 本地构建

在 Linux x86-64 上准备带编译模块的 OpenJDK 21、基本命令行工具（bash、curl、zip、unzip、sha1sum、sha256sum）。从仓库根目录运行：

```sh
bash tools/build-debug.sh
```

脚本使用固定版本的 Android 平台、构建工具与 TensorFlow Lite AAR，校验下载内容，生成本地调试签名并验证 APK。产物为 `build/拾音手记.apk`。可设置 `SHIYIN_CACHE` 更改下载缓存和调试密钥的存放位置。其他机器使用自己的调试密钥。可用 Android 平台工具安装：

```sh
adb install -r build/拾音手记.apk
```

## 模型

Google YAMNet 模型内含 AudioSet 的 521 个英文标签，采用 Apache 2.0 许可。APK 附带 TensorFlow 许可。重建时从保留模型的公开仓库获取，SHA-256 为 `10c95ea3eb9a7bb4cb8bddf6feb023250381008177ac162ce169694d05c317de`。[YAMNet 说明](https://github.com/tensorflow/models/tree/master/research/audioset/yamnet) · [模型文件来源](https://github.com/greatbody/CoughLogger/blob/23a6dc85c25cf15155c57a540e974a6926924eff/app/src/main/assets/yamnet.tflite)
