package org.shiyin.notebook;

import java.io.*;
import java.util.Arrays;

// One conservative additional candidate per analyzed channel. 1001+ are local IDs,
// not AudioSet indices. Keep these assignments stable for previously saved timelines.
final class Folk {
  static final int FIRST = 1001;
  static final String[] NAMES = {
    "手风琴", "风笛", "巴拉风木琴", "邦戈鼓", "卡洪鼓", "康加鼓", "越南筝", "达布卡鼓", "迪吉里杜管", "竹笛", "二胡", "古筝", "口琴",
    "卡林巴琴", "日本筝", "陶笛", "排箫", "琵琶", "尺八", "三味线", "钢鼓", "日本太鼓"
  };
  private static final int[] LABELS = {
    1001, 1002, 1003, 142, 1004, 1005, 1006, 1007, 1008, 1009, 1010, 1011, 1012, 1013, 1014, 1015,
    1016, -1, 1017, 1018, 1019, 1020, 143, 1021, 1022
  };
  private final LabelNetwork[] networks = new LabelNetwork[3];
  private final float[] input = new float[Dynamics.INPUTS], votes = new float[LABELS.length];

  Folk(InputStream source) throws IOException {
    try (DataInputStream in = new DataInputStream(new BufferedInputStream(source))) {
      if (in.readInt() != 0x53594631 || in.readInt() != networks.length)
        throw new IOException("民乐模型格式不匹配");
      for (int i = 0; i < networks.length; i++) {
        networks[i] = new LabelNetwork(in, Dynamics.INPUTS, 144, 72, LABELS.length, 5, LABELS);
      }
      if (in.read() != -1) throw new IOException("民乐模型长度不匹配");
    }
  }

  void classify(float[] features) {
    Arrays.fill(votes, 0);
    for (LabelNetwork net : networks) {
      System.arraycopy(features, 0, input, 0, input.length);
      float[] probabilities = net.predict(input);
      for (int i = 0; i < votes.length; i++) votes[i] += probabilities[i] / networks.length;
    }
  }

  float[] augment(float[] scores, boolean[] supported) {
    int best = 0;
    for (int i = 1; i < votes.length; i++) if (votes[i] > votes[best]) best = i;
    int id = LABELS[best];
    // Reject background and uncertain matches. Plucked strings and harmonica
    // were especially prone to confusion in ordinary accompaniment.
    float minimum = id == 1015 || id == 1013 || id == 1020 ? .97f : .90f;
    if (id < 0 || votes[best] < minimum) return scores;
    if (id >= FIRST) {
      scores = Arrays.copyOf(scores, FIRST + NAMES.length);
      // Keep independent voice evidence and strong co-occurring instruments.
      for (int prior : Instruments.NAMES.keySet()) {
        if (!supported[prior] && scores[prior] < .2f) scores[prior] = 0;
      }
      if ((id >= 1003 && id <= 1006) || id == 1008 || id >= 1021) {
        scores[156] = 0;
        if (id != 1003 && !supported[159]) scores[159] = 0;
      } else if (id == 1011) {
        scores[184] = scores[185] = 0;
      } else if (id == 1010 || id == 1016 || id == 1017 || id == 1019) {
        scores[190] = 0;
      }
    }
    scores[id] = Math.max(scores[id], votes[best]);
    return scores;
  }

  // Only General MIDI presets have been validated for these new timbres.
  static boolean presetOnly(int id) {
    return id == 1001 || id == 1002 || id == 1015 || id == 1017 || id >= 1019;
  }

  static String icon(int id) {
    switch (id) {
      case 1001:
        return "🪗";
      case 1003:
      case 1004:
      case 1005:
      case 1006:
      case 1008:
      case 1021:
      case 1022:
        return "🥁";
      case 1007:
      case 1012:
      case 1015:
        return "🪉";
      case 1011:
        return "🎻";
      case 1014:
      case 1018:
      case 1020:
        return "🎸";
      default:
        return "🪈";
    }
  }
}
