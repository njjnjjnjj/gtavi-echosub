package com.gtaviradio.subtitles.tv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.MetricAffectingSpan;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import com.gtaviradio.subtitles.tv.CaptionAppearance.Option;

final class CaptionView extends View {
    private static final int PRIMARY_COLOR = 0xffffffff;
    private static final int SOURCE_COLOR = 0xffe5e5e5;
    private static final int OUTLINE_COLOR = 0xff080808;
    private static final String FONT = "fonts/NotoSansSC.ttf";
    private static Typeface medium;
    private static Typeface bold;
    private final TextPaint primaryPaint;
    private final TextPaint sourcePaint;
    private StaticLayout primary;
    private StaticLayout source;
    private TvCaption cue;
    private CaptionAppearance appearance;
    private float scale;
    private final Paint background = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Paint highlight;

    void enableHudHighlight() {
        highlight = new Paint(Paint.ANTI_ALIAS_FLAG);
    }

    CaptionView(Context context) {
        super(context);
        // Only built on the UI thread. Reuse both weights across successive cue windows.
        if (medium == null) medium = font(context, 500);
        if (bold == null) bold = font(context, 700);
        primaryPaint = createPaint(medium);
        sourcePaint = createPaint(medium);
    }

    void setCaption(TvCaption cue, CaptionAppearance appearance, float scale) {
        this.cue = cue.forMode(appearance.mode);
        this.appearance = appearance;
        this.scale = scale;
        layoutText(getWidth(), getHeight());
        invalidate();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        layoutText(width, height);
    }

    private void layoutText(int width, int height) {
        if (cue == null || width < 1 || height < 1) {
            return;
        }
        int padding = Math.max(2, Math.round(5 * scale));
        int textWidth = Math.max(1, width - 2 * padding);
        float size = appearance.size.fontPixels * scale;
        float minimum = Math.min(size, 23 * scale);
        String line = cue.title + cue.text;
        primaryPaint.setTextSize(size);
        SpannableString styled = new SpannableString(line);
        if (!cue.title.isEmpty()) {
            final int color = cue.titleColor;
            styled.setSpan(new MetricAffectingSpan() {
                @Override public void updateMeasureState(TextPaint paint) {
                    paint.setTypeface(bold);
                }

                @Override public void updateDrawState(TextPaint paint) {
                    updateMeasureState(paint);
                    if (paint.getStyle() == Paint.Style.FILL) paint.setColor(color);
                }
            }, 0, cue.title.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        float widthNeeded = Layout.getDesiredWidth(styled, primaryPaint);
        if (widthNeeded > textWidth) size = Math.max(minimum, size * textWidth / widthNeeded);
        int lines = appearance.mode == CaptionMode.STACKED ? 2 : 1;
        while (true) {
            primary = textLayout(styled, primaryPaint, textWidth, size, lines);
            source = sourceLayout(textWidth, size);
            if (textHeight() <= height - 2 * padding || size <= 12 * scale) break;
            size -= scale;
        }
    }

    private StaticLayout sourceLayout(int width, float primarySize) {
        return cue.source.isEmpty() ? null
                : textLayout(cue.source, sourcePaint, width, primarySize * appearance.value(Option.SOURCE_SIZE) / 100f, 1);
    }

    private StaticLayout textLayout(CharSequence text, TextPaint paint, int width, float size, int lines) {
        paint.setTextSize(size);
        return StaticLayout.Builder.obtain(text, 0, text.length(), paint, width)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
                .setIncludePad(false)
                .setLineSpacing(lineGap(), 1f)
                .setMaxLines(lines)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build();
    }

    private float textHeight() {
        return primary.getHeight() + (source == null ? 0 : lineGap() + source.getHeight());
    }

    private float lineGap() {
        return appearance.mode == CaptionMode.STACKED ? Math.round(appearance.value(Option.GAP) * scale) : 0;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (primary == null) {
            return;
        }
        float padding = Math.max(2, Math.round(5 * scale));
        float y = Math.max(padding, getHeight() - padding - textHeight());
        canvas.save();
        float block = widestLine(primary);
        if (source != null) block = Math.max(block, widestLine(source));
        float slack = Math.max(0, primary.getWidth() - block);
        float shift = appearance.alignment == CaptionAppearance.Alignment.LEFT ? -slack / 2
                : appearance.alignment == CaptionAppearance.Alignment.RIGHT ? slack / 2 : 0;
        canvas.translate(padding + shift, y);
        float left = slack / 2 - padding;
        float right = left + block + 2 * padding;
        float radius = 9 * scale;
        int color = appearance.value(Option.BACKGROUND);
        if (color != 0) {
            background.setColor(color);
            background.setAlpha(255 * appearance.value(Option.OPACITY) / 100);
            canvas.drawRoundRect(left, -padding, right, textHeight() + padding, radius, radius, background);
        }
        if (highlight != null) {
            highlight.setStyle(Paint.Style.STROKE);
            highlight.setStrokeWidth(3);
            highlight.setColor(0xffe6dce9);
            canvas.drawRoundRect(left, -padding, right, textHeight() + padding, radius, radius, highlight);
        }
        int textColor = appearance.value(Option.TEXT_COLOR);
        drawLine(canvas, primary, primaryPaint, textColor);
        if (source != null) {
            canvas.translate(0, primary.getHeight() + lineGap());
            drawLine(canvas, source, sourcePaint, textColor == PRIMARY_COLOR ? SOURCE_COLOR : textColor);
        }
        canvas.restore();
    }

    private static float widestLine(StaticLayout layout) {
        float width = 0;
        for (int i = 0; i < layout.getLineCount(); i++) width = Math.max(width, layout.getLineWidth(i));
        return width;
    }

    private void drawLine(Canvas canvas, StaticLayout layout, TextPaint paint, int color) {
        int shadow = appearance.value(Option.SHADOW);
        if (shadow > 0) {
            paint.setShadowLayer(shadow * scale, 0, shadow * 0.75f * scale,
                    shadow == 1 ? 0x99000000 : shadow == 2 ? 0xdd000000 : 0xff000000);
        }
        int outline = appearance.value(Option.OUTLINE);
        if (outline > 0) {
            // Stroke width is stored in thousandths of the current text size.
            paint.setStrokeWidth(Math.max(1f, paint.getTextSize() * outline / 1000f));
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(OUTLINE_COLOR);
            layout.draw(canvas);
            paint.clearShadowLayer();
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        layout.draw(canvas);
        paint.clearShadowLayer();
    }

    private static Typeface font(Context context, int weight) {
        return new Typeface.Builder(context.getAssets(), FONT)
                .setFontVariationSettings("'wght' " + weight)
                .setWeight(weight)
                .build();
    }

    private static TextPaint createPaint(Typeface typeface) {
        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        paint.setTypeface(typeface);
        return paint;
    }
}
