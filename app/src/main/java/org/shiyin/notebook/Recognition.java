package org.shiyin.notebook;

import java.util.*;
import org.json.*;

final class Recognition {
  static final String UNKNOWN = "未可靠识别";
  private static final float THRESHOLD = .10f;
  // AudioSet IDs from the label list in yamnet.tflite. Use an ensemble or section
  // label when the recording doesn't support a more specific instrument.
  private static final Map<Integer, String> NAMES = new LinkedHashMap<>();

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

  // Each pair is [AudioSet ID, raw score]. An empty list denotes an inactive voice.
  static JSONArray select(float[] scores) throws JSONException {
    List<Integer> found = new ArrayList<>();
    int best = 135;
    for (int id : NAMES.keySet()) {
      if (scores[id] > scores[best]) best = id;
      if (scores[id] >= THRESHOLD) found.add(id);
    }
    if (found.isEmpty()) found.add(best);
    else {
      preferSpecific(found, 135, 136, 139);
      preferSpecific(found, 156, 157, 177);
      preferSpecific(found, 159, 160, 165);
      preferSpecific(found, 180, 181, 183);
      preferSpecific(found, 184, 185, 189);
      preferSpecific(found, 185, 186, 189);
      preferSpecific(found, 190, 191, 193);
    }
    found.sort((a, b) -> Float.compare(scores[b], scores[a]));
    JSONArray pairs = new JSONArray();
    for (int id : found) pairs.put(new JSONArray().put(id).put((double) scores[id]));
    return pairs;
  }

  private static void preferSpecific(List<Integer> ids, int parent, int first, int last) {
    if (ids.contains(parent) && ids.stream().anyMatch(id -> id >= first && id <= last)) {
      ids.remove(Integer.valueOf(parent));
    }
  }

  private static String percent(double value) {
    return String.format(Locale.ROOT, "%.1f%%", value * 100);
  }

  static String describe(JSONArray pairs, boolean confidence) {
    if (pairs == null || pairs.length() == 0) return "—";
    List<String> labels = new ArrayList<>();
    for (int i = 0; i < pairs.length(); i++) {
      JSONArray pair = pairs.optJSONArray(i);
      if (pair == null) continue;
      String name = NAMES.get(pair.optInt(0));
      double score = pair.optDouble(1, 0);
      if (name == null) continue;
      if (score < THRESHOLD) {
        if (!confidence) return UNKNOWN;
        return UNKNOWN + " · " + (score > 0 ? "候选 " + name + " " : "") + "置信度 " + percent(score);
      }
      labels.add(confidence ? name + " " + percent(score) : name);
    }
    return String.join("、", labels);
  }

  // Legacy frames contain only [timeMs, text]. Keep that prefix readable by older versions.
  static String display(JSONArray frame) {
    if (frame == null) return "暂无识别记录";
    if (frame.length() == 2) return frame.optString(1) + " · 未记录置信度";
    StringBuilder result = new StringBuilder();
    if (frame.length() > 3) result.append("原声  ");
    result.append(describe(frame.optJSONArray(2), true));
    for (int i = 0; i < Registers.NAMES.length && i + 3 < frame.length(); i++) {
      result
          .append('\n')
          .append(Registers.NAMES[i])
          .append("  ")
          .append(describe(frame.optJSONArray(i + 3), true));
    }
    return result.toString();
  }
}
