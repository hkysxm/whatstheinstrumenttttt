package org.shiyin.notebook;

// AudioSet scores from the original recording only. A single instrument, section or
// voice is not sufficient evidence of a genre. Related subgenres share one vote.
final class MusicStyle {
  private static final class Genre {
    final String name;
    final int[] ids;

    Genre(String name, int... ids) {
      this.name = name;
      this.ids = ids;
    }

    float score(float[] scores) {
      float best = 0;
      for (int id : ids) best = Math.max(best, scores[id]);
      return best;
    }
  }

  private static final Genre[] GENRES = {
    new Genre("流行", 211),
    new Genre("嘻哈", 212),
    new Genre("摇滚", 214, 215, 216, 217, 218, 219, 220),
    new Genre("节奏布鲁斯", 221),
    new Genre("灵魂乐", 222),
    new Genre("雷鬼", 223),
    new Genre("乡村", 224, 226),
    new Genre("爵士", 225, 230),
    new Genre("放克", 227),
    new Genre("民谣", 228),
    new Genre("迪斯科", 231),
    new Genre("古典", 232, 233),
    new Genre("电子", 234, 235, 236, 237, 238, 239, 240, 242),
    new Genre("氛围音乐", 241),
    new Genre("拉丁", 243, 244),
    new Genre("弗拉门戈", 245),
    new Genre("蓝调", 246),
    new Genre("新世纪音乐", 248)
  };

  private static final int WINDOWS = 6;
  private static final int SINGING = GENRES.length, SYNTHETIC = SINGING + 1;
  private final float[][] history = new float[WINDOWS][GENRES.length + 2];
  private int next, count;

  String update(float[] scores, int samples) {
    // Discard context across pauses. Padding a tiny final fragment can distort the scores.
    if (samples < Wave.RATE / 4 || scores[132] < .20f) {
      count = next = 0;
      return "";
    }
    float[] row = history[next];
    for (int i = 0; i < GENRES.length; i++) row[i] = GENRES[i].score(scores);
    row[SINGING] = Math.max(scores[24], scores[25]);
    row[SYNTHETIC] = scores[30];
    next = (next + 1) % WINDOWS;
    count = Math.min(count + 1, WINDOWS);
    if (count < 3) return "";

    float best = 0, runnerUp = 0;
    String genre = "";
    for (int i = 0; i < GENRES.length; i++) {
      float score = evidence(i, .019f);
      if (score > best) {
        runnerUp = best;
        best = score;
        genre = GENRES[i].name;
      } else runnerUp = Math.max(runnerUp, score);
    }
    if (best < .025f || best < 1.3f * runnerUp) genre = "";
    String voice = "";
    if (evidence(SYNTHETIC, .15f) >= .15f) voice = "疑似合成歌声";
    else if (evidence(SINGING, .10f) >= .10f) voice = "歌声";
    if (genre.isEmpty()) return voice;
    return "曲风 · " + genre + (voice.isEmpty() ? "" : "　" + voice);
  }

  // Require repeated support, including one of the two latest windows. Cap isolated
  // peaks so a single accent can't dominate a change of style.
  private float evidence(int column, float threshold) {
    int hits = 0, mostRecent = WINDOWS;
    float sum = 0, weights = 0;
    for (int age = 0; age < count; age++) {
      float value = history[(next + WINDOWS - 1 - age) % WINDOWS][column];
      if (value >= threshold) {
        hits++;
        mostRecent = Math.min(mostRecent, age);
      }
      int weight = WINDOWS - age;
      sum += weight * Math.min(value, .30f);
      weights += weight;
    }
    return hits >= 3 && mostRecent < 2 ? sum / weights : 0;
  }
}
