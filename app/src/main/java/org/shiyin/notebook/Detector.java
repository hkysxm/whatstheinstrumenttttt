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

  Detector(AssetManager assets, boolean boost) throws IOException {
    this.boost = boost;
    try (AssetFileDescriptor fd = assets.openFd("yamnet.tflite");
        FileInputStream in = new FileInputStream(fd.getFileDescriptor())) {
      model =
          new Interpreter(
              in.getChannel()
                  .map(FileChannel.MapMode.READ_ONLY, fd.getStartOffset(), fd.getDeclaredLength()),
              new Interpreter.Options().setNumThreads(2));
    }
    samples = new float[model.getInputTensor(0).numElements()];
    polyphony = new Polyphony(samples.length, this::predict);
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
