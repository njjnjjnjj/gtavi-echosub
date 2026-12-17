package com.gtaviradio.subtitles.data

enum class LanguageMode(val label: String) {
    BILINGUAL("中英双语"),
    ZH_ONLY("仅中文"),
    EN_ONLY("仅原文")
}

enum class SensitivityLevel(val code: Int, val label: String) {
    STANDARD(0, "标准省电"),
    BALANCED(1, "增强均衡"),
    EXTREME(2, "极限高敏")
}

enum class MicPolicyOption(val code: Int, val label: String) {
    AUTO_ADAPTIVE(0, "自动全兼容多麦阵列"),
    TOP_OR_BACK_ONLY(1, "仅顶/背部麦"),
    BOTTOM_ONLY(2, "仅底部主麦"),
    SAFE_MONO(3, "安全兼容单麦")
}

data class SubtitleSettings(
    val languageMode: LanguageMode = LanguageMode.BILINGUAL,
    val fontSizeSp: Float = 28f,
    val textColorArgb: Long = 0xFFFFFFFFL,
    val strokeEnabled: Boolean = true,
    val bgOpacity: Float = 0.55f,
    val verticalPosition: Float = 0.85f,
    val horizontalMarginDp: Float = 48f,
    val syncOffsetMs: Int = 0,
    val silenceDb: Float = -70f,
    val micGain: Float = 2.5f,
    val showStatusPill: Boolean = true,
    val enableRadio: Boolean = true,
    val enableMusic: Boolean = true,
    val enableNpc: Boolean = true,
    val enablePolice: Boolean = false,
    val sensitivityLevel: SensitivityLevel = SensitivityLevel.EXTREME,
    val micPolicy: MicPolicyOption = MicPolicyOption.AUTO_ADAPTIVE,
    val policeMinHoldSec: Float = 4.0f,
    val enableTypeColors: Boolean = true,
    val lanSubtitleAddress: String? = null,
    val lanWebServerEnabled: Boolean = false
)
