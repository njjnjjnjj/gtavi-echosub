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

    enum StreamSize {
        COMPACT("紧凑", 0.88f), STANDARD("标准", 1.0f), LARGE("较大", 1.14f);

        final String label;
        final float scale;

        StreamSize(String label, float scale) {
            this.label = label;
            this.scale = scale;
        }
    }

    enum PoliceCardSize {
        COMPACT("紧凑", 0.88f),
        STANDARD("标准", 1.00f),
        LARGE("大号", 1.15f);

        static final float BASE_WIDTH_RATIO = 0.248f;
        static final float BASE_MAX_HEIGHT_RATIO = 0.134f;

        final String label;
        final float scale;
        final float widthRatio;
        final float maxHeightRatio;
        final float textScale;

        PoliceCardSize(String label, float scale) {
            this.label = label;
            this.scale = scale;
            this.widthRatio = BASE_WIDTH_RATIO * scale;
            this.maxHeightRatio = BASE_MAX_HEIGHT_RATIO * scale;
            this.textScale = scale;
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

    enum Preset {
        DEFAULT_BILINGUAL("默认双语"),
        CINEMA_MINIMAL("电影极简"),
        HIGH_CONTRAST("护眼高对比"),
        CHINESE_IMMERSIVE("纯中文沉浸");

        final String label;
        Preset(String label) { this.label = label; }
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
        OPACITY("background_opacity", 2, "20% 40% 60% 80% 100%", 20, 40, 60, 80, 100),
        RADIO_BG_OPACITY("radio_bg_opacity", 5, "关闭 20% 40% 60% 80% 100%", 0, 20, 40, 60, 80, 100),
        POLICE_BG_OPACITY("police_bg_opacity", 5, "关闭 20% 40% 60% 80% 100%", 0, 20, 40, 60, 80, 100),
        POLICE_HOLD_MS("police_hold_ms", 2, "关闭 2秒 4秒 6秒 8秒", 0, 2000, 4000, 6000, 8000),
        RADIO_HOLD_MS("radio_hold_ms", 1, "5秒 8.5秒 12秒", 5000, 8500, 12000),
        SAFE_MARGIN("safe_margin_pct", 0, "关闭 1% 2% 3% 4% 5%", 0, 1, 2, 3, 4, 5),
        SENSITIVITY("sensitivity_level", 2, "省电 均衡 极限", 0, 1, 2),
        HDMI_GAIN("hdmi_gain_x10", 0, "1.0x 1.5x 2.0x 3.0x", 10, 15, 20, 30);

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
    final CaptionMode mode;
    final Size size;
    final StreamSize radioSize;
    final PoliceCardSize policeSize;
    final boolean npcEnabled;
    final boolean showSpeaker;
    final boolean radioEnabled;
    final boolean musicMatchStation;
    final boolean policeEnabled;
    final boolean oledProtection;
    final int bottomMarginDp;
    final int topMarginDp;
    final int offsetMs;

    int activeMarginDp() {
        return layout == LayoutPosition.BELOW_COMPASS ? topMarginDp : bottomMarginDp;
    }

    float radioBgAlphaFactor() {
        return value(Option.RADIO_BG_OPACITY) / 100f;
    }

    float policeBgAlphaFactor() {
        return value(Option.POLICE_BG_OPACITY) / 100f;
    }

    float policeMinHoldSec() {
        return value(Option.POLICE_HOLD_MS) / 1000f;
    }

    long radioHoldMs() {
        return value(Option.RADIO_HOLD_MS);
    }

    int safeMarginPct() {
        return value(Option.SAFE_MARGIN);
    }

    int sensitivityCode() {
        return value(Option.SENSITIVITY);
    }

    float hdmiGain() {
        return value(Option.HDMI_GAIN) / 10f;
    }

    int hdmiGainX10() {
        return value(Option.HDMI_GAIN);
    }

    private CaptionAppearance(
            SharedPreferences prefs,
            CaptionMode mode,
            Size size,
            StreamSize radioSize,
            PoliceCardSize policeSize,
            boolean npcEnabled,
            boolean showSpeaker,
            boolean radioEnabled,
            boolean musicMatchStation,
            boolean policeEnabled,
            boolean oledProtection,
            int bottomMarginDp,
            int topMarginDp,
            int offsetMs,
            Alignment alignment,
            LayoutPosition layout) {
        for (Option option : Option.values()) indices[option.ordinal()] = option.index(prefs);
        this.alignment = alignment;
        this.layout = layout;
        this.mode = mode;
        this.size = size;
        this.radioSize = radioSize;
        this.policeSize = policeSize;
        this.npcEnabled = npcEnabled;
        this.showSpeaker = showSpeaker;
        this.radioEnabled = radioEnabled;
        this.musicMatchStation = musicMatchStation;
        this.policeEnabled = policeEnabled;
        this.oledProtection = oledProtection;
        this.bottomMarginDp = bottomMarginDp;
        this.topMarginDp = topMarginDp;
        this.offsetMs = offsetMs;
    }

    static CaptionAppearance read(Context context) {
        SharedPreferences prefs = preferences(context);
        int index = Math.max(0, Math.min(Size.values().length - 1, prefs.getInt("size", Size.MEDIUM.ordinal())));
        int radioSz = Math.floorMod(prefs.getInt("radio_size", StreamSize.STANDARD.ordinal()), StreamSize.values().length);
        int policeSz = Math.floorMod(prefs.getInt("police_size", PoliceCardSize.STANDARD.ordinal()), PoliceCardSize.values().length);
        int mode = Math.floorMod(prefs.getInt("caption_mode", DEFAULT_CAPTION_MODE), CaptionMode.values().length);
        int layout = Math.floorMod(prefs.getInt("layout_position", 0), LayoutPosition.values().length);
        return new CaptionAppearance(
                prefs,
                CaptionMode.values()[mode],
                Size.values()[index],
                StreamSize.values()[radioSz],
                PoliceCardSize.values()[policeSz],
                prefs.getBoolean("npc_enabled", true),
                prefs.getBoolean("show_speaker", true),
                prefs.getBoolean("radio_enabled", true),
                prefs.getBoolean("music_match_station", true),
                prefs.getBoolean("police_enabled", true),
                prefs.getBoolean("oled_protection", false),
                Math.max(0, Math.min(160, prefs.getInt("bottom_margin_dp", DEFAULT_BOTTOM_MARGIN_DP))),
                Math.max(0, Math.min(160, prefs.getInt("top_margin_dp", DEFAULT_TOP_MARGIN_DP))),
                Math.max(-500, Math.min(500, prefs.getInt("offset_ms", 0))),
                Alignment.values()[Math.floorMod(prefs.getInt("alignment", 1), Alignment.values().length)],
                LayoutPosition.values()[layout]);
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

    static void changeRadioSize(Context context, int direction) {
        int next = Math.floorMod(read(context).radioSize.ordinal() + direction, StreamSize.values().length);
        preferences(context).edit().putInt("radio_size", next).apply();
    }

    static void changePoliceSize(Context context, int direction) {
        int next = Math.floorMod(read(context).policeSize.ordinal() + direction, PoliceCardSize.values().length);
        preferences(context).edit().putInt("police_size", next).apply();
    }

    static void toggleNpcEnabled(Context context) {
        preferences(context).edit().putBoolean("npc_enabled", !read(context).npcEnabled).apply();
    }

    static void toggleShowSpeaker(Context context) {
        preferences(context).edit().putBoolean("show_speaker", !read(context).showSpeaker).apply();
    }

    static void toggleOledProtection(Context context) {
        preferences(context).edit().putBoolean("oled_protection", !read(context).oledProtection).apply();
    }

    static void toggleRadioEnabled(Context context) {
        preferences(context).edit().putBoolean("radio_enabled", !read(context).radioEnabled).apply();
    }

    static void toggleMusicMatchStation(Context context) {
        preferences(context).edit().putBoolean("music_match_station", !read(context).musicMatchStation).apply();
    }

    static void togglePoliceEnabled(Context context) {
        preferences(context).edit().putBoolean("police_enabled", !read(context).policeEnabled).apply();
    }

    static void changeAlignment(Context context, int direction) {
        int next = Math.floorMod(read(context).alignment.ordinal() + direction, Alignment.values().length);
        preferences(context).edit().putInt("alignment", next).apply();
    }

    static void changeLayout(Context context, int direction) {
        int next = Math.floorMod(read(context).layout.ordinal() + direction, LayoutPosition.values().length);
        preferences(context).edit().putInt("layout_position", next).apply();
    }

    static void restoreDefaults(Context context) {
        SharedPreferences.Editor editor = preferences(context).edit();
        for (Option option : Option.values()) editor.remove(option.key);
        editor.remove("alignment").remove("layout_position").remove("radio_layout")
                .remove("multi_group_mode").remove("multi_group_priority")
                .remove("caption_mode").remove("size")
                .remove("radio_size").remove("police_size")
                .remove("npc_enabled").remove("show_speaker").remove("radio_enabled")
                .remove("music_match_station").remove("police_enabled").remove("oled_protection")
                .remove("appearance_preset")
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
        setOffsetMs(context, read(context).offsetMs + deltaMs);
    }

    static void setOffsetMs(Context context, int offsetMs) {
        int next = Math.max(-500, Math.min(500, offsetMs));
        preferences(context).edit().putInt("offset_ms", next).apply();
    }

    static void setNpcEnabled(Context context, boolean enabled) {
        preferences(context).edit().putBoolean("npc_enabled", enabled).apply();
    }

    static void setShowSpeaker(Context context, boolean enabled) {
        preferences(context).edit().putBoolean("show_speaker", enabled).apply();
    }

    static void setOledProtection(Context context, boolean enabled) {
        preferences(context).edit().putBoolean("oled_protection", enabled).apply();
    }

    static void setRadioEnabled(Context context, boolean enabled) {
        preferences(context).edit().putBoolean("radio_enabled", enabled).apply();
    }

    static void setPoliceEnabled(Context context, boolean enabled) {
        preferences(context).edit().putBoolean("police_enabled", enabled).apply();
    }

    static void setMode(Context context, CaptionMode mode) {
        preferences(context).edit().putInt("caption_mode", mode.ordinal()).apply();
    }

    static void setOptionValue(Context context, Option option, int value) {
        for (int candidate : option.values) {
            if (candidate == value) {
                preferences(context).edit().putInt(option.key, value).apply();
                return;
            }
        }
    }

    static Preset currentPreset(Context context) {
        int ordinal = Math.floorMod(preferences(context).getInt("appearance_preset", 0), Preset.values().length);
        return Preset.values()[ordinal];
    }

    static void cyclePreset(Context context, int direction) {
        int next = Math.floorMod(currentPreset(context).ordinal() + direction, Preset.values().length);
        applyPreset(context, Preset.values()[next]);
    }

    static void applyPreset(Context context, Preset preset) {
        SharedPreferences.Editor editor = preferences(context).edit();
        editor.putInt("appearance_preset", preset.ordinal());
        switch (preset) {
            case DEFAULT_BILINGUAL:
                editor.putInt("caption_mode", CaptionMode.STACKED.ordinal())
                        .putInt("size", Size.MEDIUM.ordinal())
                        .putInt(Option.TEXT_COLOR.key, 0xffffffff)
                        .putInt(Option.OUTLINE.key, 115)
                        .putInt(Option.SHADOW.key, 2)
                        .putInt(Option.BACKGROUND.key, 0)
                        .putInt(Option.RADIO_BG_OPACITY.key, 100)
                        .putInt(Option.POLICE_BG_OPACITY.key, 100);
                break;
            case CINEMA_MINIMAL:
                editor.putInt("caption_mode", CaptionMode.STACKED.ordinal())
                        .putInt("size", Size.SMALL.ordinal())
                        .putInt(Option.TEXT_COLOR.key, 0xffffffff)
                        .putInt(Option.OUTLINE.key, 60)
                        .putInt(Option.SHADOW.key, 2)
                        .putInt(Option.BACKGROUND.key, 0)
                        .putInt(Option.RADIO_BG_OPACITY.key, 60)
                        .putInt(Option.POLICE_BG_OPACITY.key, 80);
                break;
            case HIGH_CONTRAST:
                editor.putInt("caption_mode", CaptionMode.STACKED.ordinal())
                        .putInt("size", Size.LARGE.ordinal())
                        .putInt(Option.TEXT_COLOR.key, 0xffffdf69)
                        .putInt(Option.OUTLINE.key, 180)
                        .putInt(Option.SHADOW.key, 3)
                        .putInt(Option.BACKGROUND.key, 0xff000000)
                        .putInt(Option.OPACITY.key, 80)
                        .putInt(Option.RADIO_BG_OPACITY.key, 100)
                        .putInt(Option.POLICE_BG_OPACITY.key, 100);
                break;
            case CHINESE_IMMERSIVE:
                editor.putInt("caption_mode", CaptionMode.CHINESE.ordinal())
                        .putInt("size", Size.MEDIUM.ordinal())
                        .putInt(Option.TEXT_COLOR.key, 0xffffffff)
                        .putInt(Option.OUTLINE.key, 115)
                        .putInt(Option.SHADOW.key, 2)
                        .putInt(Option.BACKGROUND.key, 0)
                        .putInt(Option.RADIO_BG_OPACITY.key, 80)
                        .putInt(Option.POLICE_BG_OPACITY.key, 100);
                break;
        }
        editor.apply();
    }

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("caption_appearance", Context.MODE_PRIVATE);
    }
}
