package org.shiyin.notebook;

import android.content.res.AssetManager;
import java.io.*;
import java.nio.*;
import java.util.*;
import org.tensorflow.lite.Interpreter;

// The public ICASSP 2022 model predicts note activity, not instrument identity.
// Only used when splitting a saved track. Buffer neighboring context around each chunk.
final class BasicPitch implements Analysis.Guide, AutoCloseable {
  private static final int RATE = 22050, LENGTH = 43844, STRIDE = 256, CONTEXT = 3600;
  private static final int CHUNK = 24 * Registers.HOP;
  private final Interpreter model;
  private final short[] pcm = new short[32000];
  private final ByteBuffer source =
      ByteBuffer.allocate(pcm.length * 2).order(ByteOrder.LITTLE_ENDIAN);
  private final FloatBuffer input =
      ByteBuffer.allocateDirect(4 * LENGTH).order(ByteOrder.nativeOrder()).asFloatBuffer();
  private final float[][][] notes = new float[1][172][88];
  private final float[] smoothed = new float[88];
  private long chunk = -1;

  BasicPitch(AssetManager assets) throws IOException {
    model = Detector.load(assets, "basic-pitch.tflite");
  }

  private void predict(RandomAccessFile in, long start) throws IOException {
    long saved = in.getFilePointer();
    Arrays.fill(pcm, (short) 0);
    int padding = (int) Math.max(0, -start);
    try {
      in.seek(Wave.HEADER + 2 * Math.max(0, start));
      int count = (int) Math.min(pcm.length - padding, (in.length() - in.getFilePointer()) / 2);
      in.readFully(source.array(), 0, count * 2);
      source.asShortBuffer().get(pcm, padding, count);
    } finally {
      in.seek(saved);
    }
    if (Polyphony.energy(pcm, pcm.length) <= 9.0 * pcm.length) {
      for (float[] frame : notes[0]) Arrays.fill(frame, 0);
      return;
    }
    input.clear();
    for (int i = 0; i < LENGTH; i++) {
      double pos = i * (double) Wave.RATE / RATE;
      int k = (int) pos;
      input.put((float) ((pcm[k] + (pos - k) * (pcm[k + 1] - pcm[k])) / 32768.0));
    }
    input.rewind();
    // Output 1 is "note" in the pinned model. The other outputs are onset and contour.
    model.runForMultipleInputsOutputs(new Object[] {input}, Collections.singletonMap(1, notes));
  }

  @Override
  public float[] at(RandomAccessFile in, long sample) throws IOException {
    long base = sample / CHUNK * CHUNK;
    if (chunk != base) {
      predict(in, base - CONTEXT);
      chunk = base;
    }
    int frame = (int) Math.round((sample - base + CONTEXT) * (double) RATE / (Wave.RATE * STRIDE));
    Arrays.fill(smoothed, 0);
    for (int t = frame - 2; t <= frame + 2; t++)
      for (int i = 0; i < smoothed.length; i++) smoothed[i] += notes[0][t][i] * .2f;
    return smoothed;
  }

  public void close() {
    model.close();
  }
}
