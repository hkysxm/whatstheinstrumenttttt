package org.shiyin.notebook;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import java.util.ArrayList;
import org.json.JSONArray;

// One timeline per row in the recognition readout. Scores can change without splitting a label.
final class InstrumentBand extends View {
  private static final int[] DAY = {
    0xff107564, 0xffa66024, 0xff4666a6, 0xffaf537d, 0xff60772f, 0xff7554a9
  };
  private static final int[] NIGHT = {
    0xff60dcc0, 0xffffb470, 0xff86b6ff, 0xffff9ec4, 0xffbfdd77, 0xffc5a4ff
  };
  private final Paint paint = new Paint();
  private final ArrayList<Segment> segments = new ArrayList<>();
  private final boolean dark;
  private final float density;
  private int duration;
  private int rows;
  private int position;

  private static final class Segment {
    final int start, row, color;
    int end;

    Segment(int start, int end, int row, int color) {
      this.start = start;
      this.end = end;
      this.row = row;
      this.color = color;
    }
  }

  InstrumentBand(Context context) {
    super(context);
    dark =
        (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
            == Configuration.UI_MODE_NIGHT_YES;
    density = getResources().getDisplayMetrics().density;
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
  }

  void setLabels(JSONArray frames, int millis, boolean ensemble) {
    duration = millis;
    rows = ensemble ? 4 : 1;
    getLayoutParams().height = Math.round(rows * 9 * density);
    requestLayout();
    segments.clear();
    if (frames != null) {
      for (int row = 0; row < rows; row++) {
        String previous = null;
        Segment last = null;
        for (int i = 0; i < frames.length(); i++) {
          JSONArray frame = frames.optJSONArray(i);
          if (frame == null) continue;
          String label =
              row == 0
                  ? frame.optString(1)
                  : Recognition.describe(frame.optJSONArray(row + 2), false);
          if (label.equals(previous)) continue;
          previous = label;
          int start = frame.optInt(0);
          if (last != null) last.end = start;
          if (label.equals("—")) {
            last = null;
            continue;
          }
          int[] palette = dark ? NIGHT : DAY;
          int color =
              label.equals(Recognition.UNKNOWN)
                  ? (dark ? 0xff707b79 : 0xffb2bcb9)
                  : palette[Math.floorMod(label.hashCode(), palette.length)];
          last = new Segment(start, millis, row, color);
          segments.add(last);
        }
      }
    }
    invalidate();
  }

  void setPosition(int millis) {
    position = millis;
    invalidate();
  }

  @Override
  protected void onDraw(Canvas canvas) {
    if (duration <= 0) return;
    float width = getWidth() - getPaddingLeft() - getPaddingRight();
    float height = getHeight() / (float) rows;
    canvas.translate(getPaddingLeft(), 0);
    paint.setColor(dark ? 0xff2c3936 : 0xffe3e9e7);
    for (int row = 0; row < rows; row++)
      canvas.drawRect(0, row * height, width, (row + 1) * height - 2 * density, paint);
    for (Segment seg : segments) {
      paint.setColor(seg.color);
      canvas.drawRect(
          width * seg.start / duration,
          seg.row * height,
          width * seg.end / duration,
          (seg.row + 1) * height - 2 * density,
          paint);
    }
    float x = width * position / duration;
    paint.setColor(dark ? 0xfff5fffc : 0xff11231f);
    canvas.drawRect(x - density, 0, x + density, getHeight(), paint);
  }
}
