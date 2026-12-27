package org.shiyin.notebook;

import java.io.*;

// Reuse the timbre spectrum. Measure changes in time as well as average spectral energy
// so that short drum hits remain visible alongside sustained notes.
final class Dynamics {
  static final int BANDS = 31;
  static final int INPUTS = 6 * BANDS + 63;
  private final double[][] amplitude = new double[29][BANDS];
  private final float[] features = new float[INPUTS];

  private final LabelNetwork network;
  private final Folk folk;
  private final Trees[] trees;
  private final float[] predictions = new float[23];

  Dynamics(InputStream neural, InputStream forest) throws IOException {
    this(neural, forest, null);
  }

  Dynamics(InputStream neural, InputStream forest, Folk folk) throws IOException {
    this.folk = folk;
    try (DataInputStream in = new DataInputStream(new BufferedInputStream(neural))) {
      network = new LabelNetwork(in, INPUTS, 160, 80, predictions.length, 6, null);
    }
    trees = new Trees[predictions.length];
    try (DataInputStream in = new DataInputStream(new BufferedInputStream(forest))) {
      if (in.readInt() != INPUTS || in.readInt() != trees.length)
        throw new IOException("时序模型格式不匹配");
      for (int i = 0; i < trees.length; i++) {
        if (in.readInt() != network.ids[i]) throw new IOException("时序模型标签不一致");
        trees[i] = new Trees(in);
      }
    }
  }

  private float[] extract(double[][] spectrum, float[] yamnet) {
    double peak = 0;
    for (int t = 0; t < amplitude.length; t++) {
      double[] row = spectrum[t];
      for (int b = 0; b < BANDS; b++) {
        int i = 3 * b;
        double value =
            Math.sqrt(row[i] * row[i] + row[i + 1] * row[i + 1] + row[i + 2] * row[i + 2]);
        amplitude[t][b] = value;
        peak = Math.max(value, peak);
      }
    }
    for (int b = 0; b < BANDS; b++) {
      double sum = 0,
          squares = 0,
          max = 0,
          rise = -Double.MAX_VALUE,
          fall = -Double.MAX_VALUE,
          flux = 0,
          last = 0;
      int n = amplitude.length;
      for (int t = 0; t < n; t++) {
        double v = Math.log1p(400 * amplitude[t][b] / (peak + 1e-10));
        sum += v;
        squares += v * v;
        max = Math.max(v, max);
        if (t > 0) {
          double diff = v - last;
          rise = Math.max(rise, diff);
          fall = Math.max(fall, -diff);
          flux += Math.abs(diff);
        }
        last = v;
      }
      double avg = sum / n;
      features[b] = (float) avg;
      features[BANDS + b] = (float) Math.sqrt(Math.max(0, squares / n - avg * avg));
      features[2 * BANDS + b] = (float) max;
      features[3 * BANDS + b] = (float) rise;
      features[4 * BANDS + b] = (float) fall;
      features[5 * BANDS + b] = (float) (flux / (n - 1));
    }
    // AudioSet 132..194 covers music, techniques, instrument families and individual instruments.
    for (int id = 132; id <= 194; id++)
      features[6 * BANDS + id - 132] = (float) Math.sqrt(yamnet[id]);
    return features;
  }

  float[] predict(double[][] spectrum, float[] yamnet) {
    float[] x = extract(spectrum, yamnet);
    if (folk != null) folk.classify(x);
    for (int i = 0; i < trees.length; i++) predictions[i] = trees[i].predict(x);
    // The network normalizes its input in place, so the trees must run first.
    float[] neural = network.predict(x);
    for (int i = 0; i < trees.length; i++) predictions[i] = .6f * predictions[i] + .4f * neural[i];
    return predictions;
  }

  float[] augment(float[] scores, boolean[] supported) {
    return folk == null ? scores : folk.augment(scores, supported);
  }

  // YAMNet can recognize these strings even when their attacks vary greatly across
  // recordings. A low dynamics score alone should not veto that prediction.
  private static boolean acousticStrings(int id) {
    return id == 138 || id == 186 || id == 188 || id == 189 || id == 194;
  }

  void refine(
      float[] probabilities,
      float[] scores,
      boolean[] supported,
      float[] confirmed,
      boolean faint) {
    int fallback = Instruments.strongestInstrument(scores);
    float previous = scores[fallback];
    boolean hasSpecificDrum = false;
    for (int i = 0; i < probabilities.length; i++) {
      int id = network.ids[i];
      float p = probabilities[i];
      boolean drum = id == 160 || id == 163 || id == 166 || id == 167;
      // Soft-mask residue can resemble a hi-hat. Only for very faint channels,
      // require strong transient evidence or a corroborating percussion score.
      float threshold = .40f;
      if (drum) {
        threshold = faint && confirmed[156] < .10f && confirmed[id] < .05f ? .60f : .30f;
      }
      if (p >= threshold || (p >= .21f && scores[id] >= .055f)) {
        scores[id] = Math.max(scores[id], p);
        supported[id] = true;
      } else if (!acousticStrings(id)
          && confirmed[id] < .48f
          && (p < .06f || (p < .18f && !supported[id]))) {
        scores[id] = 0;
      }
      if (drum && scores[id] >= Instruments.THRESHOLD) hasSpecificDrum = true;
    }
    if (hasSpecificDrum) scores[157] = 0; // avoid listing drum kit again next to its components
    for (int id : Instruments.NAMES.keySet()) if (scores[id] >= .03f) return;
    scores[fallback] = previous;
  }

  // One binary boosted classifier per instrument. Packed primitive arrays avoid a
  // Java object per node. Child offsets in the file are relative to each root.
  private static final class Trees {
    private final float bias;
    private final int[] roots, feature, left, right;
    private final float[] values;

    Trees(DataInputStream in) throws IOException {
      bias = in.readFloat();
      int n = in.readInt();
      if (n < 1 || n > 95) throw new IOException("时序模型树数量无效");
      roots = new int[n];
      feature = new int[n * 35];
      left = new int[feature.length];
      right = new int[feature.length];
      values = new float[feature.length];
      int node = 0;
      for (int i = 0; i < n; i++) {
        int length = in.readInt();
        if (length < 1 || length > 35) throw new IOException("时序模型节点数无效");
        roots[i] = node;
        for (int j = 0; j < length; j++, node++) {
          feature[node] = in.readInt();
          values[node] = in.readFloat();
          int a = in.readInt(), b = in.readInt();
          if (feature[node] != -1
              && (feature[node] < 0
                  || feature[node] >= INPUTS
                  || a <= j
                  || b <= j
                  || a >= length
                  || b >= length)) throw new IOException("时序模型分支无效");
          left[node] = roots[i] + a;
          right[node] = roots[i] + b;
        }
      }
    }

    float predict(float[] x) {
      double logit = bias;
      for (int node : roots) {
        while (feature[node] >= 0)
          node = x[feature[node]] <= values[node] ? left[node] : right[node];
        logit += values[node];
      }
      return (float) (1 / (1 + Math.exp(-logit)));
    }
  }
}
