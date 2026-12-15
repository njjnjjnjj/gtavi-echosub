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

    final CaptionMode mode;
    final Size size;
    final int bottomMarginDp;
    final int offsetMs;

    private CaptionAppearance(CaptionMode mode, Size size, int bottomMarginDp, int offsetMs) {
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
                Math.max(-500, Math.min(500, prefs.getInt("offset_ms", 0))));
    }

    static void changeMode(Context context) {
        int next = (read(context).mode.ordinal() + 1) % CaptionMode.values().length;
        preferences(context).edit().putInt("caption_mode", next).apply();
    }

    static void changeSize(Context context) {
        int next = (read(context).size.ordinal() + 1) % Size.values().length;
        preferences(context).edit().putInt("size", next).apply();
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
