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
    if (found.isEmpty()) {
      if (scores[best] > 0) found.add(best);
    } else {
      preferSpecific(found, 179, 180, 194);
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

  private static String icon(int id) {
    if (id < 148) return "🎸";
    if (id < 156) return "🎹";
    if (id == 174) return "🔔";
    if (id <= 177) return "🥁";
    if (id == 179) return "🎼";
    if (id <= 183) return "🎺";
    if (id <= 189) return "🎻";
    if (id == 192) return "🎷";
    return id == 194 ? "🪉" : "🪈";
  }

  static String describe(JSONArray pairs, boolean confidence) {
    if (pairs == null || pairs.length() == 0) return "—";
    List<String> labels = new ArrayList<>();
    for (int i = 0; i < pairs.length(); i++) {
      JSONArray pair = pairs.optJSONArray(i);
      if (pair == null) continue;
      int id = pair.optInt(0);
      String name = NAMES.get(id);
      double score = pair.optDouble(1, 0);
      if (name == null || score <= 0) continue;
      if (score < THRESHOLD && !confidence) return UNKNOWN;
      labels.add(confidence ? icon(id) + " " + name + " " + percent(score) : name);
    }
    return labels.isEmpty() ? "—" : String.join("  ", labels);
  }

  static String display(JSONArray frame) {
    return display(frame, "原声", Registers.NAMES, -1);
  }

  static String display(JSONArray frame, String parent, String[] names, int selected) {
    if (frame == null) return "—";
    if (frame.length() == 2) {
      String label = frame.optString(1);
      if (label.equals(UNKNOWN)) return "—";
      for (Map.Entry<Integer, String> entry : NAMES.entrySet()) {
        if (entry.getValue().equals(label)) return icon(entry.getKey()) + " " + label;
      }
      return label;
    }
    if (frame.length() == 3) return describe(frame.optJSONArray(2), true);
    List<String> rows = new ArrayList<>();
    for (int i = 0; i <= names.length && i + 2 < frame.length(); i++) {
      String name = i == 0 ? parent : names[i - 1];
      rows.add(
          (selected == i ? "▶ " : "") + name + "  " + describe(frame.optJSONArray(i + 2), true));
    }
    return String.join("\n", rows);
  }
}
