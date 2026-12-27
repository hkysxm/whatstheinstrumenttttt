package org.shiyin.notebook;

import java.util.*;
import org.json.*;

final class Recognition {
  static final String UNKNOWN = "未可靠识别";
  private static final Map<Integer, String> NAMES = new LinkedHashMap<>(Instruments.NAMES);

  static {
    for (int i = 0; i < Folk.NAMES.length; i++) NAMES.put(Folk.FIRST + i, Folk.NAMES[i]);
  }

  // Each pair is [instrument ID, raw score]. An empty list denotes an inactive voice.
  static JSONArray select(float[] scores) throws JSONException {
    JSONArray pairs = new JSONArray();
    for (int id : Instruments.select(scores)) {
      pairs.put(new JSONArray().put(id).put((double) scores[id]));
    }
    return pairs;
  }

  private static String percent(double value) {
    return String.format(Locale.ROOT, "%.1f%%", value * 100);
  }

  private static String icon(int id) {
    if (id >= Folk.FIRST) return Folk.icon(id);
    if (id < 148) return "🎸";
    if (id < 156) return "🎹";
    if (id == 173) return "🔔";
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
      if (score < Instruments.THRESHOLD && !confidence) continue;
      if (Folk.presetOnly(id)) name += "音色";
      labels.add(confidence ? icon(id) + " " + name + " " + percent(score) : name);
    }
    if (labels.isEmpty() && !confidence) return UNKNOWN;
    return labels.isEmpty() ? "—" : String.join("  ", labels);
  }

  static String withStyle(JSONArray styles, int index, String instruments) {
    String caption = styles == null ? "" : styles.optString(index, "");
    return caption.isEmpty() ? instruments : caption + "\n" + instruments;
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
