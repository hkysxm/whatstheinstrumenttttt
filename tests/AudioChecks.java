package org.shiyin.notebook;

import java.util.Arrays;

// Fixed tones exercise the separation and gain without a device or model files.
public final class AudioChecks {
  private static void check(boolean value, String message) {
    if (!value) throw new AssertionError(message);
  }

  private static void checkGain() {
    short[] pcm = new short[15600];
    for (short level : new short[] {0, 2, 3200, -32768}) {
      Arrays.fill(pcm, level);
      check(QuietGain.factor(pcm, 0, pcm.length) == 1, "unexpected change at level " + level);
    }
    Arrays.fill(pcm, (short) 25);
    check(QuietGain.factor(pcm, 0, pcm.length) == 32, "missing boost");
    pcm[112] = -22000;
    check(QuietGain.factor(pcm, 0, pcm.length) * 22000 <= 29001, "transient overload");
    check(QuietGain.factor(pcm, 113, 100) == 32, "gain outside requested range");
  }

  private static void separate(double... frequencies) {
    Registers split = new Registers(new VoiceTracker());
    short[] signal = new short[Registers.HOP], previous = new short[signal.length];
    double[][] energy = new double[3][frequencies.length];
    for (int hop = 0; hop <= 32; hop++) {
      for (int i = 0; i < signal.length; i++) {
        double t = (hop * signal.length + i) / (double) Wave.RATE;
        double value = 0;
        for (int j = 0; j < frequencies.length; j++) {
          double angle = 2 * Math.PI * frequencies[j] * t;
          value += (1800 - j * 450) * (Math.sin(angle) + .18 * Math.sin(angle * 2));
        }
        signal[i] = (short) Math.round(value);
      }
      split.process(signal, hop == 32 ? 0 : signal.length);
      for (int i = 0; i < signal.length; i++) {
        int sum = 0;
        for (short[] channel : split.parts) sum += channel[i];
        check(sum == previous[i], "residual or timing mismatch");
        if (hop < 3 || hop == 32) continue;
        for (int j = 0; j < frequencies.length; j++) {
          double angle = 2 * Math.PI * frequencies[j] * ((hop - 1) * signal.length + i) / Wave.RATE;
          for (int k = 0; k < 3; k++) energy[k][j] += split.parts[k][i] * Math.sin(angle);
        }
      }
      System.arraycopy(signal, 0, previous, 0, signal.length);
    }
    int used = 0;
    for (int j = 0; j < frequencies.length; j++) {
      int strongest = 0;
      double total = 0;
      for (int k = 0; k < 3; k++) {
        total += Math.abs(energy[k][j]);
        if (energy[k][j] > energy[strongest][j]) strongest = k;
      }
      check((used & (1 << strongest)) == 0, "two pitches in one voice");
      used |= 1 << strongest;
      double captured = energy[strongest][j];
      check(captured > .35 * (1800 - j * 450) * 29 * signal.length, "lost fundamental");
      check(captured > .95 * total, "fundamental leakage");
    }
  }

  public static void main(String[] args) {
    checkGain();
    separate(83, 129, 187);
    separate(248, 329, 438);
    separate(602, 786, 938);
    System.out.println("PASS gain, reconstruction and three simultaneous tones per register");
  }
}
