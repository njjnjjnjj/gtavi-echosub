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
    private static final class Block {
        final StaticLayout primary;
        final StaticLayout source;
        final int textColor;

        Block(StaticLayout primary, StaticLayout source, int textColor) {
            this.primary = primary;
            this.source = source;
            this.textColor = textColor;
        }

        float height(float lineGap) {
            return primary.getHeight() + (source == null ? 0 : lineGap + source.getHeight());
        }

        float widest() {
            float w = widestLine(primary);
            if (source != null) w = Math.max(w, widestLine(source));
            return w;
        }
    }

    private Block primaryBlock;
    private Block secondaryBlock;
    private TvCaption cue;
    private CaptionAppearance appearance;
    private float scale;
    private final Paint background = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Paint highlight;
    private boolean highlightActive = false;

    void setHudHighlight(boolean enabled) {
        if (highlightActive == enabled) return;
        highlightActive = enabled;
        if (enabled && highlight == null) highlight = new Paint(Paint.ANTI_ALIAS_FLAG);
        invalidate();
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
        float widthNeeded = measureCueWidth(cue);
        if (cue.secondary != null) {
            widthNeeded = Math.max(widthNeeded, measureCueWidth(cue.secondary));
        }
        if (widthNeeded > textWidth) size = Math.max(minimum, size * textWidth / widthNeeded);
        int lines = appearance.mode == CaptionMode.STACKED ? 2 : 1;
        float blockGap = 10 * scale;
        while (true) {
            primaryBlock = buildBlock(cue, textWidth, size, lines);
            secondaryBlock = cue.secondary == null ? null : buildBlock(cue.secondary, textWidth, size, lines);
            float totalH = primaryBlock.height(lineGap())
                    + (secondaryBlock == null ? 0 : blockGap + 2 * padding + secondaryBlock.height(lineGap()));
            if (totalH <= height - 2 * padding || size <= 12 * scale) break;
            size -= scale;
        }
    }

    private float measureCueWidth(TvCaption item) {
        primaryPaint.setTextSize(appearance.size.fontPixels * scale);
        return Layout.getDesiredWidth(styledLine(item), primaryPaint);
    }

    private SpannableString styledLine(TvCaption item) {
        String line = item.title + item.text;
        SpannableString styled = new SpannableString(line);
        if (!item.title.isEmpty()) {
            final int color = item.titleColor;
            styled.setSpan(new MetricAffectingSpan() {
                @Override public void updateMeasureState(TextPaint paint) {
                    paint.setTypeface(bold);
                }

                @Override public void updateDrawState(TextPaint paint) {
                    updateMeasureState(paint);
                    if (paint.getStyle() == Paint.Style.FILL) paint.setColor(color);
                }
            }, 0, item.title.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return styled;
    }

    private Block buildBlock(TvCaption item, int textWidth, float size, int lines) {
        StaticLayout p = textLayout(styledLine(item), primaryPaint, textWidth, size, lines);
        StaticLayout s = item.source.isEmpty() ? null
                : textLayout(item.source, sourcePaint, textWidth, size * appearance.value(Option.SOURCE_SIZE) / 100f, 2);
        return new Block(p, s, appearance.textColorForPack(item.pack));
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

    private float lineGap() {
        return appearance.mode == CaptionMode.STACKED ? Math.round(appearance.value(Option.GAP) * scale) : 0;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (primaryBlock == null) {
            return;
        }
        float padding = Math.max(2, Math.round(5 * scale));
        float gap = lineGap();
        float blockGap = 10 * scale;
        float totalH = primaryBlock.height(gap)
                + (secondaryBlock == null ? 0 : blockGap + 2 * padding + secondaryBlock.height(gap));
        boolean topAligned = appearance.layout == CaptionAppearance.LayoutPosition.BELOW_COMPASS;
        float y = topAligned ? padding : Math.max(padding, getHeight() - padding - totalH);
        drawBlock(canvas, primaryBlock, y, padding, gap);
        if (secondaryBlock != null) {
            float secY = y + primaryBlock.height(gap) + 2 * padding + blockGap;
            drawBlock(canvas, secondaryBlock, secY, padding, gap);
        }
    }

    private void drawBlock(Canvas canvas, Block blockObj, float y, float padding, float gap) {
        canvas.save();
        float block = blockObj.widest();
        float slack = Math.max(0, blockObj.primary.getWidth() - block);
        float shift = appearance.alignment == CaptionAppearance.Alignment.LEFT ? -slack / 2
                : appearance.alignment == CaptionAppearance.Alignment.RIGHT ? slack / 2 : 0;
        canvas.translate(padding + shift, y);
        float left = slack / 2 - padding;
        float right = left + block + 2 * padding;
        float radius = 9 * scale;
        float h = blockObj.height(gap);
        int color = appearance.value(Option.BACKGROUND);
        if (color != 0) {
            background.setColor(color);
            background.setAlpha(255 * appearance.value(Option.OPACITY) / 100);
            canvas.drawRoundRect(left, -padding, right, h + padding, radius, radius, background);
        }
        if (highlightActive && highlight != null) {
            highlight.setStyle(Paint.Style.STROKE);
            highlight.setStrokeWidth(3);
            highlight.setColor(0xffff88b4);
            canvas.drawRoundRect(left, -padding, right, h + padding, radius, radius, highlight);
        }
        drawLine(canvas, blockObj.primary, primaryPaint, blockObj.textColor);
        if (blockObj.source != null) {
            canvas.translate(0, blockObj.primary.getHeight() + gap);
            drawLine(canvas, blockObj.source, sourcePaint, blockObj.textColor == PRIMARY_COLOR ? SOURCE_COLOR : blockObj.textColor);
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
