package com.gtaviradio.subtitles.tv

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.tv.TvContract
import android.view.KeyEvent
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import com.gtaviradio.subtitles.tv.CaptionAppearance.Option
import com.gtaviradio.subtitles.tv.RemoteGuideView.HintIcon
import com.gtaviradio.subtitles.tv.RemoteGuideView.HintItem
import android.widget.ImageView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.SocketTimeoutException
import com.gtaviradio.subtitles.data.PolicePackImporter
import com.gtaviradio.subtitles.data.ResourcePackManager
import com.gtaviradio.subtitles.tv.TvAccessibilityService.Status
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.doOnPreDraw
import com.gtaviradio.subtitles.R

class TvSubtitleActivity : ComponentActivity() {
    private lateinit var connection: TextView
    private lateinit var status: TextView
    private lateinit var permission: SettingsRow
    private lateinit var presetRow: SettingsRow
    private lateinit var language: SettingsRow
    private lateinit var size: SettingsRow
    private val styleRows = mutableMapOf<Option, SettingsRow>()
    private lateinit var npcEnabledRow: SettingsRow
    private lateinit var showSpeakerRow: SettingsRow
    private lateinit var alignment: SettingsRow
    private lateinit var layoutRow: SettingsRow
    private lateinit var margin: SettingsRow
    private lateinit var radioEnabledRow: SettingsRow
    private lateinit var musicMatchRow: SettingsRow
    private lateinit var radioSizeRow: SettingsRow
    private lateinit var policeEnabledRow: SettingsRow
    private lateinit var policeSizeRow: SettingsRow
    private lateinit var offset: SettingsRow
    private lateinit var testOverlayRow: SettingsRow
    private lateinit var preview: CaptionHudView
    private lateinit var fullscreenPreview: FullscreenPreviewController
    private enum class Menu { SERVICE, DISPLAY, SYSTEM, ACCESS, ONBOARDING, POLICE, LICENSES }
    private var selectedPage = Menu.SERVICE
    private lateinit var switchPage: (Menu) -> Unit
    private lateinit var accessOrigin: SettingsRow
    private var accessReturnPage = Menu.SERVICE
    private var policeReturnPage = Menu.SYSTEM
    private var licensesReturnPage = Menu.SYSTEM
    private var onboardingReturnPage: Menu? = null
    private var onboardingReturnRow: SettingsRow? = null
    private var focusedRow: SettingsRow? = null
    private lateinit var refreshDetails: () -> Unit
    private val prefs by lazy { TvMode.preferences(this) }
    private lateinit var sounds: TvUiSounds
    private var suppressFocusSound = false
    private var switchingPage = false
    private var onboardingStep = 0
    private var refreshOnboarding: () -> Unit = {}
    private var advanceOnboardingFromStep0: () -> Unit = {}
    private var diagnosticError: String? = null
    private lateinit var qrBox: LinearLayout
    private lateinit var qrImage: ImageView
    private lateinit var qrCaption: TextView
    private var uploadServer: TvPoliceUploadServer? = null
    private var uploadUrl: String? = null
    private var policeBusy = false
    private lateinit var policeRow: SettingsRow
    private lateinit var packsStatusRow: SettingsRow
    private lateinit var licensesRow: SettingsRow
    private lateinit var policeLanRow: SettingsRow
    private lateinit var policeRemoveRow: SettingsRow
    private var message = ""
    private lateinit var source: SettingsRow
    private lateinit var start: SettingsRow
    private lateinit var stopRow: SettingsRow
    private lateinit var autoStandbyRow: SettingsRow
    private lateinit var audioDiagRow: SettingsRow
    private lateinit var companionRow: SettingsRow
    private var audioDiagJob: Job? = null
    private var audioDiagSnapshot: AudioDiagnosticSnapshot? = null
    private lateinit var soundRow: SettingsRow
    private lateinit var indicatorRow: SettingsRow
    private lateinit var oledRow: SettingsRow
    private lateinit var hdmiPreview: HdmiPreview
    private var previewSource = false
    private var inputs = emptyList<HdmiInput>()
    private var selectedInput: HdmiInput? = null
    private var manualInput: String? = null
    private var pendingInput: String? = null
    private var authorizing = false
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> updateStatus() }

    private var pendingUsbScan: (() -> Unit)? = null
    private val requestStoragePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action = pendingUsbScan
        pendingUsbScan = null
        if (granted) {
            action?.invoke()
        } else {
            message = "未获得存储读取权限，无法扫描 U 盘。请允许存储权限，或使用局域网网页上传。"
            updateStatus()
        }
    }

    private val pickPoliceZip = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || policeBusy) return@registerForActivityResult
        policeBusy = true
        message = "正在读取所选扩展包…"
        updateStatus()
        lifecycleScope.launch {
            val result = PolicePackImporter(applicationContext).importFromZip(uri) { p ->
                val mb = p.bytesWritten / (1024 * 1024)
                val pct = if (p.totalBytes > 0) ((p.bytesWritten * 100) / p.totalBytes).coerceIn(0, 100) else 0
                runOnUiThread {
                    message = "正在导入警用库：$pct%（$mb MB · ${p.currentFile}）"
                    updateStatus()
                }
            }
            policeBusy = false
            message = result.fold(
                onSuccess = { "警用电台扩展包导入成功！" },
                onFailure = { it.message ?: "导入失败。" }
            )
            updateStatus()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val started = SystemClock.uptimeMillis()
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        fun trace(event: String) {
            val now = SystemClock.uptimeMillis()
            Log.i("EchoSubLaunch", "$event activityMs=${now - started} processMs=${now - Process.getStartUptimeMillis()}")
        }
        val debug = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        trace("create sdk=${Build.VERSION.SDK_INT} debug=$debug restored=${savedInstanceState != null}")
        pendingInput = savedInstanceState?.getString("pending_input")
        manualInput = savedInstanceState?.getString("manual_input")
        onboardingStep = savedInstanceState?.getInt("onboarding_step") ?: 0
        sounds = TvUiSounds(this, prefs)
        val initialMenu = if (savedInstanceState != null) {
            Menu.values().getOrNull(savedInstanceState.getInt("page")) ?: Menu.SERVICE
        } else if (prefs.getBoolean(KEY_ONBOARDING_DONE, false)) {
            Menu.SERVICE
        } else {
            Menu.ONBOARDING
        }
        val host = FrameLayout(this)
        setContentView(host)
        if (savedInstanceState != null) {
            showSettings(host, initialMenu)
            host.doOnPreDraw { trace("restored_settings_pre_draw") }
            return
        }

        var exitReceived = false
        splash.setOnExitAnimationListener { provider ->
            exitReceived = true
            try {
                // AndroidX 1.0.1 asserts a non-null icon on API 31+, even for an empty splash.
                val icon = if (Build.VERSION.SDK_INT >= 31) {
                    (provider.view as? android.window.SplashScreenView)?.iconView
                } else provider.iconView
                val details = if (icon == null) "icon=absent" else
                    "icon=present size=${icon.width}x${icon.height} shown=${icon.isShown} " +
                        "visibility=${icon.visibility} alpha=${icon.alpha} " +
                        "drawable=${(icon as? ImageView)?.drawable?.javaClass?.simpleName}"
                trace("splash_exit $details")
            } finally {
                provider.remove()
            }
        }
        // Never block the app frame waiting for a launcher to transfer a splash view.
        val brand = EchoSubIntro(this) {
            trace("intro_finished exitReceived=$exitReceived")
            reportFullyDrawn()
        }
        host.addView(brand, FrameLayout.LayoutParams(-1, -1))
        brand.doOnPreDraw {
            trace("app_icon_pre_draw")
            host.postOnAnimation {
                if (isFinishing || isDestroyed) return@postOnAnimation
                showSettings(host, initialMenu)
                brand.doOnPreDraw {
                    trace("settings_pre_draw exitReceived=$exitReceived")
                    brand.reveal()
                }
            }
        }
    }

    private fun showSettings(host: FrameLayout, initialPage: Menu) {
        window.statusBarColor = 0xff603d65.toInt()
        window.navigationBarColor = 0xff372441.toInt()
        val root = column().apply {
            background = SettingsBackdrop()
            setPadding(px(24), px(8), px(24), px(14))
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(ImageView(this).apply {
            setImageResource(R.drawable.echosub_wordmark)
            contentDescription = "EchoSub"
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, LinearLayout.LayoutParams(px(108), px(20)))
        header.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        connection = text("", 13)
        header.addView(connection)
        root.addView(header)
        val tabs = LinearLayout(this)
        root.addView(tabs, LinearLayout.LayoutParams(-1, px(30)).apply { topMargin = px(11) })
        val body = LinearLayout(this)
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = px(24) })
        val pages = android.widget.FrameLayout(this)
        body.addView(pages, LinearLayout.LayoutParams(0, -1, 51f))
        body.addView(View(this), LinearLayout.LayoutParams(0, 1, 10f))
        val right = column()
        body.addView(right, LinearLayout.LayoutParams(0, -1, 39f))
        val heading = text("", 17, true)
        right.addView(heading)
        right.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xffff91b1.toInt(), 0x00ff91b1))
        }, LinearLayout.LayoutParams(-1, px(2)).apply { topMargin = px(4); bottomMargin = px(8) })
        preview = CaptionHudView(this)
        hdmiPreview = HdmiPreview(preview)
        right.addView(hdmiPreview.frame, LinearLayout.LayoutParams(-1, -2))
        val help = text("", 14)
        right.addView(help, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
        status = text("", 13).apply { setTextColor(0xffffcee0.toInt()) }
        right.addView(status, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
        qrBox = column().apply {
            visibility = View.GONE
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(px(12), px(10), px(12), px(10))
            background = GradientDrawable().apply {
                setColor(0x1affffff)
                cornerRadius = px(8).toFloat()
            }
        }
        qrImage = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.WHITE)
            setPadding(px(6), px(6), px(6), px(6))
        }
        qrBox.addView(qrImage, LinearLayout.LayoutParams(px(132), px(132)))
        qrCaption = text("设备兼容信息二维码（手机扫码可复制并反馈）", 12).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            alpha = 0.85f
        }
        qrBox.addView(qrCaption, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(6) })
        right.addView(qrBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })

        val service = column()
        val display = column()
        val system = column()
        val access = column()
        val onboarding = column()
        val police = column()
        val licenses = column()
        val footer = RemoteGuideView(this)
        root.addView(footer, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(4) })
        val panels = listOf(service, display, system, access, onboarding, police, licenses).map { content ->
            ScrollView(this).apply {
                isFocusable = false
                visibility = View.GONE
                addView(content)
                pages.addView(this)
            }
        }
        fun section(parent: LinearLayout, title: String) {
            parent.addView(text(title, 15, true), LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = if (parent.childCount == 0) 0 else px(19)
                bottomMargin = px(7)
            })
        }
        var current: SettingsRow? = null
        val choices = LinearLayout(this).apply { visibility = View.GONE }
        var dismissChoices: () -> Unit = {}
        val details = mutableMapOf<SettingsRow, () -> String>()
        lateinit var manage: SettingsRow
        lateinit var rerunGuide: SettingsRow
        lateinit var reset: SettingsRow
        lateinit var openAccessRow: SettingsRow
        fun describe(item: SettingsRow, selected: Boolean) {
            current?.isSelected = false
            if (item.parent !== choices && choices.visibility == View.VISIBLE) dismissChoices()
            if (item !== policeLanRow && !policeBusy) {
                stopUploadServer()
            }
            if (item !== audioDiagRow) {
                stopAudioDiagnostics()
            }
            if (current !== item && !authorizing && !policeBusy) {
                message = ""
            }
            current = item
            focusedRow = item
            item.isSelected = selected
            heading.text = if (item.parent === choices) "恢复字幕默认设置？" else item.text
            help.text = details[item]?.invoke() ?: item.description
            previewSource = item === source || item === start
            val showHud = (selectedPage == Menu.DISPLAY) ||
                (selectedPage == Menu.ONBOARDING && onboardingStep > 0) ||
                previewSource
            hdmiPreview.frame.visibility = if (showHud) View.VISIBLE else View.GONE
            val backLabel = when {
                item.parent === choices -> "取消"
                selectedPage == Menu.ONBOARDING && onboardingStep > 0 -> "上一步"
                selectedPage == Menu.ONBOARDING && onboardingReturnPage != null -> "返回系统"
                selectedPage == Menu.ACCESS || selectedPage == Menu.POLICE || selectedPage == Menu.LICENSES -> "返回上一级"
                else -> "返回页签"
            }
            val actionHint = when {
                item.parent === choices -> HintItem(HintIcon.DPAD_OK, "确认选择")
                item === source -> HintItem(HintIcon.DPAD_LR, "切换信号源")
                item === start -> HintItem(HintIcon.DPAD_OK, "启动并切入画面")
                item === stopRow -> HintItem(HintIcon.DPAD_OK, "停止识别")
                item === manage || item === policeRow || item === licensesRow -> HintItem(HintIcon.DPAD_OK, "进入子菜单")
                item === rerunGuide -> HintItem(HintIcon.DPAD_OK, "进入引导")
                item === openAccessRow -> HintItem(HintIcon.DPAD_OK, "打开设置")
                item === reset -> HintItem(HintIcon.DPAD_OK, "恢复默认")
                item === testOverlayRow -> HintItem(HintIcon.DPAD_OK, "全屏实测")
                item === indicatorRow || item === soundRow ||
                    item === npcEnabledRow || item === radioEnabledRow ||
                    item === musicMatchRow || item === policeEnabledRow -> HintItem(HintIcon.DPAD_LR, "切换开关")
                item.isAdjustable && selectedPage == Menu.DISPLAY -> HintItem(HintIcon.DPAD_LR, "调整（自动保存）")
                item.isAdjustable -> HintItem(HintIcon.DPAD_LR, "调整")
                item.hasOnClickListeners() -> HintItem(HintIcon.DPAD_OK, "执行")
                else -> null
            }
            val navHint = if (item.parent === choices) HintItem(HintIcon.DPAD_LR, "选择")
                else HintItem(HintIcon.DPAD_UD, "切换项目")
            footer.setHints(listOfNotNull(navHint, actionHint, HintItem(HintIcon.BACK, backLabel)))
            updatePreview()
            updateStatus()
        }
        refreshDetails = {
            current?.let { item ->
                if (item === permission) heading.text = item.text
                details[item]?.let { help.text = it() }
            }
        }
        fun row(parent: LinearLayout, label: String, hint: String, change: ((Int) -> Unit)? = null): SettingsRow {
            val adjust = change?.let { action -> { delta: Int -> action(delta); updateStatus() } }
            return SettingsRow(this, label, px(14).toFloat(), hint, adjust).also { item ->
                item.onStep = { sounds.playTick() }
                parent.addView(item, LinearLayout.LayoutParams(-1, px(38)))
                item.setOnFocusChangeListener { _, focused ->
                    if (focused) {
                        if (!suppressFocusSound) sounds.playTick()
                        describe(item, true)
                    }
                }
                item.setOnTouchListener { _, event ->
                    if (event.actionMasked == android.view.MotionEvent.ACTION_UP) describe(item, true)
                    false
                }
            }
        }
        section(display, "画面实测")
        testOverlayRow = row(display, "屏幕实测字幕", "全屏预览字幕位置与切换效果，按任意键退出。")
        testOverlayRow.setOnClickListener {
            sounds.playConfirm()
            showFullscreenPreview()
        }

        section(display, "通用设置")
        presetRow = row(display, "外观预设", "一键切换常用字幕方案，之后仍可单独微调各项。") {
            CaptionAppearance.cyclePreset(this, it)
        }
        language = row(display, "字幕语言", "所有字幕共用：仅中文、仅原文或双语。") {
            CaptionAppearance.changeMode(this, it)
        }
        fun style(option: Option, title: String, hint: String, parent: LinearLayout = display) {
            styleRows[option] = row(parent, title, hint) {
                CaptionAppearance.changeOption(this, option, it)
            }
        }
        style(Option.TEXT_COLOR, "通用文字颜色", "未单独改色时，所有字幕统一使用此颜色。")
        style(Option.GAP, "行距", "双语上下排列时，中文与原文之间的间距。")
        style(Option.SOURCE_SIZE, "原文字号比例", "双语上下排列时，原文相对中文的大小。")
        style(Option.SAFE_MARGIN, "画面安全边距", "电视开启过扫描时整体向内收缩，防止四周字幕裁切。")
        offset = row(display, "HDMI 时间偏移", "调整字幕与画面同步，正值延后、负值提前。") {
            CaptionAppearance.adjustOffset(this, it * 50)
        }

        section(display, "NPC 对话")
        npcEnabledRow = row(display, "是否启用", "显示路人与过场对话字幕。") {
            CaptionAppearance.toggleNpcEnabled(this)
        }.apply { isToggle = true }
        showSpeakerRow = row(display, "显示说话人", "在 NPC 台词前显示说话人名称并高亮。") {
            CaptionAppearance.toggleShowSpeaker(this)
        }.apply { isToggle = true }
        layoutRow = row(display, "字幕布局", "显示在屏幕底部，或上方罗盘下方。") {
            CaptionAppearance.changeLayout(this, it)
        }
        margin = row(display, "距底部高度", "调整字幕离屏幕边缘的高度。") {
            CaptionAppearance.adjustMargin(this, it * 8)
        }
        alignment = row(display, "水平对齐", "调整字幕居左、居中或居右。") {
            CaptionAppearance.changeAlignment(this, it)
        }
        size = row(display, "字号", "调整对话字幕的文字大小。") {
            CaptionAppearance.changeSize(this, it)
        }
        style(Option.NPC_COLOR, "字体颜色", "单独设置对话字幕颜色。")
        style(Option.OUTLINE, "文字描边", "加重黑边，浅色画面下更清晰。")
        style(Option.SHADOW, "文字阴影", "调整文字背后的阴影深浅。")
        style(Option.BACKGROUND, "背景颜色", "为字幕加上底色，关闭则直接透明叠加。")
        style(Option.OPACITY, "背景不透明度", "数值越高，底色越遮挡后方画面。")

        section(display, "电台与音乐")
        radioEnabledRow = row(display, "是否启用", "在屏幕右侧显示电台节目与歌词。") {
            CaptionAppearance.toggleRadioEnabled(this)
        }.apply { isToggle = true }
        musicMatchRow = row(display, "音乐匹配所属电台", "开启时显示歌曲所属电台图标，关闭则显示通用音符。") {
            CaptionAppearance.toggleMusicMatchStation(this)
        }.apply { isToggle = true }
        radioSizeRow = row(display, "字号", "调整右侧歌词与电台名称的文字大小。") {
            CaptionAppearance.changeRadioSize(this, it)
        }
        style(Option.RADIO_COLOR, "电台字体颜色", "单独设置电台说话时的文字颜色。")
        style(Option.MUSIC_COLOR, "音乐字体颜色", "单独设置播放歌曲时的歌词颜色。")
        style(Option.RADIO_BG_OPACITY, "背景透明度", "调整右侧渐变底色的透明度。")
        style(Option.RADIO_HOLD_MS, "无声停留", "电台/歌词间歇无声时的卡片停留时长，避免频繁闪断。")

        section(display, "警方无线电")
        policeEnabledRow = row(display, "是否启用", "在屏幕左上角显示警用频道播报。") {
            if (PolicePackImporter(this).isInstalled()) {
                CaptionAppearance.togglePoliceEnabled(this)
            } else {
                message = "请先在「系统 → 警用电台扩展包」导入。"
            }
        }.apply {
            isToggle = true
            onStep = {
                if (PolicePackImporter(this@TvSubtitleActivity).isInstalled()) {
                    sounds.playTick()
                } else {
                    sounds.playBack()
                }
            }
        }
        details[policeEnabledRow] = {
            if (PolicePackImporter(this).isInstalled()) {
                "在屏幕左上角显示警用频道播报。"
            } else {
                "未导入警用扩展包，暂不可用。"
            }
        }
        policeSizeRow = row(display, "卡片大小", "「标准」刚好避开游戏左上角提示；「大号」字更大，但可能遮挡下方游戏提示。") {
            CaptionAppearance.changePoliceSize(this, it)
        }
        style(Option.POLICE_COLOR, "字体颜色", "单独设置警用播报的文字颜色。")
        style(Option.POLICE_BG_OPACITY, "背景透明度", "仅调整卡片底色透明度，边框和文字保持清晰。")
        style(Option.POLICE_HOLD_MS, "最短停留", "避免短播报一闪而过，关闭则随语音结束消失。")
        section(service, "EchoSub")
        start = row(service, "启动 EchoSub", "开启声音识别并切回所选 HDMI 画面。更换接口后请再次启动。")
        start.setOnClickListener { sounds.playConfirm(); prepareStart() }
        source = row(service, "HDMI 信号源", "左右键切换输入，默认优先选择已连接的 HDMI。") { step ->
            if (inputs.isNotEmpty()) {
                manualInput = inputs[Math.floorMod(inputs.indexOfFirst { it.key == selectedInput?.key } + step, inputs.size)].key
                message = ""
                updateInputs(inputs)
            }
        }
        stopRow = row(service, "停止 EchoSub", "停止识别并清除屏幕上的字幕，无障碍服务保持连接。")
        stopRow.setOnClickListener { sounds.playConfirm(); stopAll() }
        autoStandbyRow = row(service, "开机自动待命", "电视开机且无障碍就绪后自动在后台监听上次 HDMI 口，切入游戏画面即刻出字幕。") {
            TvSubtitleService.toggleAutoStandby(prefs)
        }.apply { isToggle = true }
        companionRow = row(service, "手机伴侣微调页", "开启局域网伴侣页，游玩中途可手机扫码微调时间偏移、开关字幕区并回看最近台词。") {
            val next = !TvCompanionServer.isEnabled(this)
            val url = TvCompanionServer.setEnabled(this, next)
            if (next && url == null) {
                TvCompanionServer.setEnabled(this, false)
                message = "未检测到局域网 IP，请确认电视已连接 Wi-Fi 或网线。"
            } else {
                message = ""
            }
        }.apply { isToggle = true }
        audioDiagRow = row(service, "HDMI 音频通路诊断", "按确认实时检测当前 HDMI 的数字音频设备、路由、电平与静音状态。")
        details[audioDiagRow] = {
            val snap = audioDiagSnapshot
            if (snap == null) {
                "按确认开始实时检测所选 HDMI 的音频通路与电平。\n\n若游戏无字幕，可借此快速排查是否为系统静音或主机输出格式非 Linear PCM。"
            } else {
                val barBlocks = ((snap.levelDb + 90f) / 9f).toInt().coerceIn(0, 10)
                val bar = "█".repeat(barBlocks) + "░".repeat(10 - barBlocks)
                val silencedText = when (snap.silenced) {
                    true -> "是（被系统静音）"
                    false -> "否"
                    null -> "未知"
                }
                "目标信号源：${snap.inputLabel}\n" +
                    "音频设备：${snap.hdmiDevicesSummary}\n" +
                    "当前路由：${snap.routedSummary}\n" +
                    "实时电平：$bar  ${snap.levelDb.toInt()} dB  (${snap.framesPerSec} 帧/秒)\n" +
                    "系统静音：$silencedText\n\n" +
                    snap.advice
            }
        }
        audioDiagRow.setOnClickListener {
            sounds.playConfirm()
            if (audioDiagJob != null) {
                stopAudioDiagnostics()
            } else {
                startAudioDiagnostics()
            }
            updateStatus()
        }
        section(service, "无障碍与权限")
        manage = row(service, "授权管理", "查看无障碍服务和授权状态，连接本机 ADB 或打开系统设置。")
        manage.setOnClickListener { sounds.playConfirm(); switchPage(Menu.ACCESS) }

        section(system, "应用")
        reset = row(system, "恢复字幕默认设置", "恢复默认位置、语言、文字样式、背景和时间偏移。保留授权和当前服务。")
        system.addView(choices)
        val cancel = row(choices, "取消", reset.description)
        val restore = row(choices, "确认恢复", reset.description)
        for (button in listOf(cancel, restore)) {
            button.layoutParams = LinearLayout.LayoutParams(0, px(38), 1f)
        }
        val version = packageManager.getPackageInfo(packageName, 0).versionName
        policeRow = row(system, "警用电台扩展包", "可选扩展，支持 U 盘或网页上传导入。")
        policeRow.setOnClickListener { sounds.playConfirm(); switchPage(Menu.POLICE) }
        packsStatusRow = row(system, "离线指纹库状态", "查看已加载的基础库与警用库版本及收录条数。")
        details[packsStatusRow] = { buildPacksSummary() }
        row(
            system,
            "关于 EchoSub",
            "EchoSub TV   v$version\n\n在电视本地识别 HDMI 游戏声音，显示同步双语字幕。"
        )
        licensesRow = row(system, "开源许可与致谢", "查看开源协议、上游致谢与字体授权。")
        licensesRow.setOnClickListener { sounds.playConfirm(); switchPage(Menu.LICENSES) }
        section(system, "交互与引导")
        style(Option.SENSITIVITY, "识别性能档位", "省电档降低 CPU 占用，极限档响应最快。", system)
        style(Option.HDMI_GAIN, "HDMI 输入增益", "电视数字音量偏小、轻声台词漏识别时可适当调高增益。", system)
        oledRow = row(system, "OLED 防烧屏保护", "定期微移角标与悬浮卡片像素，稳定运行时自动降低 ES 角标亮度。") {
            CaptionAppearance.toggleOledProtection(this)
        }.apply { isToggle = true }
        soundRow = row(system, "界面提示音", "开关遥控器操作音效，不影响游戏声音识别。") {
            TvUiSounds.toggle(prefs)
        }.apply { isToggle = true }
        indicatorRow = row(system, "工作状态角标", "识别时在右下角显示 ES 小图标。") {
            TvSubtitleService.toggleIndicator(prefs)
        }.apply { isToggle = true }
        rerunGuide = row(system, "重新运行首次引导", "重新设置权限、字幕语言和外观。")
        section(system, "设备")
        val info = row(system, "系统信息", "")
        val debug = row(system, "ADB 调试信息", "")
        details[info] = { TvDevice.current.info }
        details[debug] = {
            TvDevice.current.adbInfo +
                "\n\n授权时直接连接本机 127.0.0.1:${TvAccessibilityAccess.ADB_PORT}。"
        }
        section(access, "立即开始  /  授权管理")
        val consent = "开启网络 ADB 调试（端口 ${TvAccessibilityAccess.ADB_PORT}）后，按确认连接本机 ADB。\n\n" +
            "应用会优先申请安全设置写入权限以方便后续恢复；若固件限制该权限，将直接通过 ADB 启用字幕无障碍服务。请仅允许本次调试，完成后关闭调试。"
        permission = row(access, "连接本机 ADB 授权", consent)
        details[permission] = {
            val canWrite = TvAccessibilityAccess.canWrite(this)
            val state = TvAccessibilityService.status.value
            "无障碍服务    ${state.label}\n安全设置权限    ${if (canWrite) "已授权" else "未授权"}\n\n" +
                when {
                    authorizing -> "请根据下方进度操作。授权成功后可关闭网络调试。"
                    !canWrite -> consent
                    state == Status.DISCONNECTED -> "按确认启用字幕无障碍服务，无需再次通过 ADB 授权。"
                    else -> "无障碍服务已就绪，可以返回启动 EchoSub。"
                }
        }
        permission.setOnClickListener { sounds.playConfirm(); requestAccessibility() }
        openAccessRow = row(access, "打开无障碍设置", "在系统设置中打开或关闭「EchoSub 字幕」。服务仅用于显示字幕。")
        openAccessRow.setOnClickListener { sounds.playConfirm(); openAccessibility() }

        // Onboarding wizard rows
        var obFirstFocus: SettingsRow? = null
        var obStep0Primary: SettingsRow? = null
        lateinit var renderOnboarding: () -> Unit
        advanceOnboardingFromStep0 = {
            if (selectedPage == Menu.ONBOARDING && onboardingStep == 0) {
                val a11yReady = TvAccessibilityService.status.value == Status.READY
                if (a11yReady && TvAccessibilityAccess.hasAudio(this)) {
                    diagnosticError = null
                    onboardingStep = 1
                    message = ""
                    renderOnboarding()
                }
            }
        }
        fun step0PrimaryLabel(): String {
            val ready = TvAccessibilityService.status.value == Status.READY
            val hasAudio = TvAccessibilityAccess.hasAudio(this)
            val canWrite = TvAccessibilityAccess.canWrite(this)
            return when {
                authorizing -> "正在启用服务与权限…"
                ready && hasAudio -> "权限已就绪 · 下一步"
                canWrite && hasAudio -> "启用服务并完成授权"
                else -> "一键开启服务与权限"
            }
        }
        fun buildOnboardingStep() {
            onboarding.removeAllViews()
            obStep0Primary = null
            val title = when (onboardingStep) {
                0 -> "第 1 步 / 共 4 步  ·  权限与服务初始化"
                1 -> "第 2 步 / 共 4 步  ·  字幕语言"
                2 -> "第 3 步 / 共 4 步  ·  位置与字号"
                else -> "第 4 步 / 共 4 步  ·  背景与完成"
            }
            section(onboarding, title)
            when (onboardingStep) {
                0 -> {
                    val step0Hint = "EchoSub 将通过本机 ADB（端口 ${TvAccessibilityAccess.ADB_PORT}）一次性配置无障碍服务与录音权限，完成后自动进入下一步。\n\n" +
                        "请先开启电视「开发者模式 → 网络 ADB 调试」，再按确认。"
                    val obMain = row(onboarding, step0PrimaryLabel(), step0Hint)
                    obMain.setOnClickListener {
                        sounds.playConfirm()
                        val ready = TvAccessibilityService.status.value == Status.READY
                        if (ready && TvAccessibilityAccess.hasAudio(this)) {
                            advanceOnboardingFromStep0()
                        } else {
                            requestAccessibility()
                        }
                    }
                    obStep0Primary = obMain
                    obFirstFocus = obMain
                    row(onboarding, "打开系统无障碍设置", "若电视支持无障碍设置页，也可在此手动打开「EchoSub 字幕」。")
                        .setOnClickListener { sounds.playConfirm(); openAccessibility() }
                    row(onboarding, "跳过引导，直接进入主页", "稍后可在「立即开始 → 授权管理」中配置。")
                        .setOnClickListener {
                            sounds.playConfirm()
                            diagnosticError = null
                            prefs.edit().putBoolean(KEY_ONBOARDING_DONE, true).apply()
                            switchPage(Menu.SERVICE)
                        }
                }
                1 -> {
                    val obLang = row(onboarding, "字幕语言", "左右键切换：双语同一行、仅中文、仅原文或双语上下行，右侧实时预览。") {
                        CaptionAppearance.changeMode(this, it)
                    }
                    obLang.value = language.value
                    obFirstFocus = obLang
                    row(onboarding, "下一步", "继续调整字幕位置与字号。").setOnClickListener {
                        sounds.playConfirm()
                        onboardingStep = 2
                        renderOnboarding()
                    }
                    row(onboarding, "上一步", "返回权限与服务初始化。").setOnClickListener {
                        sounds.playBack()
                        onboardingStep = 0
                        renderOnboarding()
                    }
                }
                2 -> {
                    val obMargin = row(onboarding, "距底部高度", "左右键调整字幕距离屏幕底部的高度（0–160 dp）。") {
                        CaptionAppearance.adjustMargin(this, it * 8)
                    }
                    obMargin.value = margin.value
                    val obSize = row(onboarding, "字幕字号", "左右键调整字幕文字大小。") {
                        CaptionAppearance.changeSize(this, it)
                    }
                    obSize.value = size.value
                    obFirstFocus = obMargin
                    row(onboarding, "下一步", "继续选择字幕背景样式。").setOnClickListener {
                        sounds.playConfirm()
                        onboardingStep = 3
                        renderOnboarding()
                    }
                    row(onboarding, "上一步", "返回字幕语言设置。").setOnClickListener {
                        sounds.playBack()
                        onboardingStep = 1
                        renderOnboarding()
                    }
                }
                else -> {
                    val obBg = row(onboarding, "背景颜色", "为字幕添加底色以提高可读性；关闭可完全透出游戏画面。") {
                        CaptionAppearance.changeOption(this, Option.BACKGROUND, it)
                    }
                    obBg.value = styleRows[Option.BACKGROUND]?.value ?: ""
                    val obOpacity = row(onboarding, "背景不透明度", "数值越高透出的画面越少。") {
                        CaptionAppearance.changeOption(this, Option.OPACITY, it)
                    }
                    obOpacity.value = styleRows[Option.OPACITY]?.value ?: ""
                    obOpacity.visibility = if (CaptionAppearance.read(this).value(Option.BACKGROUND) != 0) View.VISIBLE else View.GONE
                    obFirstFocus = obBg
                    row(onboarding, "完成设置并进入主页", "保存当前设置，下次启动将直接进入「立即开始」主页。")
                        .setOnClickListener {
                            sounds.playConfirm()
                            diagnosticError = null
                            prefs.edit().putBoolean(KEY_ONBOARDING_DONE, true).apply()
                            message = ""
                            switchPage(Menu.SERVICE)
                        }
                    row(onboarding, "上一步", "返回位置与字号设置。").setOnClickListener {
                        sounds.playBack()
                        onboardingStep = 2
                        renderOnboarding()
                    }
                }
            }
        }
        renderOnboarding = {
            buildOnboardingStep()
            suppressFocusSound = true
            try {
                obFirstFocus?.let { target ->
                    describe(target, true)
                    target.post {
                        if (!isFinishing && !isDestroyed && selectedPage == Menu.ONBOARDING) {
                            suppressFocusSound = true
                            try {
                                target.requestFocus()
                            } finally {
                                suppressFocusSound = false
                            }
                        }
                    }
                }
            } finally {
                suppressFocusSound = false
            }
            updateStatus()
        }
        refreshOnboarding = {
            if (selectedPage == Menu.ONBOARDING) {
                when (onboardingStep) {
                    0 -> obStep0Primary?.text = step0PrimaryLabel()
                    1 -> (onboarding.getChildAt(1) as? SettingsRow)?.value = language.value
                    2 -> {
                        (onboarding.getChildAt(1) as? SettingsRow)?.value = margin.value
                        (onboarding.getChildAt(2) as? SettingsRow)?.value = size.value
                    }
                    3 -> {
                        val settings = CaptionAppearance.read(this)
                        (onboarding.getChildAt(1) as? SettingsRow)?.value = settings.label(Option.BACKGROUND)
                        (onboarding.getChildAt(2) as? SettingsRow)?.apply {
                            value = settings.label(Option.OPACITY)
                            visibility = if (settings.value(Option.BACKGROUND) != 0) View.VISIBLE else View.GONE
                        }
                    }
                }
            }
        }

        section(police, "系统  /  警用电台扩展包")
        val policeUsbRow = row(police, "从 U 盘 / 本地导入", "自动扫描 U 盘或本地存储中的 police_pack.zip 并导入；若未找到则打开文件选择器。")
        fun startUsbScan() {
            if (policeBusy) return
            policeBusy = true
            message = "正在扫描 U 盘与本地存储中的 police_pack.zip…"
            updateStatus()
            lifecycleScope.launch {
                val found = withContext(Dispatchers.IO) { TvPoliceUploadServer.findUsbPolicePack(applicationContext) }
                if (found != null) {
                    message = "已找到 ${found.name}，正在导入…"
                    updateStatus()
                    val result = PolicePackImporter(applicationContext).importFromFile(found) { p ->
                        val mb = p.bytesWritten / (1024 * 1024)
                        val pct = if (p.totalBytes > 0) ((p.bytesWritten * 100) / p.totalBytes).coerceIn(0, 100) else 0
                        runOnUiThread {
                            message = "正在导入警用库：$pct%（$mb MB · ${p.currentFile}）"
                            updateStatus()
                        }
                    }
                    policeBusy = false
                    message = result.fold(
                        onSuccess = { "警用电台扩展包导入成功！" },
                        onFailure = { it.message ?: "导入失败。" }
                    )
                    updateStatus()
                } else {
                    policeBusy = false
                    message = ""
                    try {
                        pickPoliceZip.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                    } catch (_: ActivityNotFoundException) {
                        message = "未在 U 盘或本地找到 police_pack.zip，请将文件放到 U 盘根目录后重试，或使用局域网网页上传。"
                        updateStatus()
                    }
                }
            }
        }
        policeUsbRow.setOnClickListener {
            if (policeBusy) return@setOnClickListener
            sounds.playConfirm()
            stopUploadServer()
            val needReadPerm = Build.VERSION.SDK_INT < 33 &&
                checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
            if (needReadPerm) {
                pendingUsbScan = { startUsbScan() }
                requestStoragePermission.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
            } else {
                startUsbScan()
            }
        }
        policeLanRow = row(police, "开启局域网网页上传", "在电视开启上传服务，用手机或电脑浏览器扫码上传 police_pack.zip，不占用双份存储。")
        policeLanRow.setOnClickListener {
            if (policeBusy) return@setOnClickListener
            sounds.playConfirm()
            val running = uploadServer?.isRunning == true
            if (running) {
                uploadServer?.stop()
                uploadServer = null
                uploadUrl = null
                message = "已关闭局域网上传服务。"
            } else {
                val server = TvPoliceUploadServer(
                    context = applicationContext,
                    scope = lifecycleScope,
                    onState = { text ->
                        runOnUiThread {
                            policeBusy = true
                            message = text
                            updateStatus()
                        }
                    },
                    onDone = { result ->
                        runOnUiThread {
                            policeBusy = false
                            uploadServer?.stop()
                            uploadServer = null
                            uploadUrl = null
                            message = result.fold(
                                onSuccess = { "警用电台扩展包导入成功！" },
                                onFailure = { it.message ?: "上传导入失败。" }
                            )
                            updateStatus()
                        }
                    }
                )
                val url = server.start()
                if (url != null) {
                    uploadServer = server
                    uploadUrl = url
                    message = "请在电脑或手机浏览器打开：$url"
                } else {
                    message = "未检测到局域网 IP，请确认电视已连接 Wi-Fi 或网线。"
                }
            }
            updateStatus()
        }
        policeRemoveRow = row(police, "移除警用电台扩展包", "删除已安装的警用库，释放电视存储空间。")
        policeRemoveRow.setOnClickListener {
            if (policeBusy) return@setOnClickListener
            sounds.playConfirm()
            lifecycleScope.launch {
                PolicePackImporter(applicationContext).remove()
                message = "已移除警用电台扩展包。"
                updateStatus()
            }
        }
        section(licenses, "系统  /  开源许可与致谢")
        val licensePrimaryRow = row(licenses, "本分支协议 (GNU GPL-3.0)", "")
        details[licensePrimaryRow] = {
            "EchoSub TV   v$version\n包名：$packageName\n仓库：github.com/njjnjjnjj/gtavi-echosub\n\n" +
                "本分支基于 GNU General Public License v3.0 开源发布，允许研究、修改与二次开发；" +
                "对外分发修改版或衍生 APK 时须同样以 GPL-3.0 公开全部源码。免费开源项目，谨防付费倒卖。"
        }
        section(licenses, "上游项目致谢")
        val upstreamAndroidRow = row(licenses, "gtavi-radio-zh-android", "")
        details[upstreamAndroidRow] = {
            "直接上游 · 原作者：cuicui-V5\n仓库：github.com/cuicui-V5/gtavi-radio-zh-android\n\n" +
                "提供 C++20 NDK 声学指纹引擎、HDMI 直采、无障碍双语字幕与 TV 基础架构。"
        }
        val upstreamGameSubRow = row(licenses, "Veyra-LocalizationPlus", "")
        details[upstreamGameSubRow] = {
            "源头项目 · 原作者：liusihang\n仓库：github.com/liusihang/Veyra-LocalizationPlus\n协议：GNU General Public License v3.0\n\n" +
                "提供核心声学指纹方案、GameSub 双语字幕与指纹数据包。"
        }
        section(licenses, "字体与第三方开源组件")
        val fontLicenseRow = row(licenses, "Noto Sans SC (SIL OFL 1.1)", "")
        details[fontLicenseRow] = {
            "Copyright 2014-2021 Adobe (http://www.adobe.com/), with Reserved Font Name 'Source'.\n\n" +
                "本应用内置 Noto Sans SC（Medium 500 / Bold 700）用于电视字幕与界面渲染，" +
                "遵循 SIL Open Font License 1.1，完整许可文本随包附在 assets/fonts/OFL.txt。"
        }
        val thirdPartyRow = row(licenses, "Dadb & ZXing Core (Apache-2.0)", "")
        details[thirdPartyRow] = {
            "• dev.mobile:dadb — 本机网络 ADB 一次性授权连接（Apache License 2.0）\n" +
                "• com.google.zxing:core — 局域网上传与设备诊断二维码生成（Apache License 2.0）"
        }
        val androidxRow = row(licenses, "AndroidX / Jetpack / Kotlin", "")
        details[androidxRow] = {
            "包含 AndroidX Core、Lifecycle、Activity、DataStore、SplashScreen 与 Kotlin 标准库及协程，" +
                "均遵循 Apache License 2.0。"
        }
        val firstRows = listOf(start, testOverlayRow, reset, permission, start, policeUsbRow, licensePrimaryRow)
        val tabButtons = listOf("立即开始", "字幕外观", "系统").map { label ->
            SlantedTabView(this, label, px(14).toFloat(), px(5).toFloat()).apply {
                isFocusable = true
                tabs.addView(this, LinearLayout.LayoutParams(px(108), -1).apply { rightMargin = px(2) })
            }
        }
        fun cancelReset(focus: Boolean) {
            if (choices.visibility != View.VISIBLE) return
            reset.visibility = View.VISIBLE
            if (focus) {
                suppressFocusSound = true
                switchingPage = true
                try {
                    reset.requestFocus()
                    choices.visibility = View.GONE
                    describe(reset, true)
                } finally {
                    switchingPage = false
                    suppressFocusSound = false
                }
            } else {
                choices.visibility = View.GONE
            }
        }
        dismissChoices = { cancelReset(false) }
        cancel.nextFocusRightId = restore.id
        restore.nextFocusLeftId = cancel.id
        reset.setOnClickListener {
            sounds.playConfirm()
            choices.visibility = View.VISIBLE
            describe(cancel, true)
            cancel.post {
                if (!isFinishing && !isDestroyed && choices.visibility == View.VISIBLE) {
                    suppressFocusSound = true
                    try {
                        cancel.requestFocus()
                    } finally {
                        suppressFocusSound = false
                    }
                }
            }
        }
        cancel.setOnClickListener { sounds.playBack(); cancelReset(true) }
        restore.setOnClickListener {
            sounds.playConfirm()
            CaptionAppearance.restoreDefaults(this)
            cancelReset(true)
            message = "已恢复字幕默认设置。"
            updateStatus()
        }
        for (button in listOf(cancel, restore)) {
            button.setOnKeyListener { _, key, event ->
                if (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN) {
                    if (event.action == KeyEvent.ACTION_DOWN) cancelReset(true)
                    true
                } else false
            }
        }

        fun select(page: Menu, focusRow: Boolean) {
            val previous = selectedPage
            val index = page.ordinal
            selectedPage = page
            switchingPage = true
            try {
                cancelReset(false)
                if (previous != page && !authorizing) message = ""
                val isGuide = page == Menu.ONBOARDING
                tabs.visibility = if (isGuide) View.GONE else View.VISIBLE
                val nested = page == Menu.ACCESS || page == Menu.POLICE || page == Menu.LICENSES
                val tab = when (page) {
                    Menu.ACCESS -> Menu.SERVICE.ordinal
                    Menu.POLICE, Menu.LICENSES -> Menu.SYSTEM.ordinal
                    else -> index
                }
                if (previous == Menu.POLICE && page != Menu.POLICE) {
                    stopUploadServer()
                }
                if (focusRow) {
                    // Temporarily block tabButtons from stealing focus while hiding the outgoing panel.
                    tabButtons.forEach { it.isFocusable = false }
                }
                panels[index].visibility = View.VISIBLE
                panels.forEachIndexed { i, panel -> if (i != index) panel.visibility = View.GONE }
                tabButtons.forEachIndexed { i, button ->
                    button.isFocusable = !nested && !isGuide
                    button.isClickable = !nested && !isGuide
                    button.setSelectedTab(i == tab)
                }
                if (isGuide) {
                    renderOnboarding()
                } else {
                    val target = when {
                        page == accessReturnPage && previous == Menu.ACCESS -> accessOrigin
                        page == policeReturnPage && previous == Menu.POLICE -> policeRow
                        page == licensesReturnPage && previous == Menu.LICENSES -> licensesRow
                        page == onboardingReturnPage && previous == Menu.ONBOARDING -> onboardingReturnRow ?: firstRows[index]
                        else -> firstRows[index]
                    }
                    describe(target, focusRow)
                    suppressFocusSound = true
                    try {
                        if (focusRow) {
                            target.requestFocus()
                            target.post {
                                if (!isFinishing && !isDestroyed && selectedPage == page) {
                                    suppressFocusSound = true
                                    try {
                                        target.requestFocus()
                                    } finally {
                                        suppressFocusSound = false
                                    }
                                }
                            }
                        } else footer.setHints(listOf(
                            HintItem(HintIcon.DPAD_LR, "切换页签"),
                            HintItem(HintIcon.DPAD_UD, "进入列表"),
                            HintItem(HintIcon.BACK, if (page == Menu.SERVICE) "退到后台" else "返回开始")
                        ))
                    } finally {
                        suppressFocusSound = false
                    }
                }
                if (previous != page && (nested || previous == Menu.ACCESS || previous == Menu.POLICE || previous == Menu.LICENSES)) {
                    panels[index].apply {
                        animate().cancel()
                        translationX = px(22) * if (previous.ordinal < index) 1f else -1f
                        animate().translationX(0f).setDuration(150).start()
                    }
                }
                updateStatus()
            } finally {
                switchingPage = false
            }
        }
        rerunGuide.setOnClickListener {
            sounds.playConfirm()
            onboardingReturnPage = selectedPage
            onboardingReturnRow = rerunGuide
            onboardingStep = 0
            select(Menu.ONBOARDING, true)
        }
        tabButtons.forEachIndexed { i, tab ->
            val page = Menu.values()[i]
            tab.id = View.generateViewId()
            tab.setOnClickListener { sounds.playConfirm(); select(page, true) }
            tab.setOnFocusChangeListener { _, focused ->
                if (focused) {
                    if (!switchingPage) {
                        if (!suppressFocusSound) sounds.playTick()
                        select(page, false)
                    } else {
                        tab.invalidate()
                    }
                } else {
                    tab.invalidate()
                }
            }
            tab.setOnKeyListener { _, key, event ->
                if (key == KeyEvent.KEYCODE_DPAD_DOWN && event.action == KeyEvent.ACTION_DOWN) {
                    sounds.playTick()
                    select(page, true)
                    true
                } else false
            }
            firstRows[i].nextFocusUpId = tab.id
        }
        for (i in tabButtons.indices) {
            if (i > 0) tabButtons[i].nextFocusLeftId = tabButtons[i - 1].id
            if (i + 1 < tabButtons.size) tabButtons[i].nextFocusRightId = tabButtons[i + 1].id
            tabButtons[i].nextFocusDownId = firstRows[i].id
        }
        switchPage = { page ->
            if (page == Menu.ACCESS && selectedPage != Menu.ACCESS) {
                accessReturnPage = selectedPage
                accessOrigin = if (current === start) start else manage
            } else if (page == Menu.POLICE && selectedPage != Menu.POLICE) {
                policeReturnPage = selectedPage
            } else if (page == Menu.LICENSES && selectedPage != Menu.LICENSES) {
                licensesReturnPage = selectedPage
            }
            select(page, true)
        }
        accessOrigin = manage
        onBackPressedDispatcher.addCallback(this) {
            when {
                ::fullscreenPreview.isInitialized && fullscreenPreview.isActive -> {
                    sounds.playBack()
                    fullscreenPreview.hide()
                }
                choices.visibility == View.VISIBLE -> {
                    sounds.playBack()
                    cancelReset(true)
                }
                selectedPage == Menu.ONBOARDING && onboardingStep > 0 -> {
                    sounds.playBack()
                    onboardingStep -= 1
                    renderOnboarding()
                }
                selectedPage == Menu.ONBOARDING -> {
                    sounds.playBack()
                    val backPage = onboardingReturnPage
                    onboardingReturnPage = null
                    if (backPage != null) {
                        select(backPage, true)
                    } else {
                        moveTaskToBack(true)
                    }
                }
                selectedPage == Menu.ACCESS -> {
                    sounds.playBack()
                    select(accessReturnPage, true)
                }
                selectedPage == Menu.POLICE -> {
                    sounds.playBack()
                    stopUploadServer()
                    select(policeReturnPage, true)
                }
                selectedPage == Menu.LICENSES -> {
                    sounds.playBack()
                    select(licensesReturnPage, true)
                }
                tabButtons.none { it.hasFocus() } -> {
                    sounds.playBack()
                    tabButtons[selectedPage.ordinal].requestFocus()
                }
                selectedPage != Menu.SERVICE -> {
                    sounds.playBack()
                    tabButtons[Menu.SERVICE.ordinal].requestFocus()
                }
                else -> {
                    sounds.playBack()
                    moveTaskToBack(true)
                }
            }
        }
        host.addView(root, 0, FrameLayout.LayoutParams(-1, -1))
        fullscreenPreview = FullscreenPreviewController(
            context = this,
            px = ::px,
            onDismissRequested = {
                sounds.playBack()
                fullscreenPreview.hide()
            },
            onHidden = { restoreFocus ->
                if (restoreFocus && ::testOverlayRow.isInitialized && selectedPage == Menu.DISPLAY) {
                    suppressFocusSound = true
                    try {
                        testOverlayRow.requestFocus()
                    } finally {
                        suppressFocusSound = false
                    }
                }
            }
        ).also { it.attachTo(host) }
        updateStatus()
        source.value = "正在检测…"
        select(initialPage, true)
        if (TvAccessibilityAccess.canWrite(this) && TvAccessibilityService.status.value == Status.DISCONNECTED) {
            lifecycleScope.launch {
                runCatching { TvAccessibilityAccess.enable(applicationContext) }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                HdmiInput.observe(this@TvSubtitleActivity).collect { updateInputs(it) }
            }
        }
        lifecycleScope.launch {
            TvAccessibilityService.status.collect { state ->
                if (!authorizing) message = ""
                if (state == Status.READY) {
                    diagnosticError = null
                    advanceOnboardingFromStep0()
                }
                updateStatus()
            }
        }
    }

    private fun updateInputs(available: List<HdmiInput>) {
        inputs = available
        val remembered = manualInput ?: HdmiInput.lastInputKey(prefs)
        if (inputs.isNotEmpty() && inputs.none { it.key == manualInput }) manualInput = null
        selectedInput = HdmiInput.preferred(inputs, remembered, HdmiInput.active(this), HdmiInput.profile?.port)
        source.value = selectedInput?.let {
            it.label + when {
                it.connected -> " · 已连接"
                it.unavailable -> " · 未就绪"
                else -> ""
            }
        } ?: "未检测到输入"
        updatePreview()
    }

    private fun updatePreview() {
        if (previewSource && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            hdmiPreview.show(selectedInput)
        } else hdmiPreview.reset()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (::fullscreenPreview.isInitialized && fullscreenPreview.isActive) {
            val code = event.keyCode
            val isVolumeKey = code == KeyEvent.KEYCODE_VOLUME_UP ||
                code == KeyEvent.KEYCODE_VOLUME_DOWN ||
                code == KeyEvent.KEYCODE_VOLUME_MUTE
            if (isVolumeKey) return super.dispatchKeyEvent(event)
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                sounds.playBack()
                fullscreenPreview.hide()
            }
            return true
        }
        if (!::switchPage.isInitialized) return super.dispatchKeyEvent(event)
        val code = event.keyCode
        if (code == KeyEvent.KEYCODE_BUTTON_B) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) onBackPressedDispatcher.onBackPressed()
            return true
        }
        if (code == KeyEvent.KEYCODE_BUTTON_A) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) currentFocus?.performClick()
            return true
        }
        val step = when (code) {
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_PAGE_UP -> -1
            KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_PAGE_DOWN -> 1
            else -> return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && selectedPage.ordinal <= Menu.SYSTEM.ordinal) {
            sounds.playTick()
            switchPage(Menu.values()[Math.floorMod(selectedPage.ordinal + step, Menu.SYSTEM.ordinal + 1)])
        }
        return true
    }

    private fun requestAccessibility() {
        if (authorizing) return
        if (TvAccessibilityAccess.canWrite(this) && TvAccessibilityAccess.hasAudio(this)) {
            if (TvAccessibilityService.status.value == Status.DISCONNECTED) enableAccessibility(grant = false)
            return
        }
        enableAccessibility(grant = true)
    }

    private fun enableAccessibility(grant: Boolean) {
        if (authorizing) return
        authorizing = true
        message = if (grant) "1 / 2    正在准备本机 ADB 连接…" else "正在启用字幕服务…"
        updateStatus()
        lifecycleScope.launch {
            try {
                if (grant) {
                    val grantedWrite = TvAccessibilityAccess.grant(applicationContext) {
                        message = "2 / 2    正在连接本机 ADB（端口 ${TvAccessibilityAccess.ADB_PORT}），请在 60 秒内允许本次调试。"
                        updateStatus()
                    }
                    message = if (grantedWrite) "已授权，等待系统连接字幕服务…"
                        else "已通过 ADB 写入配置，等待系统连接字幕服务…"
                    updateStatus()
                    if (grantedWrite && TvAccessibilityService.status.value == Status.DISCONNECTED) {
                        TvAccessibilityAccess.enable(applicationContext)
                    }
                } else if (TvAccessibilityService.status.value == Status.DISCONNECTED) {
                    TvAccessibilityAccess.enable(applicationContext)
                }
                val connected = withTimeoutOrNull(8000) {
                    TvAccessibilityService.status.first { it != Status.DISCONNECTED }
                }
                message = when {
                    connected == null -> {
                        diagnosticError = "a11y_not_bound"
                        "已提交启用，服务尚未连接。请在无障碍服务设置中检查 EchoSub 开关。"
                    }
                    grant -> {
                        diagnosticError = null
                        "字幕服务已连接，可以关闭 ADB 调试。"
                    }
                    else -> {
                        diagnosticError = null
                        "字幕服务已连接。"
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: TvAccessibilityAccess.ConnectionFailure) {
                diagnosticError = "adb_connect_refused"
                message = "无法连接本机 ADB（端口 ${TvAccessibilityAccess.ADB_PORT}），请确认已在开发者选项中开启网络 ADB 调试。"
            } catch (_: SocketTimeoutException) {
                diagnosticError = "adb_timeout"
                message = "ADB 授权超时，请重试并允许本次调试。"
            } catch (failure: Exception) {
                Log.w("EchoSubTv", "Accessibility setup failed", failure)
                diagnosticError = if (TvAccessibilityAccess.canWrite(this@TvSubtitleActivity)) "a11y_enable_failed" else "adb_auth_failed"
                message = if (TvAccessibilityAccess.canWrite(this@TvSubtitleActivity))
                    "已获写入权限，但启用失败。请在无障碍服务设置中手动启用。"
                else "未获得授权。请确认电视支持网络 ADB（端口 ${TvAccessibilityAccess.ADB_PORT}）并允许调试，或使用无障碍服务设置。"
            } finally {
                authorizing = false
                updateStatus()
            }
        }
    }

    private fun openAccessibility() {
        try {
            message = ""
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            diagnosticError = "no_accessibility_ui"
            message = "电视没有无障碍设置页。请尝试本机 ADB 授权或配套脚本。"
        } catch (_: SecurityException) {
            diagnosticError = "accessibility_ui_blocked"
            message = "系统限制打开无障碍设置。请尝试本机 ADB 授权或配套脚本。"
        }
        updateStatus()
    }

    private fun stopAll() {
        pendingInput = null
        stopService(Intent(this, TvSubtitleService::class.java))
        prefs.edit().putString(TvMode.KEY, TvMode.OFF.name)
            .remove(TvSubtitleService.KEY_ERROR).apply()
        message = "字幕已停止。"
        updateStatus()
    }

    override fun onResume() {
        super.onResume()
        TvSubtitleService.homeVisible.value = true
        prefs.registerOnSharedPreferenceChangeListener(preferenceListener)
        updateStatus()
    }

    private fun showFullscreenPreview() {
        if (::fullscreenPreview.isInitialized) {
            fullscreenPreview.show(CaptionAppearance.read(this))
        }
    }

    override fun onPause() {
        stopAudioDiagnostics()
        if (::fullscreenPreview.isInitialized && fullscreenPreview.isActive) {
            fullscreenPreview.hide(restoreFocus = false)
        }
        if (::hdmiPreview.isInitialized) hdmiPreview.reset()
        prefs.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        super.onPause()
    }

    private fun startAudioDiagnostics() {
        stopAudioDiagnostics()
        val target = selectedInput
        audioDiagJob = lifecycleScope.launch {
            HdmiAudioDiagnostics.probe(applicationContext, target).collect { snap ->
                audioDiagSnapshot = snap
                refreshDetails()
                updateStatus()
            }
        }
    }

    private fun stopAudioDiagnostics() {
        audioDiagJob?.cancel()
        audioDiagJob = null
        audioDiagSnapshot = null
    }

    private fun stopUploadServer() {
        if (uploadServer != null || uploadUrl != null) {
            uploadServer?.stop()
            uploadServer = null
            uploadUrl = null
        }
    }

    override fun onStop() {
        super.onStop()
        if (::fullscreenPreview.isInitialized) fullscreenPreview.hide(restoreFocus = false)
        stopUploadServer()
        TvSubtitleService.homeVisible.value = false
    }

    override fun onDestroy() {
        if (::fullscreenPreview.isInitialized) fullscreenPreview.hide(restoreFocus = false)
        stopUploadServer()
        if (::sounds.isInitialized) sounds.release()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("page", selectedPage.ordinal)
        outState.putInt("onboarding_step", onboardingStep)
        outState.putString("pending_input", pendingInput)
        outState.putString("manual_input", manualInput)
        super.onSaveInstanceState(outState)
    }

    private fun prepareStart() {
        val input = selectedInput
        if (input == null || input.unavailable) {
            message = "请接入 HDMI 信号源并唤醒设备。"
            updateStatus()
            return
        }
        if (TvAccessibilityService.status.value == Status.DISCONNECTED || !TvAccessibilityAccess.hasAudio(this)) {
            switchPage(Menu.ACCESS)
            if (!TvAccessibilityAccess.hasAudio(this)) {
                message = "未授予录音权限，请通过本机 ADB 一键授权。"
                updateStatus()
            }
            return
        }
        pendingInput = input.key
        message = ""
        continueStart()
    }

    private fun continueStart() {
        val input = pendingInput ?: return
        pendingInput = null
        if (TvAccessibilityService.status.value == Status.DISCONNECTED) {
            message = "无障碍服务已断开，请重新启用。"
            updateStatus()
            return
        }
        try {
            HdmiInput.saveLastInputKey(prefs, input)
            prefs.edit().remove(TvSubtitleService.KEY_ERROR).apply()
            ContextCompat.startForegroundService(this, Intent(this, TvSubtitleService::class.java)
                .setAction(TvSubtitleService.ACTION_START).putExtra(TvSubtitleService.EXTRA_INPUT, input))
            message = ""
            updateStatus()
            openHdmiInput(inputs.find { it.key == input } ?: selectedInput)
        } catch (failure: RuntimeException) {
            message = "无法启动字幕服务：${failure.message}"
            updateStatus()
        }
    }

    private fun openHdmiInput(input: HdmiInput?) {
        if (::hdmiPreview.isInitialized) hdmiPreview.reset()
        if (input != null && input.switchTo(this)) {
            return
        }
        moveTaskToBack(true)
    }

    private fun updateStatus() {
        if (!::preview.isInitialized) return
        val canWrite = TvAccessibilityAccess.canWrite(this)
        permission.text = when {
            authorizing -> "正在启用字幕服务…"
            canWrite && TvAccessibilityService.status.value != Status.DISCONNECTED -> "授权状态"
            canWrite -> "启用字幕无障碍服务"
            else -> "连接本机 ADB 授权"
        }
        refreshDetails()
        val settings = CaptionAppearance.read(this)
        presetRow.value = CaptionAppearance.currentPreset(this).label
        language.value = "${settings.mode.label}    ${settings.mode.ordinal + 1} / ${CaptionMode.values().size}"
        npcEnabledRow.toggleChecked = settings.npcEnabled
        npcEnabledRow.value = if (settings.npcEnabled) "开启" else "关闭"
        showSpeakerRow.toggleChecked = settings.showSpeaker
        showSpeakerRow.value = if (settings.showSpeaker) "开启" else "关闭"
        layoutRow.value = settings.layout.label
        margin.text = if (settings.layout == CaptionAppearance.LayoutPosition.BELOW_COMPASS) "距顶部高度" else "距底部高度"
        margin.value = "${settings.activeMarginDp()} dp"
        alignment.value = settings.alignment.label
        size.value = "${settings.size.label}    ${settings.size.ordinal + 1} / ${CaptionAppearance.Size.values().size}"
        radioEnabledRow.toggleChecked = settings.radioEnabled
        radioEnabledRow.value = if (settings.radioEnabled) "开启" else "关闭"
        musicMatchRow.toggleChecked = settings.musicMatchStation
        musicMatchRow.value = if (settings.musicMatchStation) "开启" else "关闭"
        radioSizeRow.value = "${settings.radioSize.label}    ${settings.radioSize.ordinal + 1} / ${CaptionAppearance.StreamSize.values().size}"
        val policeInstalled = PolicePackImporter(this).isInstalled()
        val effectivePolice = policeInstalled && settings.policeEnabled
        policeEnabledRow.optionDisabled = !policeInstalled
        policeEnabledRow.toggleChecked = effectivePolice
        policeEnabledRow.value = when {
            !policeInstalled -> "未导入"
            effectivePolice -> "开启"
            else -> "关闭"
        }
        policeSizeRow.value = "${settings.policeSize.label}    ${settings.policeSize.ordinal + 1} / ${CaptionAppearance.PoliceCardSize.values().size}"
        offset.value = "${if (settings.offsetMs > 0) "+" else ""}${settings.offsetMs} ms"

        val npcVis = if (settings.npcEnabled) View.VISIBLE else View.GONE
        showSpeakerRow.visibility = npcVis
        layoutRow.visibility = npcVis
        margin.visibility = npcVis
        alignment.visibility = npcVis
        size.visibility = npcVis

        val radioVis = if (settings.radioEnabled) View.VISIBLE else View.GONE
        musicMatchRow.visibility = radioVis
        radioSizeRow.visibility = radioVis

        val policeVis = if (effectivePolice) View.VISIBLE else View.GONE
        policeSizeRow.visibility = policeVis
        val soundOn = TvUiSounds.isEnabled(prefs)
        soundRow.toggleChecked = soundOn
        soundRow.value = if (soundOn) "开启" else "关闭"
        val indicatorOn = TvSubtitleService.isIndicatorEnabled(prefs)
        indicatorRow.toggleChecked = indicatorOn
        indicatorRow.value = if (indicatorOn) "开启" else "关闭"
        oledRow.toggleChecked = settings.oledProtection
        oledRow.value = if (settings.oledProtection) "开启" else "关闭"
        val standbyOn = TvSubtitleService.isAutoStandbyEnabled(prefs)
        autoStandbyRow.toggleChecked = standbyOn
        autoStandbyRow.value = if (standbyOn) "开启" else "关闭"
        val companionOn = TvCompanionServer.isEnabled(this)
        if (companionOn && !TvCompanionServer.isRunning) {
            TvCompanionServer.start(applicationContext)
        }
        companionRow.toggleChecked = companionOn && TvCompanionServer.isRunning
        companionRow.value = if (companionOn && TvCompanionServer.isRunning) "已开启" else "关闭"
        audioDiagRow.value = when {
            audioDiagJob != null && audioDiagSnapshot?.healthy == true -> "通路正常"
            audioDiagJob != null -> "检测中…"
            else -> "按确认检测"
        }
        policeRow.value = if (policeInstalled) "已安装" else "未安装（可选）"
        val installedPacksCount = ResourcePackManager(applicationContext).listInstalledPacks().size
        packsStatusRow.value = if (installedPacksCount > 0) "已就绪 · $installedPacksCount 库" else "首次启动释放"
        policeLanRow.text = if (uploadServer?.isRunning == true) "关闭局域网网页上传" else "开启局域网网页上传"
        policeRemoveRow.visibility = if (policeInstalled) View.VISIBLE else View.GONE
        val state = TvAccessibilityService.status.value
        connection.text = if (selectedPage == Menu.ONBOARDING) {
            "引导设置  ·  ${onboardingStep + 1} / 4"
        } else {
            "无障碍服务  ·  ${state.label}"
        }
        styleRows.forEach { (option, item) ->
            item.value = settings.label(option)
            val visible = when (option) {
                Option.GAP, Option.SOURCE_SIZE -> settings.mode == CaptionMode.STACKED
                Option.NPC_COLOR, Option.OUTLINE, Option.SHADOW, Option.BACKGROUND -> settings.npcEnabled
                Option.OPACITY -> settings.npcEnabled && settings.value(Option.BACKGROUND) != 0
                Option.RADIO_COLOR, Option.MUSIC_COLOR, Option.RADIO_BG_OPACITY, Option.RADIO_HOLD_MS -> settings.radioEnabled
                Option.POLICE_COLOR, Option.POLICE_BG_OPACITY, Option.POLICE_HOLD_MS -> effectivePolice
                else -> true
            }
            item.visibility = if (visible) View.VISIBLE else View.GONE
        }
        val focused = focusedRow
        status.text = when {
            selectedPage == Menu.POLICE && message.isNotEmpty() -> message
            selectedPage == Menu.POLICE && focused === policeLanRow && uploadUrl != null ->
                "请在电脑或手机浏览器打开：$uploadUrl"
            selectedPage == Menu.POLICE ->
                if (policeInstalled) "警用电台扩展包已安装。" else "当前未安装警用电台扩展包。"
            message.isNotEmpty() -> message
            selectedPage == Menu.ONBOARDING -> if (onboardingStep == 0) "无障碍服务  ·  ${state.label}" else ""
            prefs.contains(TvSubtitleService.KEY_ERROR) -> prefs.getString(TvSubtitleService.KEY_ERROR, "")
            focused === source -> selectedInput?.let {
                val st = when {
                    it.state == android.media.tv.TvInputManager.INPUT_STATE_CONNECTED_STANDBY -> "待机"
                    it.unavailable -> "未连接"
                    it.connected -> "已连接"
                    else -> "可用"
                }
                "当前输入：${it.label} · $st"
            } ?: "未检测到 HDMI 信号源"
            focused === start -> when {
                TvSubtitleService.running && TvMode.read(prefs) == TvMode.HDMI ->
                    "直采已开启 · ${prefs.getString(TvSubtitleService.KEY_HDMI, "准备中")}。返回游戏后自动恢复。"
                state == Status.DISCONNECTED -> "无障碍服务未连接，按确认将自动前往授权。"
                else -> "无障碍服务已就绪，按确认启动并切入 HDMI 画面。"
            }
            focused === policeRow -> if (policeInstalled) "当前状态：已安装" else "当前状态：未安装（可选）"
            focused === policeEnabledRow && !policeInstalled -> "请先在「系统 → 警用电台扩展包」导入。"
            focused != null && focused.isAdjustable && focused.value.isNotBlank() ->
                "当前设置：${focused.value.replace(Regex("\\s{2,}"), " · ")}"
            TvSubtitleService.running && TvMode.read(prefs) == TvMode.HDMI ->
                "直采已开启 · ${prefs.getString(TvSubtitleService.KEY_HDMI, "准备中")}。返回游戏后自动恢复。"
            state == Status.DISCONNECTED -> "无障碍服务未连接，请前往「授权管理」开启。"
            else -> ""
        }
        val showDiagQr = diagnosticError != null &&
            ((selectedPage == Menu.ONBOARDING && onboardingStep == 0) || selectedPage == Menu.ACCESS)
        val showUploadQr = selectedPage == Menu.POLICE && uploadUrl != null && focusedRow === policeLanRow
        val companionUrl = TvCompanionServer.url()
        val showCompanionQr = selectedPage == Menu.SERVICE && companionUrl != null && focusedRow === companionRow
        if (showUploadQr) {
            val url = uploadUrl!!
            val bmp = TvDiagnosticsQr.render(url, px(132))
            if (bmp != null) {
                qrImage.setImageBitmap(bmp)
                qrCaption.text = "手机扫码打开上传页\n$url"
                qrBox.visibility = View.VISIBLE
            } else {
                qrBox.visibility = View.GONE
            }
        } else if (showCompanionQr) {
            val bmp = TvDiagnosticsQr.render(companionUrl!!, px(132))
            if (bmp != null) {
                qrImage.setImageBitmap(bmp)
                qrCaption.text = "手机扫码微调参数与回看台词\n$companionUrl"
                qrBox.visibility = View.VISIBLE
            } else {
                qrBox.visibility = View.GONE
            }
        } else if (showDiagQr) {
            val payload = TvDiagnosticsQr.buildPayload(this, diagnosticError!!, inputs)
            val bmp = TvDiagnosticsQr.render(payload, px(132))
            if (bmp != null) {
                qrImage.setImageBitmap(bmp)
                qrCaption.text = "设备兼容信息二维码（手机扫码可复制并反馈）"
                qrBox.visibility = View.VISIBLE
            } else {
                qrBox.visibility = View.GONE
            }
        } else {
            qrBox.visibility = View.GONE
        }
        refreshOnboarding()
        val activeRegion = when {
            selectedPage == Menu.DISPLAY && (
                focusedRow === npcEnabledRow || focusedRow === showSpeakerRow || focusedRow === layoutRow ||
                    focusedRow === margin || focusedRow === alignment || focusedRow === size ||
                    focusedRow === styleRows[Option.NPC_COLOR] || focusedRow === styleRows[Option.OUTLINE] ||
                    focusedRow === styleRows[Option.SHADOW] || focusedRow === styleRows[Option.BACKGROUND] ||
                    focusedRow === styleRows[Option.OPACITY]
                ) -> PreviewFocusRegion.NPC
            selectedPage == Menu.DISPLAY && (
                focusedRow === radioEnabledRow || focusedRow === musicMatchRow ||
                    focusedRow === radioSizeRow || focusedRow === styleRows[Option.RADIO_COLOR] ||
                    focusedRow === styleRows[Option.MUSIC_COLOR] || focusedRow === styleRows[Option.RADIO_BG_OPACITY] ||
                    focusedRow === styleRows[Option.RADIO_HOLD_MS]
                ) -> PreviewFocusRegion.RADIO
            selectedPage == Menu.DISPLAY && (
                focusedRow === policeEnabledRow || focusedRow === policeSizeRow ||
                    focusedRow === styleRows[Option.POLICE_COLOR] || focusedRow === styleRows[Option.POLICE_BG_OPACITY] ||
                    focusedRow === styleRows[Option.POLICE_HOLD_MS]
                ) -> PreviewFocusRegion.POLICE
            selectedPage == Menu.ONBOARDING && onboardingStep >= 2 -> PreviewFocusRegion.NPC
            else -> PreviewFocusRegion.NONE
        }
        preview.update(
            settings = settings,
            previewMusicSample = focusedRow === musicMatchRow,
            activeRegion = activeRegion,
            policeAvailable = policeInstalled
        )
    }

    private fun buildPacksSummary(): String {
        val packs = ResourcePackManager(applicationContext).listInstalledPacks()
        if (packs.isEmpty()) {
            return "基础指纹库（电台 / 音乐 / NPC）将在首次启动 EchoSub 时自动释放到电视本地存储。"
        }
        return buildString {
            packs.forEachIndexed { idx, p ->
                if (idx > 0) append("\n")
                val ed = p.edition.ifBlank { "内置" }
                val conv = if (p.conversationsFile != null) " · 上下文" else ""
                append("${p.name}  [$ed]\n")
                append("  曲目/片段 ${p.tracks}  ·  字幕句 ${p.cues}$conv")
            }
        }
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun text(value: String, size: Int, bold: Boolean = false) = TextView(this).apply {
        text = value
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px(size).toFloat())
        setTextColor(Color.WHITE)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        includeFontPadding = false
        setLineSpacing(px(2).toFloat(), 1f)
    }

    private fun px(units: Int): Int {
        val display = resources.displayMetrics
        return (units * minOf(display.widthPixels / 960f, display.heightPixels / 540f) + .5f).toInt()
    }

    companion object {
        private const val KEY_ONBOARDING_DONE = "tv_onboarding_done"
    }
}
