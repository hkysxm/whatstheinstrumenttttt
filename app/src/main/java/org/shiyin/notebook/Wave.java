package org.shiyin.notebook;

import java.io.*;
import java.nio.*;

final class Wave implements AutoCloseable {
  static final int HEADER = 44;
  static final int RATE = 16000;
  private final RandomAccessFile out;
  private byte[] buffer = new byte[0];

  Wave(File path) throws IOException {
    out = new RandomAccessFile(path, "rw");
    out.setLength(0);
    out.write(new byte[HEADER]);
  }

  void write(short[] samples, int count) throws IOException {
    if (out.length() + 2L * count > Integer.MAX_VALUE) throw new IOException("已达单次录音上限");
    if (buffer.length < count * 2) buffer = new byte[count * 2];
    ByteBuffer.wrap(buffer).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(samples, 0, count);
    out.write(buffer, 0, count * 2);
  }

  public void close() throws IOException {
    try {
      int n = (int) out.length() - HEADER;
      ByteBuffer h = ByteBuffer.allocate(HEADER).order(ByteOrder.LITTLE_ENDIAN);
      h.putInt(0x46464952)
          .putInt(36 + n)
          .putInt(0x45564157)
          .putInt(0x20746d66)
          .putInt(16)
          .putShort((short) 1)
          .putShort((short) 1)
          .putInt(RATE)
          .putInt(2 * RATE)
          .putShort((short) 2)
          .putShort((short) 16)
          .putInt(0x61746164)
          .putInt(n);
      out.seek(0);
      out.write(h.array());
    } finally {
      out.close();
    }
  }
}
