package org.shiyin.notebook;

import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

final class RecordingNames {
  private RecordingNames() {}

  static String defaultTitle(long time) {
    return "录音_" + new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.ROOT).format(new Date(time));
  }

  // Only sanitize the suggested document name. Preserve old metadata, including user edits.
  static String wav(String title, String stem, String voice, boolean boost) {
    String suffix =
        "-" + stem + (voice.isEmpty() ? "" : "-" + voice) + (boost ? "-增强" : "") + ".wav";
    int remaining = 240 - suffix.getBytes(StandardCharsets.UTF_8).length;
    StringBuilder name = new StringBuilder();
    title = title.trim().replaceFirst("(?i)\\.wav$", "");
    for (int i = 0; i < title.length(); ) {
      int cp = title.codePointAt(i);
      i += Character.charCount(cp);
      if (Character.isISOControl(cp) || "\\/:*?\"<>|".indexOf(cp) >= 0) cp = '_';
      if (name.length() == 0 && (cp == '.' || cp == ' ')) continue;
      int bytes = cp < 128 ? 1 : cp < 2048 ? 2 : cp < 65536 ? 3 : 4;
      if (bytes > remaining) break;
      remaining -= bytes;
      name.appendCodePoint(cp);
    }
    String base = name.toString().replaceFirst("[. ]+$", "");
    return (base.isEmpty() ? "录音" : base) + suffix;
  }
}
