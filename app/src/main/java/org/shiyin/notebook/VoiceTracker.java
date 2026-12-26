package org.shiyin.notebook;

import java.util.Arrays;

// Track up to three prominent fundamentals within one stem, independent of register.
// The fourth channel retains unassigned sound, including unpitched transients.
final class VoiceTracker {
  static final String[] NAMES = {"声线 1", "声线 2", "声线 3", "其余声音"};
  static final String[] FILES = {"one.wav", "two.wav", "three.wav", "rest.wav"};
  private static final int[][] ORDERS = {
    {0, 1, 2}, {0, 2, 1}, {1, 0, 2}, {1, 2, 0}, {2, 0, 1}, {2, 1, 0}
  };
  private final double[] pitch = new double[3], strength = new double[3], color = new double[3];
  private final double[] lastPitch = new double[3], lastColor = new double[3];
  private final int[] gap = new int[3];

  private float[] notes;

  void setNotes(float[] probabilities) {
    notes = probabilities;
  }

  private float confidence(double bin) {
    if (notes == null) return 0;
    double hz = bin * Wave.RATE / (2 * Registers.HOP);
    int index = (int) Math.round(48 + 12 * Math.log(hz / 440) / Math.log(2));
    return index >= 0 && index < notes.length ? notes[index] : 0;
  }

  void reset() {
    Arrays.fill(lastPitch, 0);
    Arrays.fill(gap, 0);
  }

  void separate(double[] magnitude, double peak, Registers out) {
    Arrays.fill(strength, 0);
    double power = 0;
    for (double m : magnitude) power += m * m;
    // Choose the strongest remaining peak, excluding likely harmonics of an earlier pick.
    double floor = Math.max(.045 * peak, 2.8 * Math.sqrt(power / magnitude.length));
    for (int i = 0; i < 3; i++) {
      double bestPriority = 0;
      for (int k = 5; k < 320; k++) {
        double a = magnitude[k - 1], b = magnitude[k], c = magnitude[k + 1];
        if (b <= floor * (notes == null ? 1 : .5) || b <= a || b < c) continue;
        double p = k + .5 * (c - a) / (2 * b - a - c);
        double evidence = confidence(p);
        if (b <= floor && evidence < .50) continue;
        if (duplicate(i, p, evidence)) continue;
        double harmonics = 0;
        for (int n = 2; n <= 6 && n * p < magnitude.length - 2; n++) {
          int j = (int) Math.round(n * p);
          harmonics += Math.max(magnitude[j], Math.max(magnitude[j - 1], magnitude[j + 1])) / n;
        }
        double score = b + Math.min(b, harmonics);
        // Favor confirmed pitches without changing the spectral mask's amplitude.
        double priority = score * (1 + 3 * evidence);
        if (priority > bestPriority) {
          bestPriority = priority;
          pitch[i] = p;
          strength[i] = score;
          color[i] = harmonics / (b + harmonics);
        }
      }
      if (strength[i] == 0) break;
    }

    // Joint assignment prevents two crossing peaks from taking the same voice.
    int[] best = ORDERS[0];
    double cost = Double.POSITIVE_INFINITY;
    for (int[] order : ORDERS) {
      double sum = 0;
      for (int i = 0; i < 3; i++) {
        if (strength[i] == 0) break;
        int v = order[i];
        sum +=
            lastPitch[v] == 0
                ? .48
                : Math.abs(Math.log(pitch[i] / lastPitch[v]))
                    + .4 * Math.abs(color[i] - lastColor[v])
                    + gap[v] * .04;
      }
      if (sum < cost) {
        best = order;
        cost = sum;
      }
    }
    for (int v = 0; v < 3; v++) if (++gap[v] > 5) lastPitch[v] = 0;
    for (int i = 0; i < 3 && strength[i] > 0; i++) {
      int v = best[i];
      lastPitch[v] = pitch[i];
      lastColor[v] = color[i];
      gap[v] = 0;
      out.assign(v, pitch[i], strength[i]);
    }
  }

  private boolean duplicate(int count, double p, double evidence) {
    for (int i = 0; i < count; i++) {
      double multiple = Math.round(p / pitch[i]);
      if (multiple >= 2 && evidence >= .60 && confidence(pitch[i]) >= .50) continue;
      if (multiple >= 1 && Math.abs(p - multiple * pitch[i]) < 1.65 + .009 * p) return true;
    }
    return false;
  }
}
