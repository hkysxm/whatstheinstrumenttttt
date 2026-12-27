package org.shiyin.notebook;

import java.io.*;
import java.util.Arrays;

// Independent multi-label spectral classifier. Its input features and layer order
// match tools/timbre/ so the phone needs no additional ML runtime.
final class Timbre {
  private static final int SIZE = 1024, HOP = SIZE / 2, BANDS = 93;
  private final int[] band = new int[HOP];
  private final double[] window = new double[SIZE],
      real = new double[SIZE],
      imag = new double[SIZE];
  private final double[][] spectrum = new double[29][BANDS];
  private final float[] input = new float[4 * BANDS];
  private final LabelNetwork model;

  Timbre(InputStream source) throws IOException {
    try (DataInputStream in = new DataInputStream(new BufferedInputStream(source))) {
      model = new LabelNetwork(in, input.length, 192, 96, 18, Float.MAX_VALUE, null);
    }
    for (int i = 0; i < SIZE; i++) window[i] = .5 - .5 * Math.cos(i * 2 * Math.PI / (SIZE - 1));
    int last = -1, current = -1;
    for (int i = 1; i < HOP; i++) {
      int group = (int) (20 * Math.log(1 + i / 20.0) / Math.log(2) + 1e-9);
      if (group != last) current++;
      band[i] = current;
      last = group;
    }
  }

  float[] predict(short[] pcm) {
    double peak = 0;
    for (int frame = 0; frame < spectrum.length; frame++) {
      for (int i = 0; i < SIZE; i++) real[i] = pcm[frame * HOP + i] * window[i];
      Arrays.fill(imag, 0);
      Stems.fft(real, imag, false);
      double[] row = spectrum[frame];
      Arrays.fill(row, 0);
      for (int k = 1; k < HOP; k++) row[band[k]] += real[k] * real[k] + imag[k] * imag[k];
      for (int k = 0; k < BANDS; k++) {
        row[k] = Math.sqrt(row[k]);
        peak = Math.max(peak, row[k]);
      }
    }
    for (int b = 0; b < BANDS; b++) {
      double total = 0, squared = 0, maximum = 0, delta = 0;
      for (int f = 0; f < spectrum.length; f++) {
        double v = Math.log1p(400 * spectrum[f][b] / (peak + 1e-10));
        total += v;
        squared += v * v;
        maximum = Math.max(maximum, v);
        if (f < 6) delta += v;
        if (f >= spectrum.length - 6) delta -= v;
      }
      double average = total / spectrum.length;
      input[b] = (float) average;
      input[b + BANDS] =
          (float) Math.sqrt(Math.max(0, squared / spectrum.length - average * average));
      input[b + BANDS * 2] = (float) maximum;
      input[b + BANDS * 3] = (float) (delta / 6);
    }
    return model.predict(input);
  }

  // Read immediately after predict(), while the current spectrum is available.
  float[] dynamics(Dynamics model, float[] yamnet) {
    return model.predict(spectrum, yamnet);
  }

  // Require evidence from YAMNet for either the instrument or its family.
  // A weak disagreement alone must not remove an isolated or strongly supported label.
  void refine(float[] prediction, float[] scores, boolean[] supported) {
    int[] ids = model.ids;
    int best = Instruments.strongestInstrument(scores);
    for (int i = 0; i < ids.length; i++) {
      int id = ids[i];
      if (prediction[i] >= .5f && (scores[id] >= .01f || scores[family(id)] >= .10f)) {
        scores[id] = Math.max(scores[id], prediction[i]);
        supported[id] = true;
      } else if (prediction[i] < .02f && scores[id] < .20f && !supported[id] && id != best) {
        scores[id] = 0;
      }
    }
  }

  private static int family(int id) {
    if (id <= 139) return 135;
    if (id <= 150) return 147;
    if (id <= 177) return 156;
    if (id <= 183) return 180;
    if (id <= 189) return 184;
    if (id <= 193) return 190;
    return 134;
  }
}
