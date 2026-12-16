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

    enum LayoutPosition {
        BOTTOM("底部"), BELOW_COMPASS("罗盘下方");

        final String label;
        LayoutPosition(String label) { this.label = label; }
    }

    enum RadioLayout {
        SIDE_STREAM("右侧歌词流"), FOLLOW_MAIN("跟随主字幕");

        final String label;
        RadioLayout(String label) { this.label = label; }
    }

    enum MultiGroupMode {
        SINGLE("仅显示一组"), STACKED("同时显示多组");

        final String label;
        MultiGroupMode(String label) { this.label = label; }
    }

    enum MultiGroupPriority {
        NPC_FIRST("对话优先"), RADIO_FIRST("电台优先");

        final String label;
        MultiGroupPriority(String label) { this.label = label; }
    }

    enum Option {
        TEXT_COLOR("text_color", 0, "白色 黄色 青色 绿色 粉色 黑色",
                0xffffffff, 0xffffdf69, 0xff88eaff, 0xff91f5b0, 0xffffabc9, 0xff101010),
        RADIO_COLOR("radio_text_color", 0, "跟随通用 白色 黄色 青色 绿色 粉色 浅蓝 黑色",
                0, 0xffffffff, 0xffffdf69, 0xff88eaff, 0xff91f5b0, 0xffffabc9, 0xff79c9ff, 0xff101010),
        MUSIC_COLOR("music_text_color", 0, "跟随通用 白色 黄色 青色 绿色 粉色 浅蓝 黑色",
                0, 0xffffffff, 0xffffdf69, 0xff88eaff, 0xff91f5b0, 0xffffabc9, 0xff79c9ff, 0xff101010),
        NPC_COLOR("npc_text_color", 0, "跟随通用 白色 黄色 青色 绿色 粉色 浅蓝 黑色",
                0, 0xffffffff, 0xffffdf69, 0xff88eaff, 0xff91f5b0, 0xffffabc9, 0xff79c9ff, 0xff101010),
        POLICE_COLOR("police_text_color", 0, "跟随通用 白色 黄色 青色 绿色 粉色 浅蓝 黑色",
                0, 0xffffffff, 0xffffdf69, 0xff88eaff, 0xff91f5b0, 0xffffabc9, 0xff79c9ff, 0xff101010),
        OUTLINE("outline", 2, "关闭 细 标准 粗", 0, 60, 115, 180),
        SHADOW("shadow", 2, "关闭 轻 标准 强", 0, 1, 2, 3),
        GAP("line_gap", 1, "紧凑 标准 宽 松散", 0, 2, 6, 12),
        SOURCE_SIZE("source_size", 2, "60% 70% 80% 90% 100%", 60, 70, 80, 90, 100),
        BACKGROUND("background_color", 0, "关闭 黑色 深灰 深蓝 深紫 白色",
                0, 0xff000000, 0xff333333, 0xff102340, 0xff362042, 0xffffffff),
        OPACITY("background_opacity", 2, "20% 40% 60% 80% 100%", 20, 40, 60, 80, 100);

        final String key;
        final int defaultIndex;
        final String[] labels;
        final int[] values;

        Option(String key, int defaultIndex, String labels, int... values) {
            this.key = key;
            this.defaultIndex = defaultIndex;
            this.labels = labels.split(" ");
            this.values = values;
        }

        int index(SharedPreferences prefs) {
            int value = prefs.getInt(key, values[defaultIndex]);
            for (int i = 0; i < values.length; i++) {
                if (values[i] == value) return i;
            }
            return defaultIndex;
        }
    }

    private final int[] indices = new int[Option.values().length];

    int value(Option option) {
        return option.values[indices[option.ordinal()]];
    }

    int textColorForPack(String pack) {
        int override = 0;
        if ("radio".equals(pack)) override = value(Option.RADIO_COLOR);
        else if ("music".equals(pack)) override = value(Option.MUSIC_COLOR);
        else if ("npc".equals(pack)) override = value(Option.NPC_COLOR);
        else if ("police".equals(pack)) override = value(Option.POLICE_COLOR);
        return override != 0 ? override : value(Option.TEXT_COLOR);
    }

    String label(Option option) {
        return option.labels[indices[option.ordinal()]];
    }

    static void changeOption(Context context, Option option, int direction) {
        SharedPreferences prefs = preferences(context);
        int next = Math.floorMod(option.index(prefs) + direction, option.values.length);
        prefs.edit().putInt(option.key, option.values[next]).apply();
    }

    static final int DEFAULT_BOTTOM_MARGIN_DP = 16;
    static final int DEFAULT_TOP_MARGIN_DP = 56;
    static final int DEFAULT_CAPTION_MODE = 1; // CaptionMode.CHINESE

    final Alignment alignment;
    final LayoutPosition layout;
    final RadioLayout radioLayout;
    final MultiGroupMode multiGroupMode;
    final MultiGroupPriority multiGroupPriority;
    final CaptionMode mode;
    final Size size;
    final int bottomMarginDp;
    final int topMarginDp;
    final int offsetMs;

    int activeMarginDp() {
        return layout == LayoutPosition.BELOW_COMPASS ? topMarginDp : bottomMarginDp;
    }

    private CaptionAppearance(
            SharedPreferences prefs,
            CaptionMode mode,
            Size size,
            int bottomMarginDp,
            int topMarginDp,
            int offsetMs,
            Alignment alignment,
            LayoutPosition layout,
            RadioLayout radioLayout,
            MultiGroupMode multiGroupMode,
            MultiGroupPriority multiGroupPriority) {
        for (Option option : Option.values()) indices[option.ordinal()] = option.index(prefs);
        this.alignment = alignment;
        this.layout = layout;
        this.radioLayout = radioLayout;
        this.multiGroupMode = multiGroupMode;
        this.multiGroupPriority = multiGroupPriority;
        this.mode = mode;
        this.size = size;
        this.bottomMarginDp = bottomMarginDp;
        this.topMarginDp = topMarginDp;
        this.offsetMs = offsetMs;
    }

    static CaptionAppearance read(Context context) {
        SharedPreferences prefs = preferences(context);
        int index = Math.max(0, Math.min(Size.values().length - 1, prefs.getInt("size", Size.MEDIUM.ordinal())));
        int mode = Math.floorMod(prefs.getInt("caption_mode", DEFAULT_CAPTION_MODE), CaptionMode.values().length);
        int layout = Math.floorMod(prefs.getInt("layout_position", 0), LayoutPosition.values().length);
        int radioLayout = Math.floorMod(prefs.getInt("radio_layout", 0), RadioLayout.values().length);
        int multiMode = Math.floorMod(prefs.getInt("multi_group_mode", 0), MultiGroupMode.values().length);
        int multiPriority = Math.floorMod(prefs.getInt("multi_group_priority", 0), MultiGroupPriority.values().length);
        return new CaptionAppearance(
                prefs,
                CaptionMode.values()[mode],
                Size.values()[index],
                Math.max(0, Math.min(160, prefs.getInt("bottom_margin_dp", DEFAULT_BOTTOM_MARGIN_DP))),
                Math.max(0, Math.min(160, prefs.getInt("top_margin_dp", DEFAULT_TOP_MARGIN_DP))),
                Math.max(-500, Math.min(500, prefs.getInt("offset_ms", 0))),
                Alignment.values()[Math.floorMod(prefs.getInt("alignment", 1), Alignment.values().length)],
                LayoutPosition.values()[layout],
                RadioLayout.values()[radioLayout],
                MultiGroupMode.values()[multiMode],
                MultiGroupPriority.values()[multiPriority]);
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

    static void changeLayout(Context context, int direction) {
        int next = Math.floorMod(read(context).layout.ordinal() + direction, LayoutPosition.values().length);
        preferences(context).edit().putInt("layout_position", next).apply();
    }

    static void changeRadioLayout(Context context, int direction) {
        int next = Math.floorMod(read(context).radioLayout.ordinal() + direction, RadioLayout.values().length);
        preferences(context).edit().putInt("radio_layout", next).apply();
    }

    static void changeMultiGroupMode(Context context, int direction) {
        int next = Math.floorMod(read(context).multiGroupMode.ordinal() + direction, MultiGroupMode.values().length);
        preferences(context).edit().putInt("multi_group_mode", next).apply();
    }

    static void changeMultiGroupPriority(Context context, int direction) {
        int next = Math.floorMod(read(context).multiGroupPriority.ordinal() + direction, MultiGroupPriority.values().length);
        preferences(context).edit().putInt("multi_group_priority", next).apply();
    }

    static void restoreDefaults(Context context) {
        SharedPreferences.Editor editor = preferences(context).edit();
        for (Option option : Option.values()) editor.remove(option.key);
        editor.remove("alignment").remove("layout_position").remove("radio_layout")
                .remove("multi_group_mode").remove("multi_group_priority")
                .remove("caption_mode").remove("size")
                .remove("bottom_margin_dp").remove("top_margin_dp").remove("offset_ms").apply();
    }

    static void adjustMargin(Context context, int deltaDp) {
        CaptionAppearance current = read(context);
        if (current.layout == LayoutPosition.BELOW_COMPASS) {
            int next = Math.max(0, Math.min(160, current.topMarginDp + deltaDp));
            preferences(context).edit().putInt("top_margin_dp", next).apply();
        } else {
            int next = Math.max(0, Math.min(160, current.bottomMarginDp + deltaDp));
            preferences(context).edit().putInt("bottom_margin_dp", next).apply();
        }
    }

    static void adjustOffset(Context context, int deltaMs) {
        int next = Math.max(-500, Math.min(500, read(context).offsetMs + deltaMs));
        preferences(context).edit().putInt("offset_ms", next).apply();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("caption_appearance", Context.MODE_PRIVATE);
    }
}
