package org.shiyin.notebook;

import java.util.Arrays;

// Estimate three simultaneous pitched parts using overlapping 128 ms spectra.
// A partial follows its fundamental even if the partial is in another register.
final class Registers {
  static final String[] NAMES = {"低音声部", "中音声部", "高音声部"};
  static final String[] FILES = {"low.wav", "middle.wav", "high.wav"};
  static final int HOP = 1024;
  private static final int SIZE = 2 * HOP;
  private static final double BIN_HZ = (double) Wave.RATE / SIZE;
  private final double[] window = new double[SIZE],
      real = new double[SIZE],
      imaginary = new double[SIZE];
  private final double[] synthReal = new double[SIZE], synthImag = new double[SIZE];
  private final double[] magnitude = new double[HOP + 1], claimed = new double[HOP + 1];
  private final double[][] masks = new double[NAMES.length][HOP + 1];
  private final double[][] tails = new double[NAMES.length][HOP];
  private final short[] previous = new short[HOP];
  private final VoiceTracker tracker;
  final short[][] parts;

  Registers() {
    this(null);
  }

  Registers(VoiceTracker tracker) {
    this.tracker = tracker;
    parts = new short[tracker == null ? NAMES.length : VoiceTracker.NAMES.length][HOP];
    for (int i = 0; i < SIZE; i++) window[i] = Math.sin(Math.PI * (i + .5) / SIZE);
  }

  void reset() {
    Arrays.fill(previous, (short) 0);
    for (double[] tail : tails) Arrays.fill(tail, 0);
    if (tracker != null) tracker.reset();
  }

  // Output is aligned to the previous hop. Pass a zero-length final block to drain the tail.
  void process(short[] next, int count) {
    for (int i = 0; i < HOP; i++) {
      if (tracker != null) parts[3][i] = previous[i];
      real[i] = previous[i] * window[i];
      previous[i] = i < count ? next[i] : 0;
      real[HOP + i] = previous[i] * window[HOP + i];
    }
    Arrays.fill(imaginary, 0);
    Stems.fft(real, imaginary, false);
    findPartials();
    for (int part = 0; part < masks.length; part++) {
      for (int k = 0; k < SIZE; k++) {
        int bin = Math.min(k, SIZE - k);
        double mask = masks[part][bin];
        double gain = claimed[bin] == 0 ? 0 : mask / claimed[bin];
        synthReal[k] = real[k] * gain;
        synthImag[k] = imaginary[k] * gain;
      }
      Stems.fft(synthReal, synthImag, true);
      for (int i = 0; i < HOP; i++) {
        long value = Math.round(tails[part][i] + synthReal[i] * window[i]);
        parts[part][i] = (short) Math.max(-32768, Math.min(32767, value));
        tails[part][i] = synthReal[HOP + i] * window[HOP + i];
      }
    }
    if (tracker != null) {
      for (int i = 0; i < HOP; i++) {
        int rest = parts[3][i] - parts[0][i] - parts[1][i] - parts[2][i];
        parts[3][i] = (short) Math.max(-32768, Math.min(32767, rest));
      }
    }
  }

  private void findPartials() {
    Arrays.fill(claimed, 0);
    for (double[] mask : masks) Arrays.fill(mask, 0);
    double peak = 0;
    for (int k = 0; k <= HOP; k++) {
      magnitude[k] = Math.hypot(real[k], imaginary[k]);
      peak = Math.max(peak, magnitude[k]);
    }
    if (tracker != null) {
      tracker.separate(magnitude, peak, this);
      return;
    }
    if (peak == 0) return;

    // Visit local peaks from low to high. Skip weak components and harmonics already
    // explained by a lower note. Refine the pitch before projecting upper harmonics.
    for (int k = 5; k * BIN_HZ <= 2100; k++) {
      double a = magnitude[k - 1], b = magnitude[k], c = magnitude[k + 1];
      if (b < peak * .065 || b <= a || b < c || b < 1.25 * claimed[k]) continue;
      double pitch = k + .5 * (c - a) / (2 * b - a - c);
      double hz = pitch * BIN_HZ;
      int part = hz < 220 ? 0 : hz < 523 ? 1 : 2;
      assign(part, pitch, b);
    }
  }

  void assign(int part, double pitch, double b) {
    for (int n = 1; n <= 20 && n * pitch < HOP; n++) {
      double center = n * pitch;
      double radius = 2.5 + center * .009;
      double weight = b / Math.sqrt(n);
      // Avoid assigning a nearby note to a weak or absent overtone.
      if (tracker != null && n > 1) weight = Math.min(weight, magnitude[(int) Math.round(center)]);
      for (int bin = (int) (center - radius) + 1; bin <= HOP && bin < center + radius; bin++) {
        double affinity = weight * (1 - Math.abs(bin - center) / radius);
        masks[part][bin] += affinity;
        claimed[bin] += affinity;
      }
    }
  }
}
