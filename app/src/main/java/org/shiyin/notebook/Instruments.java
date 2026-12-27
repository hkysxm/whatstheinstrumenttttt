package org.shiyin.notebook;

import java.util.*;

final class Instruments {
  static final float THRESHOLD = .10f;
  // AudioSet IDs from the label list in yamnet.tflite. Use an ensemble or section
  // label when the recording doesn't support a more specific instrument.
  static final Map<Integer, String> NAMES = new LinkedHashMap<>();

  static {
    add(135, "吉他 电吉他 贝斯 木吉他 滑棒吉他");
    add(142, "班卓琴 西塔琴 曼陀林 齐特琴 尤克里里");
    add(148, "钢琴 电钢琴 风琴");
    add(153, "合成器");
    add(155, "羽管键琴 打击乐组 架子鼓");
    add(159, "鼓 小军鼓");
    add(163, "大鼓 定音鼓 塔布拉鼓 镲 踩镲 木块 铃鼓 摇响器 沙锤 锣 管钟");
    add(175, "马林巴或木琴 钟琴 颤音琴");
    add(179, "管弦乐团 铜管组 圆号 小号 长号 弓弦乐器 弦乐组 小提琴");
    add(188, "大提琴 低音提琴 木管组 长笛 萨克斯 单簧管 竖琴");
  }

  private static void add(int start, String names) {
    for (String name : names.split(" ")) NAMES.put(start++, name);
  }

  // Parent followed by the inclusive range of its more specific labels.
  private static final int[][] GROUPS = {
    {179, 180, 194}, {135, 136, 139}, {156, 157, 177}, {159, 160, 165},
    {180, 181, 183}, {184, 185, 189}, {185, 186, 189}, {190, 191, 193}
  };

  static int strongestInstrument(float[] scores) {
    int best = -1;
    outer:
    for (int id : NAMES.keySet()) {
      for (int[] group : GROUPS) if (id == group[0]) continue outer;
      if (best < 0 || scores[id] > scores[best]) best = id;
    }
    return best;
  }

  static List<Integer> select(float[] scores) {
    List<Integer> found = new ArrayList<>();
    for (int id = Folk.FIRST; id < scores.length; id++) if (scores[id] >= THRESHOLD) found.add(id);
    float peak = 0;
    for (int id : NAMES.keySet()) peak = Math.max(peak, scores[id]);
    // Ignore tiny, often quantized scores. Preserve close low-confidence alternatives.
    if (peak < .03f) return found;
    float cutoff = peak >= THRESHOLD ? THRESHOLD : Math.min(peak, Math.max(.05f, peak * .65f));
    for (int id : NAMES.keySet()) if (scores[id] >= cutoff) found.add(id);

    // A generic section can support a weaker specific prediction. Never inflate its score.
    for (int[] group : GROUPS) {
      int parent = group[0];
      if (!found.contains(parent)) continue;
      int best = -1;
      for (int id = group[1]; id <= group[2]; id++) {
        if (!NAMES.containsKey(id)) continue;
        if (best < 0 || scores[id] > scores[best]) best = id;
      }
      if (best < 0) continue;
      if (found.contains(best)) found.remove(Integer.valueOf(parent));
      else if (parent != 179
          && scores[parent] >= THRESHOLD
          && scores[best] >= Math.max(.055f, .15f * scores[parent])) {
        found.remove(Integer.valueOf(parent));
        found.add(best);
      }
    }
    found.sort((a, b) -> Float.compare(scores[b], scores[a]));
    return found;
  }
}
