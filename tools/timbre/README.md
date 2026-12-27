# 音色分类器

APK 已包含训练后的权重。下列过程只用于重新训练，构建和使用应用均无需下载音色库。

## 模型

每个训练样本长 15,600 个采样点，采样率 16 kHz。按 1,024 点汉宁窗、512 点步长提取 29 帧频谱。对 93 个非空对数频带分别计算均值、标准差、最大值和首尾差值，形成 372 维输入。两层 ReLU 隐藏层分别含 192、96 个单元。18 个输出独立使用 sigmoid，可以同时激活。

文件使用大端格式。开头为各层维度、AudioSet 标签编号，均为 32 位整数。之后为均值、缩放因子，以及逐层按输出单元排列的权重矩阵和偏置，均为 32 位浮点数。Java 端直接推理，测试脚本会对照 Python 的参考输出。

## 训练

使用 Debian 的 [FluidR3 GM 3.1-5.3](https://deb.debian.org/debian/pool/main/f/fluid-soundfont/fluid-soundfont-gm_3.1-5.3_all.deb) 和 [MuseScore General 0.2.1-1](https://deb.debian.org/debian/pool/main/m/musescore-general-soundfont/musescore-general-soundfont_0.2.1-1_all.deb) 生成独立音符及混合样本，加入力度、起点、轻微失谐、回声、噪声及干扰音色变化。两套音色库有部分共同来源。仅发布训练后的参数，音色库和训练音频均未打包。来源和许可见 APK 中的 Timbre-Training-Credits.txt。

本次使用 Python 3.12、libfluidsynth3 2.4.4、NumPy 2.3.5 和 scikit-learn 1.8.0。在仓库根目录运行，两个音色库路径按本地位置调整。

```sh
scripts="$PWD/tools/timbre"
cd "$(mktemp -d)"
export OPENBLAS_NUM_THREADS=1 OMP_NUM_THREADS=1
python3 "$scripts/trainset.py" /usr/share/sounds/sf2/FluidR3_GM.sf2 123 12000
python3 "$scripts/trainset.py" /usr/share/sounds/sf3/MuseScore_General_Full.sf3 325 9000
OPENBLAS_NUM_THREADS=2 python3 "$scripts/fit.py" 123 325
```

输出为 timbre.bin。若替换权重，请同步更新构建脚本的 SHA-256 和测试所用的参考值。不同平台、库版本和浮点实现可能影响结果。

## 历代合成合奏对照

另用未参与训练的 TimGM6mb 合成 192 段二重奏和 72 段三重奏，共 600 个乐器标签。每段为一个独立分析窗，声部从 12 类乐器中不重复抽取，音高在各自音域内随机选择。种子为 71 和 342。使用完整的离线复核流程。每段按乐器编号对照，乐器组不算具体乐器命中。所有候选都计入，含灰色低分候选。结果用于比较版本，不代表手机实录正确率。

| 版本 | 命中数 | 误报数 | 精确率 | 召回率 | 每段至少命中两件的段数 |
| --- | ---: | ---: | ---: | ---: | ---: |
| 1.2 | 120 | 276 | 30.3% | 20.0% | 8 |
| 1.3 | 169 | 278 | 37.8% | 28.2% | 20 |
| 1.4 | 183 | 297 | 38.1% | 30.5% | 20 |
| 1.5 | 276 | 298 | 48.1% | 46.0% | 69 |

1.4 比 1.3 检出了更多正确标签，同时也增加了误报数。独立使用音色分类器效果不稳，因此仅在 YAMNet 给出同类线索时采纳其高分结果。音色库、手机频响和真实演奏方式的差别仍可能导致误判。

1.5 增加了起音和衰减等特征，另见[普通音乐和管弦乐的分组测试](../dynamics/README.md)。

同一批样本的分轨测试使用已知的各路单独音频为参考，按一对一最优匹配，计算 600 路输出与原信号的平均归一化内积。仅用频谱峰值追踪时为 0.796，加入 Basic Pitch 音高引导后为 0.850。该指标衡量波形相似度，不能用作乐器识别正确率。
