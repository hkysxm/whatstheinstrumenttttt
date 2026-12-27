package org.shiyin.notebook;

// Extra observations are made only within the current channel and time window.
// Never propagate a label from an adjacent window, the full mix or a sibling track.
final class Polyphony {
  interface Classifier {
    float[] predict(short[] audio, int length);
  }

  private final short[][] voices;
  private final short[] block = new short[Registers.HOP];
  private final Classifier classifier;
  private final Timbre timbre;
  private final Dynamics dynamics;
  private final Registers split = new Registers(new VoiceTracker());

  Polyphony(int window, Classifier classifier) {
    this(window, classifier, null, null);
  }

  Polyphony(int window, Classifier classifier, Timbre timbre, Dynamics dynamics) {
    this.dynamics = dynamics;
    this.timbre = timbre;
    this.classifier = classifier;
    voices = new short[3][window];
  }

  static double energy(short[] pcm, int length) {
    double sum = 0;
    for (int i = 0; i < length; i++) sum += pcm[i] * pcm[i];
    return sum;
  }

  private int isolate(short[] pcm, int length, double power) {
    split.reset();
    int[] overlaps = new int[voices.length];
    for (int start = 0; start < length + block.length; start += block.length) {
      int count = Math.min(block.length, Math.max(0, length - start));
      if (count > 0) System.arraycopy(pcm, start, block, 0, count);
      split.process(block, count);
      if (start == 0) continue;
      int offset = start - block.length;
      int size = Math.min(length - offset, block.length);
      int simultaneous = 0;
      double floor = power * size / length * .01;
      for (int i = 0; i < voices.length; i++) {
        System.arraycopy(split.parts[i], 0, voices[i], offset, size);
        if (energy(split.parts[i], size) > floor) simultaneous |= 1 << i;
      }
      if (Integer.bitCount(simultaneous) >= 2) {
        for (int i = 0; i < voices.length; i++)
          if ((simultaneous & (1 << i)) != 0) overlaps[i] += size;
      }
    }
    // Require overlapping, audible components, not just two sequential notes.
    int active = 0;
    for (int i = 0; i < voices.length; i++) {
      if (overlaps[i] >= 2 * block.length && energy(voices[i], length) > .15 * .15 * power)
        active |= 1 << i;
    }
    return active;
  }

  private static void dropWeakCandidates(float[] scores) {
    for (int id : Instruments.NAMES.keySet()) {
      if (scores[id] < Instruments.THRESHOLD) scores[id] = 0;
    }
  }

  float[] score(short[] pcm, int count, long deadline, double parentPower, boolean boost) {
    double power = energy(pcm, count);
    // Allow quiet parts down to -40 dB with enhancement. Require both a usable
    // absolute signal and stronger evidence before displaying these faint parts.
    boolean faint = power <= parentPower * .004;
    if (power <= 9.0 * count
        || (faint && (!boost || power <= .0001 * parentPower || power <= 64.0 * count))) {
      return new float[521];
    }
    float[] scores = classifier.predict(pcm, count);
    // Avoid interpreting background speech/noise as a weak musical candidate.
    boolean music = scores[132] >= .10f || scores[133] >= .05f;
    if (!music) {
      for (int id = 156; id <= 173; id++) if (scores[id] >= .03f) music = true;
      if (!music) {
        dropWeakCandidates(scores);
        return scores;
      }
    }
    // Compute both sets of features against this channel before adding voice scores.
    float[] tone = null, activity = null;
    if (timbre != null && count == 15600 && System.nanoTime() < deadline) {
      tone = timbre.predict(pcm);
      if (dynamics != null) activity = timbre.dynamics(dynamics, scores);
    }
    boolean[] supported = new boolean[scores.length];
    if (count >= Wave.RATE / 4 && System.nanoTime() < deadline) {
      int active = isolate(pcm, count, power);
      if (Integer.bitCount(active) >= 2) {
        for (int i = 0; i < voices.length; i++) {
          if ((active & 1 << i) == 0 || System.nanoTime() >= deadline) continue;
          float[] part = classifier.predict(voices[i], count);
          int id = Instruments.strongestInstrument(part);
          if (part[id] >= .30f || (part[id] >= .10f && scores[id] >= .05f)) {
            scores[id] = Math.max(scores[id], part[id]);
            supported[id] = true;
          }
        }
      }
    }
    float[] confirmed = activity == null ? null : scores.clone();
    if (tone != null) timbre.refine(tone, scores, supported);
    if (activity != null) dynamics.refine(activity, scores, supported, confirmed, faint);
    // Suppress weak alternatives to a much stronger, similar timbre. Independently
    // supported instruments (including two instruments in one family) stay visible.
    for (int[] family : FAMILIES) {
      float best = 0;
      for (int i = family[0]; i <= family[1]; i++) best = Math.max(best, scores[i]);
      for (int i = family[0]; i <= family[1]; i++) {
        if (!supported[i] && scores[i] < .2f && scores[i] < .35f * best) scores[i] = 0;
      }
    }
    if (faint) dropWeakCandidates(scores);
    // Votes belong to this full window only. Never reuse them on silence, a short
    // final fragment, an extremely faint separated track or an expired live pass.
    return activity != null && !faint ? dynamics.augment(scores, supported) : scores;
  }

  private static final int[][] FAMILIES = {
    {136, 139}, {148, 150}, {181, 183}, {186, 189}, {191, 193}
  };
}
