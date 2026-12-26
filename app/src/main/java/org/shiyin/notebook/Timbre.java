package org.shiyin.notebook;

import java.io.*;
import java.util.Arrays;

// Independent multi-label spectral classifier. Its input features and layer order
// match tools/timbre/ so the phone needs no additional ML runtime.
final class Timbre {
  private static final int SIZE = 1024, HOP = SIZE / 2, BANDS = 93;
  private final int[] band = new int[HOP], ids = new int[18];
  private final double[] window = new double[SIZE],
      real = new double[SIZE],
      imag = new double[SIZE];
  private final double[][] spectrum = new double[29][BANDS];
  private final float[] mean, scale, input = new float[4 * BANDS];
  private final Dense hidden, embedding, output;

  Timbre(InputStream source) throws IOException {
    try (DataInputStream in = new DataInputStream(new BufferedInputStream(source))) {
      if (in.readInt() != input.length
          || in.readInt() != 192
          || in.readInt() != 96
          || in.readInt() != ids.length) throw new IOException("音色模型格式不匹配");
      for (int i = 0; i < ids.length; i++) {
        ids[i] = in.readInt();
        if (!Instruments.NAMES.containsKey(ids[i])) throw new IOException("未知音色");
      }
      mean = read(in, input.length);
      scale = read(in, input.length);
      hidden = new Dense(in, input.length, 192);
      embedding = new Dense(in, 192, 96);
      output = new Dense(in, 96, ids.length);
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

  private static float[] read(DataInputStream in, int count) throws IOException {
    float[] vector = new float[count];
    for (int i = 0; i < count; i++) vector[i] = in.readFloat();
    return vector;
  }

  private static final class Dense {
    final float[] weights, bias, values;

    Dense(DataInputStream in, int size, int count) throws IOException {
      weights = read(in, size * count);
      bias = read(in, count);
      values = new float[count];
    }

    float[] run(float[] x, boolean last) {
      int index = 0;
      for (int i = 0; i < values.length; i++) {
        float sum = bias[i];
        for (float v : x) sum += v * weights[index++];
        values[i] = last ? (float) (1 / (1 + Math.exp(-sum))) : Math.max(0, sum);
      }
      return values;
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
    for (int i = 0; i < input.length; i++) input[i] = (input[i] - mean[i]) / scale[i];
    return output.run(embedding.run(hidden.run(input, false), false), true);
  }

  // Require evidence from YAMNet for either the instrument or its family.
  // A weak disagreement alone must not remove an isolated or strongly supported label.
  void refine(short[] pcm, float[] scores, boolean[] supported) {
    float[] prediction = predict(pcm);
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
