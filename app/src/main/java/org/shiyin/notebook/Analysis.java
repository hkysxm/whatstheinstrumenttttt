package org.shiyin.notebook;

import java.io.*;
import java.nio.*;
import org.json.*;

// Feed identical sample intervals to the model, WAV writers and playback timeline.
final class Analysis {
  interface Input {
    int read(short[] buffer) throws IOException;
  }

  final JSONArray labels = new JSONArray();
  private final Detector model;
  private final Session.Listener listener;
  private final short[][] channels;
  private long samples;
  private int used;

  Analysis(Detector model, boolean ensemble, Session.Listener listener) {
    this(model, ensemble ? Registers.FILES.length : 0, listener);
  }

  private Analysis(Detector model, int parts, Session.Listener listener) {
    this.model = model;
    this.listener = listener;
    channels = new short[1 + parts][model.samples.length];
  }

  long record(File dir, Input input) throws IOException, JSONException {
    boolean ensemble = channels.length > 1;
    Registers registers = ensemble ? new Registers() : null;
    try (Wave original = new Wave(new File(dir, "original.wav"));
        Wave low = ensemble ? new Wave(new File(dir, Registers.FILES[0])) : null;
        Wave middle = ensemble ? new Wave(new File(dir, Registers.FILES[1])) : null;
        Wave high = ensemble ? new Wave(new File(dir, Registers.FILES[2])) : null) {
      return process(input, registers, new Wave[] {original, low, middle, high});
    }
  }

  interface Guide {
    float[] at(RandomAccessFile samples, long position) throws IOException;
  }

  static JSONArray split(
      File source, File dir, Detector model, Session task, Session.Listener progress, Guide guide)
      throws IOException, JSONException {
    Analysis analysis = new Analysis(model, VoiceTracker.FILES.length, null);
    try (RandomAccessFile in = new RandomAccessFile(source, "r");
        Wave one = new Wave(new File(dir, VoiceTracker.FILES[0]));
        Wave two = new Wave(new File(dir, VoiceTracker.FILES[1]));
        Wave three = new Wave(new File(dir, VoiceTracker.FILES[2]));
        Wave rest = new Wave(new File(dir, VoiceTracker.FILES[3]))) {
      long length = in.length() - Wave.HEADER;
      if (length <= 0 || length % 2 != 0) throw new IOException("音频数据不完整");
      in.seek(Wave.HEADER);
      ByteBuffer bytes = ByteBuffer.allocate(2 * Registers.HOP).order(ByteOrder.LITTLE_ENDIAN);
      VoiceTracker tracker = new VoiceTracker();
      Input input =
          new Input() {
            int percent = -1;

            public int read(short[] buffer) throws IOException {
              if (!task.running) throw new InterruptedIOException();
              long offset = in.getFilePointer() - Wave.HEADER;
              tracker.setNotes(guide.at(in, offset / 2));
              int done = (int) (100 * offset / length);
              if (done != percent) {
                progress.update("分析中 " + done + "%");
                percent = done;
              }
              int count = (int) Math.min(buffer.length, (length - offset) / 2);
              in.readFully(bytes.array(), 0, count * 2);
              bytes.asShortBuffer().get(buffer, 0, count);
              return count;
            }
          };
      analysis.process(input, new Registers(tracker), new Wave[] {null, one, two, three, rest});
      return analysis.labels;
    }
  }

  private long process(Input input, Registers registers, Wave[] files)
      throws IOException, JSONException {
    short[] next = new short[Registers.HOP], previous = new short[Registers.HOP];
    int previousCount = 0;
    while (true) {
      int count = input.read(next);
      if (count < 0) throw new IOException("麦克风读取失败 " + count);
      if (registers != null) {
        registers.process(next, count);
        append(files, previous, registers.parts, previousCount);
        short[] swap = previous;
        previous = next;
        next = swap;
        previousCount = count;
      } else append(files, next, null, count);
      if (count == 0) break;
    }
    if (used > 0) analyze(files);
    return samples;
  }

  private void append(Wave[] files, short[] mix, short[][] parts, int count)
      throws IOException, JSONException {
    int offset = 0;
    while (offset < count) {
      int length = Math.min(count - offset, channels[0].length - used);
      for (int i = 0; i < channels.length; i++) {
        System.arraycopy(i == 0 ? mix : parts[i - 1], offset, channels[i], used, length);
      }
      offset += length;
      used += length;
      if (used == channels[0].length) analyze(files);
    }
  }

  static JSONArray frame(long start, JSONArray mix) throws JSONException {
    return new JSONArray()
        .put(start * 1000 / Wave.RATE)
        .put(Recognition.describe(mix, false))
        .put(mix);
  }

  private void analyze(Wave[] files) throws IOException, JSONException {
    // Reserve time for microphone reads, even on slower devices. Offline scans have no limit.
    long deadline = listener == null ? Long.MAX_VALUE : System.nanoTime() + 450_000_000L;
    // A manual split writes only the derived voices. Do not infer a new genre from them.
    JSONArray mix =
        files[0] != null
            ? model.identifyOriginal(channels[0], used, deadline)
            : model.identify(channels[0], used);
    JSONArray frame = frame(samples, mix);
    double power = Polyphony.energy(channels[0], used);
    for (int i = 1; i < channels.length; i++)
      frame.put(model.identify(channels[i], used, deadline, power));
    for (int i = 0; i < channels.length; i++) {
      if (files[i] != null) files[i].write(channels[i], used);
    }
    labels.put(frame);
    samples += used;
    used = 0;
    if (listener != null) {
      listener.update(
          Recognition.withStyle(model.styles, labels.length() - 1, Recognition.display(frame)));
    }
  }
}
