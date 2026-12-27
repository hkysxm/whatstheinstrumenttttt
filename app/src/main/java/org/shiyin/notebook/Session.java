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
    if (files != null)
      for (File f : files) {
        if (Files.isDirectory(f.toPath(), LinkOption.NOFOLLOW_LINKS)) erase(f);
        else Files.deleteIfExists(f.toPath());
      }
    Files.deleteIfExists(dir.toPath());
  }

  File capture(
      Context context,
      File root,
      boolean suppress,
      boolean ensemble,
      boolean boost,
      Listener listener)
      throws Exception {
    String id = UUID.randomUUID().toString();
    File tmp = new File(root, "." + id), saved = new File(root, id);
    if (!tmp.mkdir()) throw new IOException("无法创建录音目录");
    AudioRecord mic = null;
    NoiseSuppressor effect = null;
    boolean published = false;
    try (Detector model = new Detector(context.getAssets(), boost)) {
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
      Analysis analysis = new Analysis(model, ensemble, listener);
      mic.startRecording();
      if (mic.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING)
        throw new IOException("录音启动失败");
      AudioRecord sourceMic = mic;
      long total =
          analysis.record(tmp, buffer -> running ? sourceMic.read(buffer, 0, buffer.length) : 0);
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
      new TrackAnalysis(model, () -> false, listener)
          .scan(new File(tmp, TrackAnalysis.BASE_FILES[0]), ensemble, false, analysis.labels);
      long now = System.currentTimeMillis();
      JSONObject meta =
          new JSONObject()
              .put("name", "录音 " + android.text.format.DateFormat.format("MM-dd HH:mm:ss", now))
              .put("created", now)
              .put("duration", total * 1000 / Wave.RATE)
              .put("labels", analysis.labels)
              .put("styles", model.styles)
              .put("ensemble", ensemble)
              .put("stemLabels", true)
              .put("boost", boost)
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

  static File details(File source) {
    return new File(source.getParentFile(), source.getName() + ".voices");
  }

  void separate(Context context, File source, boolean boost, Listener listener) throws Exception {
    File tmp = new File(source.getParentFile(), "." + UUID.randomUUID());
    if (!tmp.mkdir()) throw new IOException("无法创建分轨目录");
    try (Detector model = new Detector(context.getAssets(), boost);
        BasicPitch pitch = new BasicPitch(context.getAssets())) {
      JSONArray labels = Analysis.split(source, tmp, model, this, listener, pitch);
      writeMeta(tmp, new JSONObject().put("labels", labels).put("boost", boost));
      if (running)
        Files.move(tmp.toPath(), details(source).toPath(), StandardCopyOption.ATOMIC_MOVE);
    } finally {
      if (tmp.exists()) erase(tmp);
    }
  }

  void reanalyze(Context context, File source, boolean voices, boolean boost, Listener listener)
      throws Exception {
    File dir = voices ? details(source) : source.getParentFile();
    JSONObject info = meta(dir);
    try (Detector model = new Detector(context.getAssets(), boost)) {
      JSONArray frames =
          new TrackAnalysis(model, () -> !running, listener)
              .scan(source, info.optBoolean("ensemble"), voices, null);
      if (!running) return;
      info.put("labels", frames).put("boost", boost);
      if (!voices) info.put("stemLabels", true).put("styles", model.styles);
      writeMeta(dir, info);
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
