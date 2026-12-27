package org.shiyin.notebook;

import java.io.*;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

// Host tests for the bundled models, gain and separation. No Android runtime required.
public final class AudioChecks {
  private static void check(boolean value, String message) {
    if (!value) throw new AssertionError(message);
  }

  private static void checkGain() {
    short[] pcm = new short[15600];
    for (short level : new short[] {0, 2, 3200, -32768}) {
      Arrays.fill(pcm, level);
      check(QuietGain.factor(pcm, 0, pcm.length) == 1, "unexpected change at level " + level);
    }
    Arrays.fill(pcm, (short) 25);
    check(QuietGain.factor(pcm, 0, pcm.length) == 32, "missing boost");
    pcm[112] = -22000;
    check(QuietGain.factor(pcm, 0, pcm.length) * 22000 <= 29001, "transient overload");
    check(QuietGain.factor(pcm, 113, 100) == 32, "gain outside requested range");
  }

  private static void separate(double... frequencies) {
    Registers split = new Registers(new VoiceTracker());
    short[] signal = new short[Registers.HOP], previous = new short[signal.length];
    double[][] energy = new double[3][frequencies.length];
    for (int hop = 0; hop <= 32; hop++) {
      for (int i = 0; i < signal.length; i++) {
        double t = (hop * signal.length + i) / (double) Wave.RATE;
        double value = 0;
        for (int j = 0; j < frequencies.length; j++) {
          double angle = 2 * Math.PI * frequencies[j] * t;
          value += (1800 - j * 450) * (Math.sin(angle) + .18 * Math.sin(angle * 2));
        }
        signal[i] = (short) Math.round(value);
      }
      split.process(signal, hop == 32 ? 0 : signal.length);
      for (int i = 0; i < signal.length; i++) {
        int sum = 0;
        for (short[] channel : split.parts) sum += channel[i];
        check(sum == previous[i], "residual or timing mismatch");
        if (hop < 3 || hop == 32) continue;
        for (int j = 0; j < frequencies.length; j++) {
          double angle = 2 * Math.PI * frequencies[j] * ((hop - 1) * signal.length + i) / Wave.RATE;
          for (int k = 0; k < 3; k++) energy[k][j] += split.parts[k][i] * Math.sin(angle);
        }
      }
      System.arraycopy(signal, 0, previous, 0, signal.length);
    }
    int used = 0;
    for (int j = 0; j < frequencies.length; j++) {
      int strongest = 0;
      double total = 0;
      for (int k = 0; k < 3; k++) {
        total += Math.abs(energy[k][j]);
        if (energy[k][j] > energy[strongest][j]) strongest = k;
      }
      check((used & (1 << strongest)) == 0, "two pitches in one voice");
      used |= 1 << strongest;
      double captured = energy[strongest][j];
      check(captured > .35 * (1800 - j * 450) * 29 * signal.length, "lost fundamental");
      check(captured > .95 * total, "fundamental leakage");
    }
  }

  private static void checkInstruments() {
    float[] scores = new float[521];
    scores[148] = .004f;
    check(Instruments.select(scores).isEmpty(), "noise label");
    scores[191] = .082f;
    scores[193] = .059f;
    check(
        Instruments.select(scores).equals(Arrays.asList(191, 193)), "weak simultaneous candidates");
    scores[190] = .61f;
    scores[191] = .12f;
    scores[193] = .46f;
    scores[156] = .7f;
    scores[160] = .22f;
    scores[166] = .24f;
    scores[179] = .62f;
    scores[186] = .32f;
    scores[188] = .21f;
    check(
        Instruments.select(scores).equals(Arrays.asList(193, 186, 166, 160, 188, 191)),
        "lost independent instruments or duplicated parent");
    Arrays.fill(scores, 0);
    scores[190] = .23f;
    scores[191] = .08f;
    check(
        Instruments.select(scores).equals(Arrays.asList(191)) && scores[191] == .08f,
        "section evidence changed raw score");
  }

  private static void checkPolyphony() {
    int[] passes = {0};
    short[] pcm = new short[15600];
    for (int i = 0; i < pcm.length; i++) {
      double t = i * 2 * Math.PI / Wave.RATE;
      pcm[i] = (short) (4000 * Math.sin(248 * t) + 2700 * Math.sin(329 * t));
    }
    Polyphony analyzer =
        new Polyphony(
            pcm.length,
            (audio, length) -> {
              float[] scores = new float[521];
              scores[132] = .96f;
              if (passes[0] == 0) {
                scores[190] = .7f;
                scores[193] = .055f;
              } else if (passes[0] == 1) scores[191] = .78f;
              else scores[193] = .13f;
              passes[0]++;
              return scores;
            });
    short[] original = pcm.clone();
    for (int attempt = 0; attempt < 2; attempt++) {
      passes[0] = 0;
      float[] result = analyzer.score(pcm, pcm.length, Long.MAX_VALUE, 0, true);
      check(passes[0] >= 3, "secondary observations missing");
      check(
          Instruments.select(result).equals(Arrays.asList(191, 193)),
          "two independently supported woodwinds");
      check(Arrays.equals(original, pcm), "input modified");
    }
    passes[0] = 0;
    analyzer.score(pcm, pcm.length, Long.MIN_VALUE, 0, true);
    check(passes[0] == 1, "bounded live recognition lost its primary pass");
    double loudMix = Polyphony.energy(pcm, pcm.length) * 2500;
    passes[0] = 0;
    check(
        Instruments.select(analyzer.score(pcm, pcm.length, Long.MAX_VALUE, loudMix, false))
            .isEmpty(),
        "leakage floor");
    check(
        Instruments.select(analyzer.score(pcm, pcm.length, Long.MAX_VALUE, loudMix, true)).size()
            == 2,
        "faint pair lost");
    check(
        Instruments.select(analyzer.score(pcm, pcm.length, Long.MAX_VALUE, loudMix * 8, true))
            .isEmpty(),
        "excess leakage");
    passes[0] = 1;
    Arrays.fill(pcm, (short) 0);
    check(
        Instruments.select(analyzer.score(pcm, pcm.length, Long.MAX_VALUE, 0, true)).isEmpty()
            && passes[0] == 1,
        "label carried into silence");
  }

  private static void checkTimbre() throws java.io.IOException {
    Timbre model = new Timbre(new java.io.FileInputStream("app/src/main/assets/timbre.bin"));
    short[] signal = new short[15600];
    for (int i = 0; i < signal.length; i++) signal[i] = (short) ((i * 659) % 10937 - 4301);
    // Reference probabilities from the Python feature extractor and serialized weights.
    float[] values = model.predict(signal);
    check(
        Math.abs(values[4] - .27772) < .001 && Math.abs(values[14] - .13345) < .001,
        "timbre feature or weight layout");
    float[] scores = new float[521];
    model.refine(values, scores, new boolean[521]);
    check(Instruments.select(scores).isEmpty(), "unsupported timbre label");

    Dynamics dynamics;
    try (java.io.InputStream network =
            new java.io.FileInputStream("app/src/main/assets/fusion.bin");
        java.io.InputStream trees = new java.io.FileInputStream("app/src/main/assets/trees.bin")) {
      dynamics = new Dynamics(network, trees);
    }
    scores[132] = .9f;
    scores[160] = .18f;
    float[] activity = model.dynamics(dynamics, scores);
    check(
        Math.abs(activity[6] - .84245) < .001
            && Math.abs(activity[11] - .17039) < .001
            && Math.abs(activity[2] - .04727) < .001,
        "activity features, weights or tree traversal");

    // Strong evidence of drum components takes precedence over a generic kit.
    float[] predictions = new float[23];
    predictions[0] = .56f;
    predictions[3] = .64f;
    predictions[19] = .38f;
    predictions[20] = .32f;
    predictions[21] = .35f;
    predictions[22] = .31f;
    scores[156] = .68f;
    scores[157] = .52f;
    scores[153] = .12f;
    dynamics.refine(predictions, scores, new boolean[521], scores.clone(), false);
    check(
        Instruments.select(scores).equals(Arrays.asList(137, 148, 163, 167, 160, 166)),
        "ordinary accompaniment missing, duplicated, or confused with synth");
    Arrays.fill(scores, 0);
    Arrays.fill(predictions, 0);
    scores[191] = .51f;
    scores[193] = .07f;
    predictions[11] = .26f;
    dynamics.refine(predictions, scores, new boolean[521], scores.clone(), false);
    check(
        Instruments.select(scores).equals(Arrays.asList(191, 193)),
        "suppressed simultaneous woodwinds");
    Arrays.fill(scores, 0);
    Arrays.fill(predictions, 0);
    scores[138] = .25f;
    scores[186] = .15f;
    predictions[3] = .45f;
    dynamics.refine(predictions, scores, new boolean[521], scores.clone(), false);
    check(
        Instruments.select(scores).equals(Arrays.asList(137, 138, 186)),
        "lost acoustic strings when bass dominated the attack");
    Arrays.fill(scores, 0);
    Arrays.fill(predictions, 0);
    scores[156] = .03125f;
    predictions[21] = .56f;
    dynamics.refine(predictions, scores, new boolean[521], scores.clone(), true);
    check(scores[167] == 0, "faint residual mistaken for hi-hat");
    scores[156] = .22f;
    dynamics.refine(predictions, scores, new boolean[521], scores.clone(), true);
    check(Instruments.select(scores).equals(Arrays.asList(167)), "corroborated faint hi-hat lost");
    Polyphony pipeline =
        new Polyphony(signal.length, (audio, n) -> new float[521], model, dynamics);
    check(
        Instruments.select(pipeline.score(signal, signal.length, Long.MAX_VALUE, 0, true))
            .isEmpty(),
        "nonmusical signal classified by secondary models");
  }

  private static void checkMusicStyle() {
    MusicStyle profile = new MusicStyle();
    int window = 15600;
    float[] scores = new float[521];
    scores[132] = .92f;
    scores[153] = .95f;
    for (int i = 0; i < 7; i++)
      check(profile.update(scores, window).isEmpty(), "genre from synth alone");
    scores[234] = .98f;
    check(profile.update(scores, window).isEmpty(), "genre from one peak");
    scores[234] = 0;
    scores[235] = .07f;
    check(profile.update(scores, window).isEmpty(), "premature genre");
    scores[235] = 0;
    scores[240] = .09f;
    check(profile.update(scores, window).equals("曲风 · 电子"), "missing electronic subgenres");

    Arrays.fill(scores, 0);
    scores[132] = .82f;
    scores[232] = .15f;
    for (int i = 0; i < 4; i++) profile.update(scores, window);
    check(profile.update(scores, window).equals("曲风 · 古典"), "stale genre after change");
    check(profile.update(new float[521], window).isEmpty(), "carried style into silence");
    check(profile.update(scores, window).isEmpty(), "history leaked across pause");
    check(profile.update(scores, 120).isEmpty(), "short tail classification");

    scores[232] = 0;
    scores[211] = .12f;
    scores[214] = .11f;
    for (int i = 0; i < 9; i++) check(profile.update(scores, window).isEmpty(), "ambiguous genre");
    scores[214] = 0;
    scores[24] = .5f;
    for (int i = 0; i < 6; i++) profile.update(scores, window);
    check(profile.update(scores, window).equals("曲风 · 流行　歌声"), "singing replaced genre");
    scores[30] = .44f;
    for (int i = 0; i < 5; i++) profile.update(scores, window);
    check(profile.update(scores, window).equals("曲风 · 流行　疑似合成歌声"), "synthetic voice cue");
    scores[132] = .02f;
    for (int i = 0; i < 8; i++)
      check(profile.update(scores, window).isEmpty(), "classified non-music");

    // Actual quantized outputs from the bundled model on a synthetic electronic pulse.
    float[] raw = new float[521];
    raw[132] = .98f;
    raw[234] = 11 / 256f;
    check(profile.update(raw, window).isEmpty(), "first window");
    check(profile.update(raw, window).isEmpty(), "second window");
    raw[234] = 15 / 256f;
    check(profile.update(raw, window).equals("曲风 · 电子"), "quantized score range");
    raw[234] = 0;
    profile.update(raw, window);
    check(profile.update(raw, window).isEmpty(), "expired genre evidence");
  }

  // These fixtures check the model/ID wiring on known inputs. tools/folk/evaluate.py
  // separately measures recall and false alarms, including the failed examples.
  private static void checkFolk() throws IOException {
    Folk model = new Folk(new FileInputStream("app/src/main/assets/folk.bin"));
    Set<Integer> seen = new HashSet<>();
    try (DataInputStream in =
        new DataInputStream(
            new BufferedInputStream(new FileInputStream("tests/folk-inputs.bin")))) {
      for (int i = 0; i < 32; i++) {
        int expected = in.readInt();
        float[] features = new float[Dynamics.INPUTS];
        for (int j = 0; j < features.length; j++) features[j] = in.readFloat();
        float[] before = features.clone();
        model.classify(features);
        check(Arrays.equals(features, before), "folk changed shared input");
        float[] scores = new float[521];
        boolean[] supported = new boolean[521];
        scores[148] = .57f;
        scores[186] = .13f;
        supported[186] = true;
        float[] augmented = model.augment(scores, supported);
        java.util.List<Integer> result = Instruments.select(augmented);
        check(result.containsAll(Arrays.asList(148, 186)), "lost another instrument");
        if (i < 24) {
          check(
              result.size() == 3 && result.contains(expected) && seen.add(expected),
              "folk candidate " + expected);
          check(augmented[expected] >= .90f, "low confidence");
        } else {
          check(
              expected == -1 && scores == augmented && result.size() == 2,
              "unexpected folk label on control");
        }
      }
      check(in.read() == -1, "trailing feature rows");
    }
    check(seen.contains(142) && seen.contains(143), "old banjo and sitar IDs");
    for (int id = Folk.FIRST; id < Folk.FIRST + Folk.NAMES.length; id++) {
      check(seen.contains(id) && !Folk.icon(id).isEmpty(), "missing ID " + id);
    }
    try {
      new Folk(new ByteArrayInputStream(new byte[8]));
      throw new AssertionError("invalid model accepted");
    } catch (IOException expected) {
      // Wrong model version or invalid header.
    }
  }

  private static void checkRecordingNames() {
    long now = 1800000000000L;
    String title = RecordingNames.defaultTitle(now);
    check(title.matches("录音_[0-9]{8}_[0-9]{6}_[0-9]{3}"), "unsafe date");
    check(!title.equals(RecordingNames.defaultTitle(now + 1)), "lost millisecond precision");
    check(
        RecordingNames.wav("录音 10-01 19:26:52", "原声", "", false).equals("录音 10-01 19_26_52-原声.wav"),
        "legacy colon");
    check(RecordingNames.wav(" ... ", "原声", "", false).equals("录音-原声.wav"), "empty title");
    String wav = RecordingNames.wav("a/\\b:?*\"|<>\t" + "琴🎶".repeat(120), "低音声部", "声线 1", true);
    check(
        !wav.matches(".*[\\\\/:?*\"|<>\\p{Cntrl}].*")
            && wav.endsWith("-低音声部-声线 1-增强.wav")
            && wav.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 240,
        "export name");
  }

  public static void main(String[] args) throws Exception {
    checkRecordingNames();
    checkFolk();
    checkMusicStyle();
    checkTimbre();
    checkInstruments();
    checkPolyphony();
    checkGain();
    separate(83, 129, 187);
    separate(248, 329, 438);
    separate(602, 786, 938);
    System.out.println(
        "PASS recording names, folk timbres, music styles, multi-label scoring, isolation, gain,"
            + " reconstruction and three tones per register");
  }
}
