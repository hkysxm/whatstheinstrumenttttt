package org.shiyin.notebook;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ReplacementSpan;
import android.widget.TextView;

// The flute and harp emoji are missing from many Android 8–13 fonts.
final class InstrumentIcons extends ReplacementSpan {
  private final boolean harp;

  private InstrumentIcons(boolean harp) {
    this.harp = harp;
  }

  static void show(TextView view, String text) {
    SpannableString result = new SpannableString(text);
    for (String glyph : new String[] {"🪈", "🪉"}) {
      int start = text.indexOf(glyph);
      if (start == -1 || view.getPaint().hasGlyph(glyph)) continue;
      while (start != -1) {
        int end = start + glyph.length();
        result.setSpan(
            new InstrumentIcons(glyph.equals("🪉")), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        start = text.indexOf(glyph, end);
      }
    }
    view.setText(result);
  }

  @Override
  public int getSize(
      Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt metrics) {
    return Math.round(paint.getTextSize() * 1.15f);
  }

  @Override
  public void draw(
      Canvas canvas,
      CharSequence text,
      int start,
      int end,
      float x,
      int top,
      int y,
      int bottom,
      Paint paint) {
    float size = paint.getTextSize() * 1.15f;
    canvas.save();
    canvas.translate(x, y + (paint.ascent() + paint.descent() - size) / 2);
    canvas.scale(size / 24, size / 24);
    Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    pen.setStrokeCap(Paint.Cap.ROUND);
    if (harp) {
      pen.setColor(0xffb97b24);
      pen.setStrokeWidth(2.6f);
      canvas.drawLines(
          new float[] {4, 4, 9, 21, 9, 21, 14, 21, 13, 21, 21, 3, 21, 3, 12, 7, 12, 7, 4, 4}, pen);
      pen.setColor(paint.getColor());
      pen.setStrokeWidth(1);
      for (int i = 0; i < 3; i++) canvas.drawLine(9 + 3 * i, 8, 9 + 3 * i, 17 - i, pen);
    } else {
      canvas.rotate(-45, 12, 12);
      pen.setColor(0xff65869c);
      canvas.drawRoundRect(0, 9, 24, 15, 1, 1, pen);
      pen.setColor(0xffdee6ec);
      canvas.drawRect(0, 9, 24, 12, pen);
      pen.setColor(0xff253f49);
      for (int k : new int[] {3, 9, 12, 15, 18, 21}) canvas.drawCircle(k, 12, 1.1f, pen);
    }
    canvas.restore();
  }
}
