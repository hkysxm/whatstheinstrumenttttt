package org.shiyin.notebook;

import android.content.res.AssetFileDescriptor;
import android.content.res.AssetManager;
import java.io.*;
import java.nio.channels.FileChannel;
import java.util.Arrays;
import org.json.*;
import org.tensorflow.lite.Interpreter;

final class Detector implements AutoCloseable {
  private final Interpreter model;
  private final boolean boost;
  final float[] samples;
  private final Polyphony polyphony;
  private final MusicStyle style = new MusicStyle();
  final JSONArray styles = new JSONArray();

  Detector(AssetManager assets, boolean boost) throws IOException {
    this.boost = boost;
    Timbre timbre = new Timbre(assets.open("timbre.bin"));
    Dynamics dynamics;
    try (InputStream neural = assets.open("fusion.bin");
        InputStream forest = assets.open("trees.bin")) {
      dynamics = new Dynamics(neural, forest, new Folk(assets.open("folk.bin")));
    }
    model = load(assets, "yamnet.tflite");
    samples = new float[model.getInputTensor(0).numElements()];
    polyphony = new Polyphony(samples.length, this::predict, timbre, dynamics);
  }

  static Interpreter load(AssetManager assets, String name) throws IOException {
    try (AssetFileDescriptor fd = assets.openFd(name);
        FileInputStream in = new FileInputStream(fd.getFileDescriptor())) {
      return new Interpreter(
          in.getChannel()
              .map(FileChannel.MapMode.READ_ONLY, fd.getStartOffset(), fd.getDeclaredLength()),
          new Interpreter.Options().setNumThreads(2));
    }
  }

  // Only the original mix advances the style timeline. The genre and singing
  // labels are untouched by Polyphony's instrument refinements.
  JSONArray identifyOriginal(short[] pcm, int count, long deadline) throws JSONException {
    float[] scores = polyphony.score(pcm, count, deadline, 0, boost);
    styles.put(style.update(scores, count));
    return Recognition.select(scores);
  }

  JSONArray identify(short[] pcm, int count) throws JSONException {
    return identify(pcm, count, Long.MAX_VALUE, 0);
  }

  JSONArray identify(short[] pcm, int count, long deadline, double parentPower)
      throws JSONException {
    return Recognition.select(polyphony.score(pcm, count, deadline, parentPower, boost));
  }

  private float[] predict(short[] pcm, int count) {
    float scale = (float) ((boost ? QuietGain.factor(pcm, 0, count) : 1) / 32768);
    for (int i = 0; i < count; i++) samples[i] = pcm[i] * scale;
    Arrays.fill(samples, count, samples.length, 0);
    float[][] scores = new float[1][521];
    model.run(samples, scores);
    return scores[0];
  }

  public void close() {
    model.close();
  }
}
