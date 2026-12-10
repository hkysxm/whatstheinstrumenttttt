package org.shiyin.notebook;

import android.content.Context;
import android.media.*;
import android.media.audiofx.NoiseSuppressor;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;

final class Session {
  interface Listener {
    void update(String label);
  }

  volatile boolean running = true;

  static void erase(File dir) throws IOException {
    File[] files = dir.listFiles();
    if (files != null) for (File f : files) Files.deleteIfExists(f.toPath());
    Files.deleteIfExists(dir.toPath());
  }

  File capture(Context context, File root, boolean suppress, Listener listener) throws Exception {
    String id = UUID.randomUUID().toString();
    File tmp = new File(root, "." + id), saved = new File(root, id);
    if (!tmp.mkdir()) throw new IOException("无法创建录音目录");
    AudioRecord mic = null;
    NoiseSuppressor effect = null;
    boolean published = false;
    try (Detector model = new Detector(context.getAssets())) {
      AudioManager manager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
      boolean raw =
          "true"
              .equals(manager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED));
      int source =
          !suppress && raw
              ? MediaRecorder.AudioSource.UNPROCESSED
              : MediaRecorder.AudioSource.VOICE_RECOGNITION;
      int min =
          AudioRecord.getMinBufferSize(
              Wave.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
      mic =
          new AudioRecord(
              source,
              Wave.RATE,
              AudioFormat.CHANNEL_IN_MONO,
              AudioFormat.ENCODING_PCM_16BIT,
              Math.max(model.samples.length * 8, min));
      if (mic.getState() != AudioRecord.STATE_INITIALIZED) throw new IOException("无法打开麦克风");
      if (NoiseSuppressor.isAvailable()) effect = NoiseSuppressor.create(mic.getAudioSessionId());
      if (effect != null) effect.setEnabled(suppress);
      String mode = effect != null && effect.getEnabled() ? "系统降噪" : "原声";
      if (suppress && !"系统降噪".equals(mode)) listener.update("设备未开启降噪，使用原声");
      long total = 0;
      JSONArray tags = new JSONArray();
      short[] pcm = new short[model.samples.length];
      mic.startRecording();
      if (mic.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING)
        throw new IOException("录音启动失败");
      try (Wave out = new Wave(new File(tmp, "original.wav"))) {
        int used = 0;
        while (running) {
          int n = mic.read(pcm, used, Math.min(1024, pcm.length - used));
          if (n <= 0) throw new IOException("麦克风读取失败 " + n);
          used += n;
          if (used == pcm.length || !running) {
            String label = model.identify(pcm, used);
            tags.put(new JSONArray().put(total * 1000 / Wave.RATE).put(label));
            out.write(pcm, used);
            total += used;
            used = 0;
            listener.update(label);
          }
        }
        if (used > 0) {
          tags.put(new JSONArray().put(total * 1000 / Wave.RATE).put(model.identify(pcm, used)));
          out.write(pcm, used);
          total += used;
        }
      }
      mic.stop();
      if (effect != null) {
        effect.release();
        effect = null;
      }
      mic.release();
      mic = null;
      if (total == 0) throw new IOException("未采集到音频");
      listener.update("正在保存声部…");
      new Stems().split(tmp);
      long now = System.currentTimeMillis();
      JSONObject meta =
          new JSONObject()
              .put("name", "录音 " + android.text.format.DateFormat.format("MM-dd HH:mm:ss", now))
              .put("created", now)
              .put("duration", total * 1000 / Wave.RATE)
              .put("labels", tags)
              .put("mode", mode);
      writeMeta(tmp, meta);
      Files.move(tmp.toPath(), saved.toPath(), StandardCopyOption.ATOMIC_MOVE);
      published = true;
      return saved;
    } finally {
      if (effect != null) effect.release();
      if (mic != null) mic.release();
      if (!published) erase(tmp);
    }
  }

  static JSONObject meta(File dir) throws Exception {
    return new JSONObject(
        new String(Files.readAllBytes(new File(dir, "info.json").toPath()), "UTF-8"));
  }

  static void writeMeta(File dir, JSONObject info) throws Exception {
    Path tmp = new File(dir, "info.tmp").toPath();
    Files.write(tmp, info.toString().getBytes("UTF-8"));
    Files.move(
        tmp,
        new File(dir, "info.json").toPath(),
        StandardCopyOption.ATOMIC_MOVE,
        StandardCopyOption.REPLACE_EXISTING);
  }
}
