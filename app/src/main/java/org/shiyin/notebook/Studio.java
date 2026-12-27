package org.shiyin.notebook;

import static org.shiyin.notebook.TrackAnalysis.BASE_FILES;
import static org.shiyin.notebook.TrackAnalysis.BASE_NAMES;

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
  private File root, current, exportFile;
  private JSONObject info;
  private Session session, separating;
  private JSONArray timeline;
  private String[] timelineNames;
  private int selectedRow;
  private int voice;
  private boolean separated;
  private MediaPlayer player;
  private BoostedWave playbackSource;
  private boolean exportBoost;
  private LinearLayout page, library, editor, controls;
  private TextView live, title, at, details, libraryTitle;
  private JSONArray shownFrame;
  private SeekBar seek;
  private InstrumentBand band;
  private Button record, play, theme, split, exportButton;
  private CheckBox suppress, ensemble, boost;
  private Spinner stem, voices;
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
    if (session != null || separating != null) changeThemeAfterCapture = changed;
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
    suppress.setText("环境降噪");
    if (!suppress.isEnabled()) suppress.setVisibility(View.GONE);
    page.addView(suppress);
    ensemble = new CheckBox(this);
    ensemble.setText("交响乐分轨（低、中、高音）");
    ensemble.setChecked(options.getBoolean("ensemble", false));
    ensemble.setOnCheckedChangeListener(
        (view, enabled) -> options.edit().putBoolean("ensemble", enabled).apply());
    page.addView(ensemble);
    boost = new CheckBox(this);
    boost.setText("小音量增强");
    boost.setChecked(options.getBoolean("boost", true));
    boost.setOnCheckedChangeListener(
        (view, enabled) -> {
          options.edit().putBoolean("boost", enabled).apply();
          updateExportButton();
          boolean resume = pauseForChange();
          if (resume) startPlayback();
        });
    page.addView(boost);
    record = button(page, "开始录音", this::toggleRecord);
    live = label(page, "", 17);
    live.setVisibility(View.GONE);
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
    LinearLayout menus = new LinearLayout(this);
    editor.addView(menus);
    stem = new Spinner(this);
    stem.setContentDescription("声部");
    menus.addView(stem, new LinearLayout.LayoutParams(0, -2, 1));
    voices = new Spinner(this);
    voices.setContentDescription("分轨");
    menus.addView(voices, new LinearLayout.LayoutParams(0, -2, 1));
    voices.setOnItemSelectedListener(
        new AdapterView.OnItemSelectedListener() {
          public void onNothingSelected(AdapterView<?> a) {}

          public void onItemSelected(AdapterView<?> a, View v, int index, long id) {
            if (!separated || voice == index || current == null) return;
            boolean resume = pauseForChange();
            voice = index;
            shownFrame = null;
            updateLabel();
            if (resume) startPlayback();
          }
        });
    stem.setOnItemSelectedListener(
        new AdapterView.OnItemSelectedListener() {
          public void onNothingSelected(AdapterView<?> a) {}

          public void onItemSelected(AdapterView<?> a, View v, int index, long id) {
            if (track == index || current == null) return;
            boolean resume = pauseForChange();
            track = index;
            loadVoices(0);
            if (resume) startPlayback();
          }
        });
    split = button(editor, "细分声部并识别乐器", this::toggleSplit);
    controls = column();
    editor.addView(controls);
    LinearLayout listen = new LinearLayout(this), manage = new LinearLayout(this);
    controls.addView(listen);
    controls.addView(manage);
    play = button(listen, "播放", this::togglePlay);
    exportButton = button(listen, "", this::export);
    updateExportButton();
    button(manage, "重命名", this::rename);
    button(manage, "删除录音", this::remove);
    for (LinearLayout row : new LinearLayout[] {listen, manage}) {
      for (int i = 0; i < row.getChildCount(); i++)
        row.getChildAt(i).setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
    }
    button(controls, "重新识别", () -> analyze(true));
    libraryTitle = label(page, "录音文件", 23);
    library = column();
    page.addView(library);
    if (state != null && suppress.isEnabled()) suppress.setChecked(state.getBoolean("noise"));
    if (state != null && state.getString("export") != null) {
      exportFile = new File(state.getString("export"));
      exportBoost = state.getBoolean("exportBoost");
    }
    String selection = state == null ? null : state.getString("selected");
    refresh(selection == null ? null : new File(root, selection));
    if (current != null && current.getName().equals(selection)) {
      track = Math.min(state.getInt("track"), stem.getCount() - 1);
      stem.setSelection(track);
      loadVoices(state.getInt("voice"));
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
    boolean enhance = boost.isChecked();
    boost.setEnabled(false);
    theme.setEnabled(false);
    ensemble.setEnabled(false);
    suppress.setEnabled(false);
    record.setText("停止并保存");
    editor.setVisibility(View.GONE);
    library.setVisibility(View.GONE);
    libraryTitle.setVisibility(View.GONE);
    live.setVisibility(View.VISIBLE);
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
                        enhance,
                        s ->
                            runOnUiThread(
                                () -> {
                                  if (!isDestroyed()) InstrumentIcons.show(live, s);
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
                    live.setVisibility(View.GONE);
                    if (failure != null) message("录音失败 · " + failure);
                    record.setEnabled(true);
                    record.setText("开始录音");
                    theme.setEnabled(true);
                    ensemble.setEnabled(true);
                    boost.setEnabled(true);
                    suppress.setEnabled(NoiseSuppressor.isAvailable());
                    library.setVisibility(View.VISIBLE);
                    libraryTitle.setVisibility(View.VISIBLE);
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
      title.setText(info.getString("name"));
      seek.setMax(info.getInt("duration"));
      boolean orchestral = info.optBoolean("ensemble");
      List<String> choices = new ArrayList<>(Arrays.asList(BASE_NAMES));
      if (orchestral) Collections.addAll(choices, Registers.NAMES);
      stem.setAdapter(
          new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, choices));
      loadVoices(0);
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
    JSONArray labels = timeline;
    JSONArray frame = null;
    int index = -1;
    if (labels != null) {
      int lo = 0, hi = labels.length();
      while (lo < hi) {
        int mid = (lo + hi) >>> 1;
        if (labels.optJSONArray(mid).optInt(0) <= position) lo = mid + 1;
        else hi = mid;
      }
      if (lo > 0) {
        index = lo - 1;
        frame = labels.optJSONArray(index);
      }
    }
    band.setPosition(position);
    if (frame != shownFrame || frame == null) {
      shownFrame = frame;
      String text =
          separated
              ? Recognition.display(frame, stemName(), VoiceTracker.NAMES, voice)
              : Recognition.display(frame, "原声", timelineNames, selectedRow);
      if (!separated && selectedRow < 0) text = stemName() + " · 请重新识别";
      // Stem and voice rows share the original recording's time intervals.
      InstrumentIcons.show(
          details, Recognition.withStyle(info.optJSONArray("styles"), index, text));
    }
    at.setText(clock(position) + " / " + clock(seek.getMax()));
  }

  private void showPosition(int ms) {
    position = ms;
    seek.setProgress(ms);
    updateLabel();
  }

  private boolean pauseForChange() {
    if (player == null) return false;
    boolean resume = player.isPlaying();
    if (resume) showPosition(player.getCurrentPosition());
    closePlayer();
    return resume;
  }

  private void closePlayer() {
    if (player != null) {
      player.release();
      player = null;
    }
    if (playbackSource != null) {
      try {
        playbackSource.close();
      } catch (IOException ignored) {
      }
      playbackSource = null;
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

  private String stemName() {
    return track < BASE_NAMES.length
        ? BASE_NAMES[track]
        : Registers.NAMES[track - BASE_NAMES.length];
  }

  private File sourceFile() {
    return new File(
        current,
        track < BASE_FILES.length ? BASE_FILES[track] : Registers.FILES[track - BASE_FILES.length]);
  }

  private File trackFile() {
    File source = sourceFile();
    return voice == 0 ? source : new File(Session.details(source), VoiceTracker.FILES[voice - 1]);
  }

  private void loadVoices(int selection) {
    File dir = Session.details(sourceFile());
    separated = false;
    voice = 0;
    timeline = info.optJSONArray("labels");
    timelineNames = TrackAnalysis.names(info.optBoolean("ensemble"), info.optBoolean("stemLabels"));
    selectedRow = track == 0 ? 0 : Arrays.asList(timelineNames).indexOf(stemName()) + 1;
    if (track != 0 && selectedRow == 0) selectedRow = -1;
    int rows = 1 + timelineNames.length;
    if (dir.isDirectory()) {
      try {
        JSONArray frames = Session.meta(dir).getJSONArray("labels");
        for (String file : VoiceTracker.FILES) {
          if (!new File(dir, file).isFile()) throw new IOException("分轨文件缺失");
        }
        timeline = frames;
        rows = 1 + VoiceTracker.NAMES.length;
        List<String> menu = new ArrayList<>();
        menu.add("全部");
        Collections.addAll(menu, VoiceTracker.NAMES);
        voice = Math.max(0, Math.min(selection, menu.size() - 1));
        voices.setAdapter(
            new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, menu));
        voices.setSelection(voice);
        separated = true;
      } catch (Exception e) {
        message("无法读取分轨，可移除后重新分析");
      }
    }
    voices.setVisibility(separated ? View.VISIBLE : View.GONE);
    split.setText(dir.isDirectory() ? "移除当前分轨" : "细分声部并识别乐器");
    band.setLabels(separated || selectedRow >= 0 ? timeline : null, seek.getMax(), rows);
    shownFrame = null;
    updateLabel();
  }

  private void toggleSplit() {
    if (separating != null) {
      separating.running = false;
      split.setEnabled(false);
      split.setText("正在取消…");
      return;
    }
    File source = sourceFile();
    File directory = Session.details(source);
    if (directory.isDirectory()) {
      new AlertDialog.Builder(this)
          .setMessage("移除「" + stemName() + "」的分轨和分析结果？原录音和其他声部会保留。")
          .setNegativeButton("取消", null)
          .setPositiveButton(
              "移除",
              (dialog, which) -> {
                pauseForChange();
                try {
                  Session.erase(directory);
                } catch (IOException e) {
                  message(e.toString());
                }
                loadVoices(0);
              })
          .show();
      return;
    }
    analyze(false);
  }

  private void analyze(boolean rescan) {
    pauseForChange();
    boolean enhance = boost.isChecked();
    boolean detail = separated;
    File source = rescan && !detail ? new File(current, BASE_FILES[0]) : sourceFile();
    Session task = new Session();
    separating = task;
    setAnalyzing(true);
    split.setText("分析中 · 取消");
    Session.Listener progress =
        text ->
            runOnUiThread(
                () -> {
                  if (!isDestroyed() && task.running && separating == task)
                    split.setText(text + " · 取消");
                });
    new Thread(
            () -> {
              String failure = null;
              try {
                if (rescan)
                  task.reanalyze(getApplicationContext(), source, detail, enhance, progress);
                else task.separate(getApplicationContext(), source, enhance, progress);
              } catch (Exception e) {
                if (task.running) failure = e.toString();
              }
              String error = failure;
              runOnUiThread(
                  () -> {
                    separating = null;
                    if (isDestroyed()) return;
                    setAnalyzing(false);
                    if (error != null) message("分析失败 · " + error);
                    if (rescan && !detail) {
                      try {
                        info = Session.meta(current);
                      } catch (Exception e) {
                        message(e.toString());
                      }
                    }
                    loadVoices(voice);
                    if (changeThemeAfterCapture) recreate();
                  });
            },
            "voice-analysis")
        .start();
  }

  private void setAnalyzing(boolean busy) {
    for (View v : new View[] {theme, record, boost, stem, voices}) v.setEnabled(!busy);
    controls.setVisibility(busy ? View.GONE : View.VISIBLE);
    library.setVisibility(busy ? View.GONE : View.VISIBLE);
    libraryTitle.setVisibility(library.getVisibility());
    split.setEnabled(true);
  }

  @Override
  protected void onDestroy() {
    if (separating != null) separating.running = false;
    super.onDestroy();
  }

  private void startPlayback() {
    try {
      if (player == null) {
        player = new MediaPlayer();
        if (boost.isChecked()) {
          playbackSource = new BoostedWave(trackFile());
          player.setDataSource(playbackSource);
        } else player.setDataSource(trackFile().getPath());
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

  private void updateExportButton() {
    exportButton.setText(boost.isChecked() ? "导出增强 WAV" : "导出 WAV");
  }

  private void export() {
    exportFile = trackFile();
    exportBoost = boost.isChecked();
    Intent pick =
        new Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("audio/wav")
            .putExtra(
                Intent.EXTRA_TITLE,
                info.optString("name")
                    + "-"
                    + stemName()
                    + (voice > 0 ? "-" + VoiceTracker.NAMES[voice - 1] : "")
                    + (exportBoost ? "-增强" : "")
                    + ".wav");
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
    boolean enhance = exportBoost;
    Uri target = data.getData();
    exportFile = null;
    new Thread(
            () -> {
              try (OutputStream out = getContentResolver().openOutputStream(target, "wt")) {
                if (out == null) throw new IOException("无法打开目标文件");
                if (enhance) {
                  try (BoostedWave wave = new BoostedWave(source)) {
                    wave.copyTo(out);
                  }
                } else Files.copy(source.toPath(), out);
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
      b.putInt("voice", voice);
      b.putBoolean("playing", player != null && player.isPlaying());
    }
    if (exportFile != null) {
      b.putString("export", exportFile.getPath());
      b.putBoolean("exportBoost", exportBoost);
    }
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
