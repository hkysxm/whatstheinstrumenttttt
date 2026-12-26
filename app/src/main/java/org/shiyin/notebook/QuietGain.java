package org.shiyin.notebook;

// Gain for a copy of the signal only. Keep raw recordings and separation masks independent of it.
final class QuietGain {
  static double factor(short[] pcm, int start, int count) {
    double energy = 0;
    int peak = 0;
    for (int i = start; i < start + count; i++) {
      int x = pcm[i];
      energy += x * x;
      peak = Math.max(peak, Math.abs(x));
    }
    if (peak == 0) return 1;
    double rms = Math.sqrt(energy / count);
    // Leave the digital noise floor alone, then gradually allow up to +30 dB.
    double limit = 1 + 31 * Math.max(0, Math.min(1, (rms - 3) / 13));
    return Math.max(1, Math.min(limit, Math.min(2600 / rms, 29000.0 / peak)));
  }
}
