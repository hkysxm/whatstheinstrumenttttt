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
  final float[] samples;
  private final float[][] scores = new float[1][521];

  Detector(AssetManager assets) throws IOException {
    try (AssetFileDescriptor fd = assets.openFd("yamnet.tflite");
        FileInputStream in = new FileInputStream(fd.getFileDescriptor())) {
      model =
          new Interpreter(
              in.getChannel()
                  .map(FileChannel.MapMode.READ_ONLY, fd.getStartOffset(), fd.getDeclaredLength()),
              new Interpreter.Options().setNumThreads(2));
    }
    samples = new float[model.getInputTensor(0).numElements()];
  }

  JSONArray identify(short[] pcm, int count) throws JSONException {
    for (int i = 0; i < count; i++) samples[i] = pcm[i] / 32768f;
    Arrays.fill(samples, count, samples.length, 0);
    model.run(samples, scores);
    return Recognition.select(scores[0]);
  }

  public void close() {
    model.close();
  }
}
