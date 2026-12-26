package org.shiyin.notebook;

import java.io.*;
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
    this.model = model;
    this.listener = listener;
    channels = new short[ensemble ? 1 + Registers.FILES.length : 1][model.samples.length];
  }

  long record(File dir, Input input) throws IOException, JSONException {
    boolean ensemble = channels.length > 1;
    Registers registers = ensemble ? new Registers() : null;
    try (Wave original = new Wave(new File(dir, "original.wav"));
        Wave low = ensemble ? new Wave(new File(dir, Registers.FILES[0])) : null;
        Wave middle = ensemble ? new Wave(new File(dir, Registers.FILES[1])) : null;
        Wave high = ensemble ? new Wave(new File(dir, Registers.FILES[2])) : null) {
      Wave[] files = {original, low, middle, high};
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

  private double energy(short[] pcm) {
    double sum = 0;
    for (int i = 0; i < used; i++) sum += pcm[i] * pcm[i];
    return sum;
  }

  private void analyze(Wave[] files) throws IOException, JSONException {
    JSONArray mix = model.identify(channels[0], used);
    JSONArray frame =
        new JSONArray()
            .put(samples * 1000 / Wave.RATE)
            .put(Recognition.describe(mix, false))
            .put(mix);
    // Suppress near-silent leakage below -24 dB relative to the original window.
    double floor = energy(channels[0]) * .004;
    for (int i = 1; i < channels.length; i++) {
      frame.put(energy(channels[i]) > floor ? model.identify(channels[i], used) : new JSONArray());
    }
    for (int i = 0; i < channels.length; i++) files[i].write(channels[i], used);
    labels.put(frame);
    samples += used;
    used = 0;
    listener.update(Recognition.display(frame));
  }
}
