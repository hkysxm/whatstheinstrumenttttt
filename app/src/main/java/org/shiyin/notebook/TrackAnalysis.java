package org.shiyin.notebook;

import java.io.*;
import java.nio.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.json.*;

// Stored rows preserve the old prefix: mix, optional registers, then harmonic and percussion.
final class TrackAnalysis {
  static final String[] BASE_FILES = {"original.wav", "harmonic.wav", "percussion.wav"};
  static final String[] BASE_NAMES = {"原声", "谐波声部", "打击声部"};

  static String[] names(boolean ensemble, boolean includeStems) {
    List<String> names = new ArrayList<>();
    if (ensemble) Collections.addAll(names, Registers.NAMES);
    if (includeStems) {
      names.add(BASE_NAMES[1]);
      names.add(BASE_NAMES[2]);
    }
    return names.toArray(new String[0]);
  }

  private final Detector model;
  private final BooleanSupplier cancelled;
  private final Session.Listener progress;
  private int lastPercent = -1;

  TrackAnalysis(Detector model, BooleanSupplier cancelled, Session.Listener progress) {
    this.model = model;
    this.cancelled = cancelled;
    this.progress = progress;
  }

  // Supply live labels when saving, so already classified channels aren't inferred twice.
  JSONArray scan(File source, boolean ensemble, boolean voices, JSONArray live)
      throws IOException, JSONException {
    List<File> tracks = new ArrayList<>();
    tracks.add(source);
    if (voices) {
      for (String f : VoiceTracker.FILES) tracks.add(new File(Session.details(source), f));
    } else {
      File dir = source.getParentFile();
      if (ensemble && live == null) {
        for (String f : Registers.FILES) tracks.add(new File(dir, f));
      }
      tracks.add(new File(dir, BASE_FILES[1]));
      tracks.add(new File(dir, BASE_FILES[2]));
    }
    JSONArray frames = live == null ? new JSONArray() : live;
    long bytes = source.length() - Wave.HEADER;
    if (bytes <= 0 || (bytes & 1) != 0) throw new IOException("音频数据不完整");
    short[] pcm = new short[model.samples.length];
    ByteBuffer buffer = ByteBuffer.allocate(2 * pcm.length).order(ByteOrder.LITTLE_ENDIAN);
    double[] parentPower = new double[(int) ((bytes + buffer.capacity() - 1) / buffer.capacity())];
    if (live != null && live.length() != parentPower.length) throw new IOException("录音时间轴不匹配");
    for (int channel = 0; channel < tracks.size(); channel++) {
      try (RandomAccessFile input = new RandomAccessFile(tracks.get(channel), "r")) {
        if (input.length() - Wave.HEADER != bytes) throw new IOException("声部长度不匹配");
        input.seek(Wave.HEADER);
        for (int i = 0; i < parentPower.length; i++) {
          if (cancelled.getAsBoolean()) throw new InterruptedIOException();
          int percent =
              (int)
                  (100L
                      * (channel * parentPower.length + i)
                      / (tracks.size() * parentPower.length));
          if (percent != lastPercent) {
            progress.update("识别中 " + percent + "%");
            lastPercent = percent;
          }
          int count = (int) Math.min(pcm.length, (input.length() - input.getFilePointer()) / 2);
          input.readFully(buffer.array(), 0, count * 2);
          buffer.asShortBuffer().get(pcm, 0, count);
          if (channel == 0) {
            parentPower[i] = Polyphony.energy(pcm, count);
            if (live == null) {
              JSONArray mix =
                  voices
                      ? model.identify(pcm, count)
                      : model.identifyOriginal(pcm, count, Long.MAX_VALUE);
              frames.put(Analysis.frame((long) i * pcm.length, mix));
            }
          } else {
            JSONArray pairs = model.identify(pcm, count, Long.MAX_VALUE, parentPower[i]);
            frames.getJSONArray(i).put(pairs);
          }
        }
      }
    }
    return frames;
  }
}
