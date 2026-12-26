package org.shiyin.notebook;

import java.io.*;
import java.util.Arrays;

// Causal harmonic/percussive soft mask. All buffers are bounded by the FFT size.
final class Stems {
  private static final int N = 512, H = N / 2;
  private final double[] window = new double[N], re = new double[N], im = new double[N];
  private final double[] tail = new double[H], median = new double[9], mag = new double[H + 1];
  private final double[][] history = new double[7][H + 1];
  private int frames;

  Stems() {
    for (int i = 0; i < N; i++) window[i] = Math.sin(Math.PI * (i + .5) / N);
  }

  static void fft(double[] r, double[] im, boolean inverse) {
    int n = r.length;
    for (int i = 1, j = 0; i < n; i++) {
      int bit = n >> 1;
      while ((j & bit) != 0) {
        j ^= bit;
        bit >>= 1;
      }
      j ^= bit;
      if (i < j) {
        double v = r[i];
        r[i] = r[j];
        r[j] = v;
        v = im[i];
        im[i] = im[j];
        im[j] = v;
      }
    }
    for (int len = 2; len <= n; len *= 2) {
      double angle = (inverse ? 2 : -2) * Math.PI / len, c = Math.cos(angle), s = Math.sin(angle);
      for (int base = 0; base < n; base += len) {
        double wr = 1, wi = 0;
        for (int k = base; k < base + len / 2; k++) {
          int j = k + len / 2;
          double x = r[j] * wr - im[j] * wi, y = r[j] * wi + im[j] * wr;
          r[j] = r[k] - x;
          im[j] = im[k] - y;
          r[k] += x;
          im[k] += y;
          double next = wr * c - wi * s;
          wi = wr * s + wi * c;
          wr = next;
        }
      }
    }
    if (inverse)
      for (int i = 0; i < n; i++) {
        r[i] /= n;
        im[i] /= n;
      }
  }

  private void frame(short[] pcm, short[] harmonic, short[] percussion) {
    for (int i = 0; i < N; i++) re[i] = pcm[i] * window[i];
    Arrays.fill(im, 0);
    fft(re, im, false);
    int slot = frames % history.length, available = Math.min(++frames, history.length);
    for (int k = 0; k <= H; k++) history[slot][k] = mag[k] = Math.hypot(re[k], im[k]);
    for (int k = 0; k <= H; k++) {
      for (int j = 0; j < available; j++) median[j] = history[j][k];
      Arrays.sort(median, 0, available);
      double h = median[available / 2];
      for (int j = 0; j < 9; j++) median[j] = mag[Math.max(0, Math.min(H, k + j - 4))];
      Arrays.sort(median);
      double p = median[4], gain = h * h / (1e-12 + h * h + p * p);
      re[k] *= gain;
      im[k] *= gain;
      if (k > 0 && k < H) {
        re[N - k] *= gain;
        im[N - k] *= gain;
      }
    }
    fft(re, im, true);
    for (int i = 0; i < H; i++) {
      int original = pcm[i];
      int h = (int) Math.round(tail[i] + re[i] * window[i]);
      // Leave headroom in both int16 stems for exact additive reconstruction.
      h =
          Math.max(
              Math.max(-32768, original - 32767), Math.min(Math.min(32767, original + 32768), h));
      harmonic[i] = (short) h;
      percussion[i] = (short) (original - h);
      tail[i] = re[H + i] * window[H + i];
    }
  }

  void split(File dir) throws IOException {
    try (RandomAccessFile in = new RandomAccessFile(new File(dir, "original.wav"), "r");
        Wave h = new Wave(new File(dir, "harmonic.wav"));
        Wave p = new Wave(new File(dir, "percussion.wav"))) {
      in.seek(Wave.HEADER);
      byte[] buf = new byte[2 * H];
      short[] pcm = new short[N], harmonic = new short[H], percussion = new short[H];
      int previous = 0;
      do {
        int count = (int) Math.min(H, (in.length() - in.getFilePointer()) / 2);
        in.readFully(buf, 0, 2 * count);
        Arrays.fill(pcm, H, N, (short) 0);
        for (int i = 0; i < count; i++)
          pcm[H + i] = (short) ((buf[i * 2] & 255) | (buf[i * 2 + 1] << 8));
        frame(pcm, harmonic, percussion);
        h.write(harmonic, previous);
        p.write(percussion, previous);
        System.arraycopy(pcm, H, pcm, 0, H);
        previous = count;
      } while (previous > 0);
    }
  }
}
