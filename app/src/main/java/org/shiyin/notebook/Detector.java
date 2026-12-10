package org.shiyin.notebook;

import android.content.res.AssetFileDescriptor;
import android.content.res.AssetManager;
import java.io.*;
import java.nio.channels.FileChannel;
import java.util.*;
import org.tensorflow.lite.Interpreter;

final class Detector implements AutoCloseable {
  // AudioSet indices from the label file embedded in this model.
  static final int[] IDS = {
    135, 136, 137, 138, 139, 142, 143, 144, 145, 146, 148, 149, 150, 153, 155, 157, 159, 160, 163,
    164, 165, 166, 167, 169, 172, 175, 181, 182, 183, 186, 188, 189, 191, 192, 193, 194
  };
  static final String[] NAMES =
      "吉他 电吉他 贝斯 木吉他 滑棒吉他 班卓琴 西塔琴 曼陀林 齐特琴 尤克里里 钢琴 电钢琴 风琴 合成器 羽管键琴 架子鼓 鼓 小军鼓 大鼓 定音鼓 塔布拉鼓 镲 踩镲 铃鼓 锣 马林巴或木琴 圆号 小号 长号 小提琴 大提琴 低音提琴 长笛 萨克斯 单簧管 竖琴"
          .split(" ");
  private final Interpreter model;
  final float[] samples;
  private final float[][] scores = new float[1][521];

  Detector(AssetManager assets) throws IOException {
    try (AssetFileDescriptor fd = assets.openFd("yamnet.tflite");
        FileInputStream in = new FileInputStream(fd.getFileDescriptor())) {
      model =
          new Interpreter(
              in.getChannel()
                  .map(FileChannel.MapMode.READ_ONLY, fd.getStartOffset(), fd.getDeclaredLength()),
              new Interpreter.Options().setNumThreads(2));
    }
    samples = new float[model.getInputTensor(0).numElements()];
  }

  String identify(short[] pcm, int count) {
    for (int i = 0; i < count; i++) samples[i] = pcm[i] / 32768f;
    Arrays.fill(samples, count, samples.length, 0);
    model.run(samples, scores);
    List<Integer> found = new ArrayList<>();
    for (int i = 0; i < IDS.length; i++) if (scores[0][IDS[i]] >= .10f) found.add(i);
    found.sort((a, b) -> Float.compare(scores[0][IDS[b]], scores[0][IDS[a]]));
    List<String> names = new ArrayList<>();
    for (int i = 0; i < Math.min(4, found.size()); i++) names.add(NAMES[found.get(i)]);
    return names.isEmpty() ? "未可靠识别" : String.join("、", names);
  }

  public void close() {
    model.close();
  }
}
