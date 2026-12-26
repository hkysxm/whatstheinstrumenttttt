package org.shiyin.notebook;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.media.MediaPlayer;
import android.media.audiofx.NoiseSuppressor;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;

public final class Studio extends Activity {
  private static final String[] THEMES = {"跟随系统", "浅色模式", "深色模式"};
  private static final int[] NIGHT_MODES = {
    Configuration.UI_MODE_NIGHT_UNDEFINED,
    Configuration.UI_MODE_NIGHT_NO,
    Configuration.UI_MODE_NIGHT_YES
  };
  private SharedPreferences options;
  private int themeIndex;
  private int appliedNight;
  private boolean changeThemeAfterCapture;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private static final String[] BASE_FILES = {"original.wav", "harmonic.wav", "percussion.wav"};
  private static final String[] BASE_NAMES = {"原声", "谐波声部", "打击声部"};
  private File root, current, exportFile;
  private JSONObject info;
  private Session session;
  private MediaPlayer player;
  private LinearLayout page, library, editor;
  private TextView live, title, at, details;
  private JSONArray shownFrame;
  private SeekBar seek;
  private InstrumentBand band;
  private Button record, play, theme;
  private CheckBox suppress, ensemble;
  private Spinner stem;
  private boolean dragging;
  private int position, track;
  private final Runnable tick =
      new Runnable() {
        public void run() {
          if (player != null && player.isPlaying() && !dragging)
            showPosition(player.getCurrentPosition());
          handler.postDelayed(this, 150);
        }
      };

  private int dp(int v) {
    return Math.round(v * getResources().getDisplayMetrics().density);
  }

  private LinearLayout column() {
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    return box;
  }

  private TextView label(LinearLayout parent, String text, int size) {
    TextView v = new TextView(this);
    v.setText(text);
    v.setTextAppearance(android.R.style.TextAppearance_Material_Body1);
    v.setTextSize(size);
    v.setPadding(0, dp(6), 0, dp(4));
    parent.addView(v);
    return v;
  }

  private Button button(LinearLayout parent, String text, Runnable action) {
    Button b = new Button(this);
    b.setText(text);
    parent.addView(b);
    b.setOnClickListener(v -> action.run());
    return b;
  }

  private void message(String text) {
    Toast.makeText(this, text, Toast.LENGTH_LONG).show();
  }

  @Override
  protected void attachBaseContext(Context base) {
    super.attachBaseContext(base);
    options = base.getSharedPreferences("studio", MODE_PRIVATE);
    themeIndex = options.getInt("theme", 0);
    if (themeIndex != 0) {
      Configuration override = new Configuration();
      override.uiMode = NIGHT_MODES[themeIndex];
      applyOverrideConfiguration(override);
    }
  }

  private void chooseTheme() {
    new AlertDialog.Builder(this)
        .setTitle("外观")
        .setSingleChoiceItems(
            THEMES,
            themeIndex,
            (dialog, index) -> {
              dialog.dismiss();
              if (index != themeIndex) {
                options.edit().putInt("theme", index).apply();
                recreate();
              }
            })
        .show();
  }

  @Override
  public void onConfigurationChanged(Configuration config) {
    super.onConfigurationChanged(config);
    if (themeIndex != 0) return;
    boolean changed = appliedNight != (config.uiMode & Configuration.UI_MODE_NIGHT_MASK);
    // Recreating an Activity while capturing would interrupt the microphone.
    if (session != null) changeThemeAfterCapture = changed;
    else if (changed) recreate();
  }

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    root = new File(getFilesDir(), "recordings");
    root.mkdirs();
    ScrollView scroll = new ScrollView(this);
    page = column();
    page.setPadding(dp(20), dp(16), dp(20), dp(36));
    scroll.addView(page);
    setContentView(scroll);
    appliedNight = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
    LinearLayout header = new LinearLayout(this);
    header.setGravity(Gravity.CENTER_VERTICAL);
    page.addView(header);
    TextView heading = label(header, "拾音手记", 28);
    heading.setTypeface(null, Typeface.BOLD);
    heading.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
    theme = button(header, THEMES[themeIndex], this::chooseTheme);
    theme.setContentDescription("外观，" + THEMES[themeIndex]);
    suppress = new CheckBox(this);
    suppress.setEnabled(NoiseSuppressor.isAvailable());
    suppress.setText(suppress.isEnabled() ? "环境降噪（默认原声）" : "原声 · 设备未提供可控降噪");
    page.addView(suppress);
    ensemble = new CheckBox(this);
    ensemble.setText("交响乐模式 · 分析低、中、高声部");
    ensemble.setChecked(options.getBoolean("ensemble", false));
    ensemble.setOnCheckedChangeListener(
        (view, enabled) -> options.edit().putBoolean("ensemble", enabled).apply());
    page.addView(ensemble);
    record = button(page, "开始识别并录音", this::toggleRecord);
    live = label(page, "麦克风待机", 17);
    editor = column();
    page.addView(editor);
    title = label(editor, "", 22);
    at = label(editor, "", 16);
    seek = new SeekBar(this);
    seek.setContentDescription("播放进度与乐器");
    editor.addView(seek);
    band = new InstrumentBand(this);
    band.setPadding(seek.getPaddingLeft(), 0, seek.getPaddingRight(), 0);
    editor.addView(band, new LinearLayout.LayoutParams(-1, dp(6)));
    seek.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onProgressChanged(SeekBar bar, int value, boolean user) {
            if (user) {
              position = value;
              updateLabel();
            }
          }

          public void onStartTrackingTouch(SeekBar b) {
            dragging = true;
          }

          public void onStopTrackingTouch(SeekBar b) {
            dragging = false;
            if (player != null) player.seekTo(position, MediaPlayer.SEEK_CLOSEST);
          }
        });
    details = label(editor, "", 16);
    stem = new Spinner(this);
    editor.addView(stem);
    stem.setOnItemSelectedListener(
        new AdapterView.OnItemSelectedListener() {
          public void onNothingSelected(AdapterView<?> a) {}

          public void onItemSelected(AdapterView<?> a, View v, int index, long id) {
            if (track == index || current == null) return;
            boolean resume = player != null && player.isPlaying();
            if (player != null) position = player.getCurrentPosition();
            closePlayer();
            track = index;
            if (resume) startPlayback();
          }
        });
    play = button(editor, "播放", this::togglePlay);
    button(editor, "重命名", this::rename);
    button(editor, "导出当前声部 WAV", this::export);
    button(editor, "删除录音", this::remove);
    label(page, "录音文件", 23);
    library = column();
    page.addView(library);
    if (state != null && suppress.isEnabled()) suppress.setChecked(state.getBoolean("noise"));
    if (state != null && state.getString("export") != null)
      exportFile = new File(state.getString("export"));
    String selection = state == null ? null : state.getString("selected");
    refresh(selection == null ? null : new File(root, selection));
    if (current != null && current.getName().equals(selection)) {
      track = Math.min(state.getInt("track"), stem.getCount() - 1);
      stem.setSelection(track);
      showPosition(Math.min(state.getInt("position"), seek.getMax()));
      if (state.getBoolean("playing")) startPlayback();
    }
  }

  private void toggleRecord() {
    if (session != null) {
      stopCapture();
      return;
    }
    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
        != PackageManager.PERMISSION_GRANTED) {
      requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, 1);
      return;
    }
    begin();
  }

  @Override
  public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
    super.onRequestPermissionsResult(code, permissions, results);
    if (code == 1 && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) begin();
    else message("识别和录音需要麦克风权限");
  }

  private void begin() {
    closePlayer();
    session = new Session();
    Session task = session;
    boolean noise = suppress.isChecked();
    boolean orchestral = ensemble.isChecked();
    theme.setEnabled(false);
    ensemble.setEnabled(false);
    suppress.setEnabled(false);
    record.setText("停止并保存");
    editor.setVisibility(View.GONE);
    library.setVisibility(View.GONE);
    live.setText("正在打开麦克风…");
    new Thread(
            () -> {
              File saved = null;
              String error = null;
              try {
                saved =
                    task.capture(
                        this,
                        root,
                        noise,
                        orchestral,
                        s ->
                            runOnUiThread(
                                () -> {
                                  if (!isDestroyed()) live.setText(s);
                                }));
              } catch (Exception e) {
                error = e.toString();
              }
              File result = saved;
              String failure = error;
              runOnUiThread(
                  () -> {
                    session = null;
                    if (isDestroyed()) return;
                    live.setText(failure == null ? "录音已保存" : "录音失败 · " + failure);
                    record.setEnabled(true);
                    record.setText("开始识别并录音");
                    theme.setEnabled(true);
                    ensemble.setEnabled(true);
                    suppress.setEnabled(NoiseSuppressor.isAvailable());
                    library.setVisibility(View.VISIBLE);
                    refresh(result);
                    if (changeThemeAfterCapture) recreate();
                  });
            },
            "instrument-capture")
        .start();
  }

  private void stopCapture() {
    if (session != null) {
      session.running = false;
      record.setEnabled(false);
      live.setText("正在保存…");
    }
  }

  private void refresh(File preferred) {
    library.removeAllViews();
    File[] dirs = root.listFiles(f -> f.isDirectory() && !f.getName().startsWith("."));
    List<File> valid = new ArrayList<>();
    if (dirs != null) {
      Arrays.sort(dirs, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
      for (File d : dirs)
        try {
          JSONObject meta = Session.meta(d);
          button(
              library,
              meta.getString("name") + "  ·  " + clock(meta.getInt("duration")),
              () -> select(d));
          valid.add(d);
        } catch (Exception e) {
          label(library, "无法读取录音 " + d.getName(), 14);
        }
    }
    if (valid.isEmpty()) label(library, "暂无录音", 16);
    select(
        valid.contains(preferred)
            ? preferred
            : valid.contains(current) ? current : valid.isEmpty() ? null : valid.get(0));
  }

  private void select(File dir) {
    closePlayer();
    current = dir;
    position = 0;
    track = 0;
    shownFrame = null;
    editor.setVisibility(dir == null ? View.GONE : View.VISIBLE);
    if (dir == null) return;
    try {
      info = Session.meta(dir);
      title.setText(info.getString("name") + " · " + info.optString("mode"));
      seek.setMax(info.getInt("duration"));
      boolean orchestral = info.optBoolean("ensemble");
      List<String> choices = new ArrayList<>(Arrays.asList(BASE_NAMES));
      if (orchestral) Collections.addAll(choices, Registers.NAMES);
      stem.setAdapter(
          new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, choices));
      band.setLabels(info.optJSONArray("labels"), seek.getMax(), orchestral);
      showPosition(0);
    } catch (Exception e) {
      message(e.toString());
      editor.setVisibility(View.GONE);
    }
  }

  private static String clock(int ms) {
    return String.format(Locale.ROOT, "%d:%02d", ms / 60000, ms / 1000 % 60);
  }

  private void updateLabel() {
    JSONArray labels = info.optJSONArray("labels");
    JSONArray frame = null;
    if (labels != null) {
      int lo = 0, hi = labels.length();
      while (lo < hi) {
        int mid = (lo + hi) >>> 1;
        if (labels.optJSONArray(mid).optInt(0) <= position) lo = mid + 1;
        else hi = mid;
      }
      if (lo > 0) frame = labels.optJSONArray(lo - 1);
    }
    band.setPosition(position);
    if (frame != shownFrame || frame == null) {
      shownFrame = frame;
      details.setText(Recognition.display(frame));
    }
    at.setText(clock(position) + " / " + clock(seek.getMax()));
  }

  private void showPosition(int ms) {
    position = ms;
    seek.setProgress(ms);
    updateLabel();
  }

  private void closePlayer() {
    if (player != null) {
      player.release();
      player = null;
    }
    if (play != null) play.setText("播放");
  }

  private void togglePlay() {
    if (player != null && player.isPlaying()) {
      player.pause();
      showPosition(player.getCurrentPosition());
      play.setText("继续播放");
    } else startPlayback();
  }

  private File trackFile() {
    return new File(
        current,
        track < BASE_FILES.length ? BASE_FILES[track] : Registers.FILES[track - BASE_FILES.length]);
  }

  private void startPlayback() {
    try {
      if (player == null) {
        player = new MediaPlayer();
        player.setDataSource(trackFile().getPath());
        player.prepare();
        player.setOnCompletionListener(
            p -> {
              closePlayer();
              showPosition(seek.getMax());
            });
        player.setOnErrorListener(
            (p, w, e) -> {
              closePlayer();
              message("播放失败");
              return true;
            });
      }
      if (position >= seek.getMax()) showPosition(0);
      player.seekTo(position, MediaPlayer.SEEK_CLOSEST);
      player.start();
      play.setText("暂停");
    } catch (Exception e) {
      closePlayer();
      message(e.toString());
    }
  }

  private void rename() {
    EditText field = new EditText(this);
    field.setSingleLine();
    field.setText(info.optString("name"));
    field.selectAll();
    new AlertDialog.Builder(this)
        .setTitle("录音名称")
        .setView(field)
        .setNegativeButton("取消", null)
        .setPositiveButton(
            "保存",
            (d, w) -> {
              String name = field.getText().toString().trim();
              if (name.isEmpty()) return;
              try {
                JSONObject changed = Session.meta(current);
                changed.put("name", name);
                Session.writeMeta(current, changed);
                refresh(current);
              } catch (Exception e) {
                message(e.toString());
              }
            })
        .show();
  }

  private void remove() {
    new AlertDialog.Builder(this)
        .setMessage("删除「" + info.optString("name") + "」及其声部和识别记录？")
        .setNegativeButton("取消", null)
        .setPositiveButton(
            "删除",
            (d, w) -> {
              try {
                closePlayer();
                File hidden = new File(root, ".deleted-" + current.getName());
                Files.move(current.toPath(), hidden.toPath(), StandardCopyOption.ATOMIC_MOVE);
                current = null;
                refresh(null);
                Session.erase(hidden);
              } catch (Exception e) {
                message(e.toString());
              }
            })
        .show();
  }

  private void export() {
    exportFile = trackFile();
    Intent pick =
        new Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("audio/wav")
            .putExtra(
                Intent.EXTRA_TITLE, info.optString("name") + "-" + stem.getSelectedItem() + ".wav");
    startActivityForResult(pick, 2);
  }

  @Override
  protected void onActivityResult(int code, int result, Intent data) {
    super.onActivityResult(code, result, data);
    if (code != 2
        || result != RESULT_OK
        || data == null
        || data.getData() == null
        || exportFile == null) return;
    File source = exportFile;
    Uri target = data.getData();
    exportFile = null;
    new Thread(
            () -> {
              try (OutputStream out = getContentResolver().openOutputStream(target, "wt")) {
                if (out == null) throw new IOException("无法打开目标文件");
                Files.copy(source.toPath(), out);
                runOnUiThread(() -> message("WAV 已导出"));
              } catch (Exception e) {
                runOnUiThread(() -> message(e.toString()));
              }
            })
        .start();
  }

  @Override
  protected void onSaveInstanceState(Bundle b) {
    super.onSaveInstanceState(b);
    b.putBoolean("noise", suppress.isChecked());
    if (current != null) {
      b.putString("selected", current.getName());
      b.putInt("position", position);
      b.putInt("track", track);
      b.putBoolean("playing", player != null && player.isPlaying());
    }
    if (exportFile != null) b.putString("export", exportFile.getPath());
  }

  @Override
  protected void onStart() {
    super.onStart();
    handler.post(tick);
  }

  @Override
  protected void onStop() {
    super.onStop();
    stopCapture();
    handler.removeCallbacks(tick);
    if (player != null) showPosition(player.getCurrentPosition());
    closePlayer();
  }
}
