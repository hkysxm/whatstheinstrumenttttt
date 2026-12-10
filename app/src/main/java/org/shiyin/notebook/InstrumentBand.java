package org.shiyin.notebook;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import java.util.ArrayList;
import org.json.JSONArray;

final class InstrumentBand extends View {
  private final Paint paint = new Paint();
  private final ArrayList<Integer> starts = new ArrayList<>();
  private final ArrayList<Integer> colors = new ArrayList<>();
  private static final int[] PALETTE = {
    0xff287467, 0xffae6f36, 0xff556fa2, 0xffac668e, 0xff668755, 0xff7471af
  };
  private int duration;

  InstrumentBand(Context context) {
    super(context);
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
  }

  void setLabels(JSONArray frames, int millis) {
    duration = millis;
    starts.clear();
    colors.clear();
    String previous = null;
    if (frames != null)
      for (int i = 0; i < frames.length(); i++) {
        JSONArray frame = frames.optJSONArray(i);
        if (frame == null) continue;
        String name = frame.optString(1);
        if (name.equals(previous)) continue;
        previous = name;
        starts.add(frame.optInt(0));
        colors.add(
            name.equals("未可靠识别")
                ? 0xffc0c5c3
                : PALETTE[Math.floorMod(name.hashCode(), PALETTE.length)]);
      }
    invalidate();
  }

  @Override
  protected void onDraw(Canvas canvas) {
    if (duration <= 0) return;
    float width = getWidth() - getPaddingLeft() - getPaddingRight();
    for (int i = 0; i < starts.size(); i++) {
      float start = getPaddingLeft() + width * starts.get(i) / duration;
      int next = i + 1 < starts.size() ? starts.get(i + 1) : duration;
      paint.setColor(colors.get(i));
      canvas.drawRect(start, 0, getPaddingLeft() + width * next / duration, getHeight(), paint);
    }
  }
}
