package org.shiyin.notebook;

import android.media.MediaDataSource;
import java.io.*;
import java.nio.*;

// Seekable view of our PCM WAVs. Playback and export see identical bytes, including after a seek.
final class BoostedWave extends MediaDataSource {
  private static final int BLOCK = Wave.RATE / 4;
  private static final int RAMP = Wave.RATE / 20;
  private final RandomAccessFile file;
  private final long length;
  private final byte[] input = new byte[3 * BLOCK * 2];
  private final short[] pcm = new short[3 * BLOCK];
  private final ByteBuffer output = ByteBuffer.allocate(BLOCK * 2).order(ByteOrder.LITTLE_ENDIAN);
  private long cached = -1;

  BoostedWave(File source) throws IOException {
    file = new RandomAccessFile(source, "r");
    length = file.length();
    if (length < Wave.HEADER || (length & 1) != 0) {
      file.close();
      throw new IOException("录音文件不完整");
    }
  }

  private void load(long pos) throws IOException {
    // Compute both edge gains from neighboring blocks so reads need no playback history.
    long from = Math.max(Wave.HEADER, pos - 2 * BLOCK);
    int start = (int) ((pos - from) / 2);
    int total = (int) Math.min(start + 2 * BLOCK, (length - from) / 2);
    file.seek(from);
    file.readFully(input, 0, total * 2);
    ByteBuffer.wrap(input).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm, 0, total);
    int count = Math.min(BLOCK, total - start);
    double gain = QuietGain.factor(pcm, start, count);
    double left = start == 0 ? gain : Math.min(gain, QuietGain.factor(pcm, 0, start));
    int end = start + count;
    double right = end == total ? gain : Math.min(gain, QuietGain.factor(pcm, end, total - end));
    for (int i = 0; i < count; i++) {
      double factor = gain;
      if (i < RAMP) factor = left + (gain - left) * i / RAMP;
      if (count - i <= RAMP)
        factor = Math.min(factor, right + (gain - right) * (count - i - 1) / RAMP);
      output.putShort(i * 2, (short) Math.round(pcm[start + i] * factor));
    }
    cached = pos;
  }

  @Override
  public synchronized int readAt(long pos, byte[] buffer, int offset, int size) throws IOException {
    if (size == 0) return 0;
    if (pos < 0 || pos >= length) return -1;
    int bytes = (int) Math.min(size, length - pos);
    int used = 0;
    if (pos < Wave.HEADER) {
      used = Math.min(bytes, Wave.HEADER - (int) pos);
      file.seek(pos);
      file.readFully(buffer, offset, used);
    }
    while (used < bytes) {
      int inBlock = (int) ((pos + used - Wave.HEADER) % (BLOCK * 2));
      long start = pos + used - inBlock;
      if (start != cached) load(start);
      int n = Math.min(bytes - used, BLOCK * 2 - inBlock);
      System.arraycopy(output.array(), inBlock, buffer, offset + used, n);
      used += n;
    }
    return bytes;
  }

  void copyTo(OutputStream out) throws IOException {
    byte[] block = new byte[BLOCK * 2];
    for (long pos = 0; pos < length; ) {
      int n = readAt(pos, block, 0, block.length);
      out.write(block, 0, n);
      pos += n;
    }
  }

  @Override
  public long getSize() {
    return length;
  }

  @Override
  public synchronized void close() throws IOException {
    file.close();
  }
}
