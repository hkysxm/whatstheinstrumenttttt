package org.shiyin.notebook;

import java.io.*;

// Dense network shared by the multi-label detectors and the folk timbre classifiers.
final class LabelNetwork {
  final int[] ids;
  private final float[] mean, scale;
  private final Dense hidden, embedding, output;
  private final float limit;
  private final boolean categorical;

  LabelNetwork(
      DataInputStream in,
      int width,
      int first,
      int second,
      int classes,
      float limit,
      int[] categories)
      throws IOException {
    this.limit = limit;
    categorical = categories != null;
    ids = new int[classes];
    if (in.readInt() != width
        || in.readInt() != first
        || in.readInt() != second
        || in.readInt() != classes) throw new IOException("音色模型格式不匹配");
    for (int i = 0; i < classes; i++) {
      ids[i] = in.readInt();
      if (categorical ? ids[i] != categories[i] : !Instruments.NAMES.containsKey(ids[i]))
        throw new IOException("未知音色");
    }
    mean = read(in, width);
    scale = read(in, width);
    hidden = new Dense(in, width, first);
    embedding = new Dense(in, first, second);
    output = new Dense(in, second, classes);
  }

  float[] predict(float[] input) {
    for (int i = 0; i < input.length; i++) {
      float value = (input[i] - mean[i]) / scale[i];
      input[i] = Math.max(-limit, Math.min(limit, value));
    }
    float[] values = output.run(embedding.run(hidden.run(input, false), false), true);
    if (categorical) {
      float peak = Float.NEGATIVE_INFINITY;
      for (float value : values) peak = Math.max(peak, value);
      double total = 0;
      for (int i = 0; i < values.length; i++) {
        values[i] = (float) Math.exp(values[i] - peak);
        total += values[i];
      }
      for (int i = 0; i < values.length; i++) values[i] /= total;
    } else {
      for (int i = 0; i < values.length; i++) values[i] = (float) (1 / (1 + Math.exp(-values[i])));
    }
    return values;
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
        values[i] = last ? sum : Math.max(0, sum);
      }
      return values;
    }
  }
}
