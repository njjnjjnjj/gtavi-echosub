package com.gtaviradio.subtitles.tv;

import android.content.Context;
import android.content.SharedPreferences;
final class CaptionAppearance {

    enum Size {
        SMALL("小", 30), MEDIUM("普通", 38), LARGE("大", 48);

        final String label;
        final int fontPixels;

        Size(String label, int fontPixels) {
            this.label = label;
            this.fontPixels = fontPixels;
        }
    }

    enum Alignment {
        LEFT("居左"), CENTER("居中"), RIGHT("居右");

        final String label;
        Alignment(String label) { this.label = label; }
    }

    final Alignment alignment;
    final CaptionMode mode;
    final Size size;
    final int bottomMarginDp;
    final int offsetMs;

    private CaptionAppearance(CaptionMode mode, Size size, int bottomMarginDp, int offsetMs, Alignment alignment) {
        this.alignment = alignment;
        this.mode = mode;
        this.size = size;
        this.bottomMarginDp = bottomMarginDp;
        this.offsetMs = offsetMs;
    }

    static CaptionAppearance read(Context context) {
        SharedPreferences prefs = preferences(context);
        int index = Math.max(0, Math.min(Size.values().length - 1, prefs.getInt("size", Size.MEDIUM.ordinal())));
        int mode = Math.floorMod(prefs.getInt("caption_mode", 0), CaptionMode.values().length);
        return new CaptionAppearance(CaptionMode.values()[mode], Size.values()[index],
                Math.max(0, Math.min(160, prefs.getInt("bottom_margin_dp", 0))),
                Math.max(-500, Math.min(500, prefs.getInt("offset_ms", 0))),
                Alignment.values()[Math.floorMod(prefs.getInt("alignment", 1), Alignment.values().length)]);
    }

    static void changeMode(Context context) {
        changeMode(context, 1);
    }

    static void changeMode(Context context, int direction) {
        int next = Math.floorMod(read(context).mode.ordinal() + direction, CaptionMode.values().length);
        preferences(context).edit().putInt("caption_mode", next).apply();
    }

    static void changeSize(Context context) {
        changeSize(context, 1);
    }

    static void changeSize(Context context, int direction) {
        int next = Math.floorMod(read(context).size.ordinal() + direction, Size.values().length);
        preferences(context).edit().putInt("size", next).apply();
    }

    static void changeAlignment(Context context, int direction) {
        int next = Math.floorMod(read(context).alignment.ordinal() + direction, Alignment.values().length);
        preferences(context).edit().putInt("alignment", next).apply();
    }

    static void restoreDefaults(Context context) {
        preferences(context).edit().remove("alignment").remove("caption_mode").remove("size")
                .remove("bottom_margin_dp").remove("offset_ms").apply();
    }

    static void adjustMargin(Context context, int deltaDp) {
        int next = Math.max(0, Math.min(160, read(context).bottomMarginDp + deltaDp));
        preferences(context).edit().putInt("bottom_margin_dp", next).apply();
    }

    static void adjustOffset(Context context, int deltaMs) {
        int next = Math.max(-500, Math.min(500, read(context).offsetMs + deltaMs));
        preferences(context).edit().putInt("offset_ms", next).apply();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("caption_appearance", Context.MODE_PRIVATE);
    }
}
