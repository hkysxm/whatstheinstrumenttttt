package org.shiyin.notebook;

import java.io.*;
import java.util.List;

// Pipe only YAMNet calls to the host's LiteRT interpreter. Keep the rest of the app's
// offline recognition pipeline, including gain and additional voice passes, in Java.
final class Benchmark {
  private static final DataInputStream in = new DataInputStream(new BufferedInputStream(System.in));
  private static final DataOutputStream out =
      new DataOutputStream(new BufferedOutputStream(System.out));

  private static float[] predict(short[] audio, int count) {
    try {
      float scale = (float) (QuietGain.factor(audio, 0, count) / 32768);
      out.writeInt(count);
      for (int i = 0; i < count; i++) out.writeFloat(audio[i] * scale);
      out.flush();
      float[] scores = new float[521];
      for (int i = 0; i < scores.length; i++) scores[i] = in.readFloat();
      return scores;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public static void main(String[] args) throws IOException {
    short[] pcm = new short[15600];
    Timbre timbre = new Timbre(new FileInputStream("timbre.bin"));
    Dynamics dynamics;
    try (InputStream network = new FileInputStream("fusion.bin");
        InputStream trees = new FileInputStream("trees.bin")) {
      dynamics = new Dynamics(network, trees, new Folk(new FileInputStream("folk.bin")));
    }
    Polyphony pipeline = new Polyphony(pcm.length, Benchmark::predict, timbre, dynamics);
    while (in.readInt() == pcm.length) {
      for (int i = 0; i < pcm.length; i++) pcm[i] = in.readShort();
      List<Integer> ids =
          Instruments.select(pipeline.score(pcm, pcm.length, Long.MAX_VALUE, 0, true));
      out.writeInt(-ids.size());
      for (int id : ids) out.writeInt(id);
      out.flush();
    }
  }
}
