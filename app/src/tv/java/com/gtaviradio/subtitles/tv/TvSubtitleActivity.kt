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
import android.widget.ImageView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.net.SocketTimeoutException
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
    private lateinit var language: SettingsRow
    private lateinit var size: SettingsRow
    private val styleRows = mutableMapOf<Option, SettingsRow>()
    private lateinit var alignment: SettingsRow
    private lateinit var margin: SettingsRow
    private lateinit var offset: SettingsRow
    private lateinit var preview: CaptionHudView
    private enum class Menu { DISPLAY, SERVICE, SYSTEM, ACCESS, PORT }
    private var selectedPage = Menu.DISPLAY
    private lateinit var switchPage: (Menu) -> Unit
    private lateinit var accessOrigin: SettingsRow
    private lateinit var manual: SettingsRow
    private lateinit var refreshDetails: () -> Unit
    private var discovery: LocalAdbDiscovery.Result? = null
    private var lastPort: Int? = null
    private val prefs by lazy { TvMode.preferences(this) }
    private var message = ""
    private lateinit var source: SettingsRow
    private lateinit var start: SettingsRow
    private lateinit var hdmiPreview: HdmiPreview
    private var previewSource = false
    private var inputs = emptyList<HdmiInput>()
    private var selectedInput: HdmiInput? = null
    private var manualInput: String? = null
    private var pendingInput: String? = null
    private var authorizing = false
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> updateStatus() }

    private val requestNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) message = "通知权限未授予；服务仍可运行，可从本页停止。"
        continueStart()
    }
    private val requestAudio = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) requestNotificationThenStart()
        else {
            pendingInput = null
            message = "未授予录音权限，不能使用 HDMI 采集。"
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
        val host = FrameLayout(this)
        setContentView(host)
        if (savedInstanceState != null) {
            showSettings(host, Menu.values().getOrNull(savedInstanceState.getInt("page")) ?: Menu.DISPLAY)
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
                showSettings(host, Menu.DISPLAY)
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
            setPadding(px(24), px(13), px(24), px(14))
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(text("设置", 18, true))
        header.addView(text("  /  ", 17).apply { alpha = .55f })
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
        root.addView(tabs, LinearLayout.LayoutParams(-1, px(30)).apply { topMargin = px(6) })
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

        val display = column()
        val service = column()
        val system = column()
        val access = column()
        val ports = column()
        val footer = text("", 12, true).apply { gravity = Gravity.END }
        root.addView(footer)
        val panels = listOf(display, service, system, access, ports).map { content ->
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
        fun showEditor() {
            current?.isSelected = false
            current = null
            heading.text = "手动指定端口"
            help.text = TvDevice.current.summary + "\n\n请输入传统网络 ADB 端口（1–65535）。前导零会自动忽略。\n\n" +
                "可直接按数字键，或用方向键逐位调整。触屏可点数字上方或下方。按确认结束编辑，再选择「连接并授权」。"
            footer.text = "← →  移动       ↑ ↓  修改       确认  完成编辑       返回  取消"
        }
        fun describe(item: SettingsRow, selected: Boolean) {
            current?.isSelected = false
            if (item.parent !== choices && choices.visibility == View.VISIBLE) dismissChoices()
            current = item
            item.isSelected = selected
            heading.text = if (item.parent === choices) "恢复字幕默认设置？" else item.text
            help.text = details[item]?.invoke() ?: item.description
            previewSource = item === source || item === start
            hdmiPreview.frame.visibility = if (selectedPage == Menu.DISPLAY || previewSource) View.VISIBLE else View.GONE
            footer.text = when (selectedPage) {
                Menu.DISPLAY -> "↑ ↓  选择       ← →  调整       自动保存       返回  退出"
                Menu.SERVICE -> "↑ ↓  选择       ← →  信号源       确认  执行       返回  退出"
                Menu.SYSTEM -> if (item.parent === choices) "← →  选择       确认  执行       返回  取消"
                    else "↑ ↓  选择       返回  退出"
                else -> "↑ ↓  选择       确认  执行       返回  上一级"
            }
            updatePreview()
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
                parent.addView(item, LinearLayout.LayoutParams(-1, px(38)))
                item.setOnFocusChangeListener { _, focused ->
                    if (focused) describe(item, true)
                }
                item.setOnTouchListener { _, event ->
                    if (event.actionMasked == android.view.MotionEvent.ACTION_UP) describe(item, true)
                    false
                }
            }
        }
        section(display, "字幕位置")
        margin = row(display, "距底部高度", "左右键调整字幕高度，每次移动 8 dp。浅色边框标出字幕在画面中的位置。") {
            CaptionAppearance.adjustMargin(this, it * 8)
        }
        alignment = row(display, "水平对齐", "选择居左、居中或居右。字幕会保留屏幕两侧的安全边距。") {
            CaptionAppearance.changeAlignment(this, it)
        }
        section(display, "字幕样式")
        language = row(display, "字幕语言", "选择中文、原文或双语。双语可以同一行显示，也可以上下排列。") {
            CaptionAppearance.changeMode(this, it)
        }
        size = row(display, "字幕字号", "调整字幕大小。长句会根据可用宽度自动缩小。") {
            CaptionAppearance.changeSize(this, it)
        }
        fun style(option: Option, title: String, hint: String) {
            styleRows[option] = row(display, title, hint) {
                CaptionAppearance.changeOption(this, option, it)
            }
        }
        style(Option.TEXT_COLOR, "文字颜色", "调整字幕正文颜色。电台等来源标签保留各自的颜色。")
        style(Option.OUTLINE, "文字描边", "调整黑色描边粗细。浅色画面上可加粗描边，让文字更清晰。")
        style(Option.SHADOW, "文字阴影", "调整文字下方的阴影强度。关闭描边时也可使用阴影。")
        style(Option.GAP, "行距", "调整双语上下行之间的距离，也适用于换行后的中文。")
        style(Option.SOURCE_SIZE, "原文字号比例", "按中文字号的百分比调整下方原文的大小。")
        section(display, "字幕背景")
        style(Option.BACKGROUND, "背景颜色", "为字幕添加底色。选择关闭可完全透出画面。")
        style(Option.OPACITY, "背景不透明度", "数值越高，透出的画面越少。100% 为纯色背景。")
        section(display, "音画同步")
        offset = row(display, "HDMI 时间偏移", "每次调整 50 ms，正值延后，负值提前。切回 HDMI 后生效。") {
            CaptionAppearance.adjustOffset(this, it * 50)
        }
        section(service, "字幕来源")
        source = row(service, "HDMI 信号源", "左右键切换输入，默认优先选择已连接的 HDMI。选择后启动直采，回到电视对应的 HDMI 画面。") { step ->
            if (inputs.isNotEmpty()) {
                manualInput = inputs[Math.floorMod(inputs.indexOfFirst { it.key == selectedInput?.key } + step, inputs.size)].key
                message = ""
                updateInputs(inputs)
            }
        }
        start = row(service, "启动 HDMI 直采识别", "允许录音并返回所选 HDMI 画面。更换输入后请再次启动，让新选择生效。")
        start.setOnClickListener { prepareStart() }
        row(service, "停止字幕", "停止识别，清除画面上的字幕。无障碍服务保持连接。")
            .setOnClickListener { stopAll() }
        section(service, "无障碍服务")
        val manage = row(service, "授权管理", "查看无障碍服务和授权状态，选择本机 ADB 授权或打开系统设置。")
        manage.setOnClickListener { switchPage(Menu.ACCESS) }

        section(system, "设备")
        val info = row(system, "系统信息", "")
        val debug = row(system, "ADB 调试信息", "")
        details[info] = { TvDevice.current.info }
        details[debug] = {
            TvDevice.current.adbInfo(this) +
                "\n\n授权时先自动检测，再尝试默认端口和已保存的机型端口。检测失败后可手动输入。"
        }
        section(system, "应用")
        val reset = row(system, "恢复字幕默认设置", "恢复默认位置、语言、文字样式、背景和时间偏移。保留授权和当前服务。")
        system.addView(choices)
        val cancel = row(choices, "取消", reset.description)
        val restore = row(choices, "确认恢复", reset.description)
        for (button in listOf(cancel, restore)) {
            button.layoutParams = LinearLayout.LayoutParams(0, px(38), 1f)
        }
        val version = packageManager.getPackageInfo(packageName, 0).versionName
        row(system, "关于 EchoSub", "EchoSub   v$version\n\n在电视本地识别 HDMI 游戏音频，显示同步双语字幕。")
        section(access, "字幕服务  /  授权管理")
        val consent = "开启传统网络 ADB 调试后，按确认开始查找本机端口。\n\n授权允许 EchoSub 长期修改系统安全设置，仅用于按你的操作启用字幕无障碍服务。请只允许本次调试，完成后关闭调试。"
        permission = row(access, "自动检测并授权", consent)
        details[permission] = {
            val canWrite = TvAccessibilityAccess.canWrite(this)
            val state = TvAccessibilityService.status.value
            "无障碍服务    ${state.label}\n安全设置权限    ${if (canWrite) "已授权" else "未授权"}\n\n" +
                when {
                    authorizing -> "请根据下方进度操作。授权成功后可关闭网络调试。"
                    !canWrite -> consent
                    state == Status.DISCONNECTED -> "按确认启用字幕无障碍服务，无需再次通过 ADB 授权。"
                    else -> "无障碍服务已就绪，可以返回字幕服务选择 HDMI 输入。"
                }
        }
        permission.setOnClickListener { requestAccessibility() }
        manual = row(access, "手动指定端口", "未找到可用端口时，可以填写电视开发者选项中提供的传统网络调试端口。")
        manual.setOnClickListener { switchPage(Menu.PORT) }
        row(access, "打开无障碍设置", "在系统设置中打开或关闭「EchoSub 字幕」。服务仅用于显示字幕。")
            .setOnClickListener { openAccessibility() }
        row(access, "返回字幕服务", "返回 HDMI 信号源和识别设置。").setOnClickListener { switchPage(Menu.SERVICE) }

        section(ports, "授权管理  /  ADB 端口")
        val editor = PortEditor(this)
        ports.addView(editor, LinearLayout.LayoutParams(-1, px(102)).apply { bottomMargin = px(10) })
        val connect = row(ports, "连接并授权", consent)
        val retry = row(ports, "重新自动检测", consent)
        val leave = row(ports, "返回授权管理", "放弃本次输入并返回。")
        val firstRows = listOf(margin, source, info, permission, connect)
        val tabButtons = listOf("字幕设置", "字幕服务", "系统设置").map { label ->
            text(label, 14, true).apply {
                gravity = Gravity.CENTER
                isFocusable = true
                tabs.addView(this, LinearLayout.LayoutParams(px(107), -1).apply { rightMargin = px(5) })
            }
        }
        fun cancelReset(focus: Boolean) {
            if (choices.visibility != View.VISIBLE) return
            reset.visibility = View.VISIBLE
            choices.visibility = View.GONE
            if (focus) {
                describe(reset, true)
                reset.requestFocus()
            }
        }
        dismissChoices = { cancelReset(false) }
        cancel.nextFocusRightId = restore.id
        restore.nextFocusLeftId = cancel.id
        reset.setOnClickListener {
            choices.visibility = View.VISIBLE
            describe(cancel, true)
            cancel.requestFocus()
            reset.visibility = View.GONE
        }
        cancel.setOnClickListener { cancelReset(true) }
        restore.setOnClickListener {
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
            cancelReset(false)
            if (previous != page && !authorizing && page != Menu.PORT) message = ""
            val nested = page == Menu.ACCESS || page == Menu.PORT
            val tab = if (nested) Menu.SERVICE.ordinal else index
            tabButtons.forEachIndexed { i, button ->
                button.isFocusable = !nested
                button.isClickable = !nested
                button.setBackgroundColor(if (i == tab) Color.WHITE else 0x20ffffff)
                button.setTextColor(if (i == tab) 0xff302035.toInt() else Color.WHITE)
                button.paint.isUnderlineText = button.hasFocus()
                button.invalidate()
            }
            panels[index].visibility = View.VISIBLE
            val target = when {
                page == Menu.SERVICE && previous == Menu.ACCESS -> accessOrigin
                page == Menu.ACCESS && previous == Menu.PORT && manual.visibility == View.VISIBLE -> manual
                else -> firstRows[index]
            }
            if (page == Menu.PORT) {
                previewSource = false
                hdmiPreview.reset()
                hdmiPreview.frame.visibility = View.GONE
                editor.reset(lastPort ?: TvDevice.current.port(this) ?: LocalAdbDiscovery.DEFAULT_PORT)
                showEditor()
                editor.requestFocus()
            } else {
                describe(target, focusRow)
                if (focusRow) target.requestFocus()
                else footer.text = "← →  切换页签       ↓  进入列表"
            }
            panels.forEachIndexed { i, panel -> if (i != index) panel.visibility = View.GONE }
            if (previous != page && (nested || previous == Menu.ACCESS || previous == Menu.PORT)) {
                panels[index].apply {
                    animate().cancel()
                    translationX = px(22) * if (previous.ordinal < index) 1f else -1f
                    animate().translationX(0f).setDuration(150).start()
                }
            }
            updateStatus()
        }
        tabButtons.forEachIndexed { i, tab ->
            val page = Menu.values()[i]
            tab.setOnClickListener { select(page, true) }
            tab.setOnFocusChangeListener { _, focused ->
                if (focused) select(page, false) else { tab.paint.isUnderlineText = false; tab.invalidate() }
            }
            tab.setOnKeyListener { _, key, event ->
                if (key == KeyEvent.KEYCODE_DPAD_DOWN && event.action == KeyEvent.ACTION_DOWN) {
                    select(page, true)
                    true
                } else false
            }
            firstRows[i].nextFocusUpId = View.generateViewId().also { tab.id = it }
        }
        switchPage = { page ->
            if (page == Menu.ACCESS && selectedPage == Menu.SERVICE) {
                accessOrigin = if (current === start) start else manage
            }
            select(page, true)
        }
        accessOrigin = manage
        editor.setOnFocusChangeListener { _, focused -> if (focused) showEditor() }
        editor.setOnClickListener { connect.requestFocus() }
        connect.nextFocusUpId = editor.id
        connect.setOnClickListener {
            if (!authorizing) {
                val port = editor.port
                if (discovery?.accepts(port) != true) {
                    message = "请输入 1–65535 的传统 ADB 端口，不能使用配对或 TLS 端口。"
                    editor.requestFocus()
                    updateStatus()
                } else {
                    lastPort = port
                    enableAccessibility(grant = true, manualPort = port)
                }
            }
        }
        retry.setOnClickListener {
            if (!authorizing) {
                switchPage(Menu.ACCESS)
                permission.requestFocus()
                requestAccessibility()
            }
        }
        leave.setOnClickListener { switchPage(Menu.ACCESS) }
        onBackPressedDispatcher.addCallback(this) {
            when {
                choices.visibility == View.VISIBLE -> cancelReset(true)
                selectedPage == Menu.PORT -> switchPage(Menu.ACCESS)
                selectedPage == Menu.ACCESS -> switchPage(Menu.SERVICE)
                else -> finish()
            }
        }
        host.addView(root, 0, FrameLayout.LayoutParams(-1, -1))
        updateStatus()
        source.value = "正在检测…"
        select(initialPage, true)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                HdmiInput.observe(this@TvSubtitleActivity).collect { updateInputs(it) }
            }
        }
        lifecycleScope.launch {
            TvAccessibilityService.status.collect {
                if (!authorizing) message = ""
                updateStatus()
            }
        }
    }

    private fun updateInputs(available: List<HdmiInput>) {
        inputs = available
        if (inputs.isNotEmpty() && inputs.none { it.key == manualInput }) manualInput = null
        selectedInput = HdmiInput.preferred(inputs, manualInput, HdmiInput.active(this), HdmiInput.profile?.port)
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
            switchPage(Menu.values()[Math.floorMod(selectedPage.ordinal + step, Menu.SYSTEM.ordinal + 1)])
        }
        return true
    }

    private fun requestAccessibility() {
        if (authorizing) return
        if (TvAccessibilityAccess.canWrite(this)) {
            if (TvAccessibilityService.status.value == Status.DISCONNECTED) enableAccessibility(grant = false)
            return
        }
        enableAccessibility(grant = true)
    }

    private fun enableAccessibility(grant: Boolean, manualPort: Int? = null) {
        if (authorizing) return
        authorizing = true
        if (manualPort == null) discovery = null
        message = if (grant) "1 / 3    正在查找本机 ADB 服务…" else "正在启用字幕服务…"
        updateStatus()
        lifecycleScope.launch {
            try {
                if (grant) TvAccessibilityAccess.grant(applicationContext, manualPort) { port ->
                    message = "2 / 3    正在连接本机 ADB（端口 $port），请在 60 秒内允许本次调试。"
                    updateStatus()
                }
                discovery = null
                if (selectedPage == Menu.PORT) switchPage(Menu.ACCESS)
                message = if (grant) "3 / 3    已授权，等待系统连接字幕服务…" else "正在启用字幕服务…"
                updateStatus()
                if (TvAccessibilityService.status.value == Status.DISCONNECTED) {
                    TvAccessibilityAccess.enable(applicationContext)
                }
                val connected = withTimeoutOrNull(8000) {
                    TvAccessibilityService.status.first { it != Status.DISCONNECTED }
                }
                message = when {
                    connected == null -> "已授权，服务尚未连接。请在无障碍服务设置中检查 EchoSub 开关。"
                    grant -> "字幕服务已连接，可以关闭 ADB 调试。请选择字幕来源。"
                    else -> "字幕服务已连接，请选择字幕来源。"
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: TvAccessibilityAccess.DiscoveryFailure) {
                message = if (manualPort == null) "未找到本机传统 ADB，请检查调试开关或手动指定端口。"
                    else "端口 $manualPort 不可用，请检查电视的网络调试设置。"
                discovery = failure.discovery
                if (failure.discovery.wireless) message += " 无线配对和 TLS 端口不可用。"
                if (selectedPage == Menu.ACCESS) switchPage(Menu.PORT)
            } catch (_: SocketTimeoutException) {
                message = "ADB 授权超时，请重试并允许本次调试。"
            } catch (failure: Exception) {
                Log.w("EchoSubTv", "Accessibility setup failed", failure)
                message = if (TvAccessibilityAccess.canWrite(this@TvSubtitleActivity))
                    "已获写入权限，但启用失败。请在无障碍服务设置中手动启用。"
                else "未获得授权。请确认电视支持网络 ADB 并允许调试，或使用无障碍服务设置。"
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
            message = "电视没有无障碍设置页。请尝试本机 ADB 授权或配套脚本。"
        } catch (_: SecurityException) {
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

    override fun onPause() {
        if (::hdmiPreview.isInitialized) hdmiPreview.reset()
        prefs.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        TvSubtitleService.homeVisible.value = false
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("page", if (selectedPage == Menu.PORT) Menu.ACCESS.ordinal else selectedPage.ordinal)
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
        if (TvAccessibilityService.status.value == Status.DISCONNECTED) {
            switchPage(Menu.ACCESS)
            return
        }
        pendingInput = input.key
        message = ""
        updateStatus()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestAudio.launch(Manifest.permission.RECORD_AUDIO)
        } else requestNotificationThenStart()
    }

    private fun requestNotificationThenStart() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else continueStart()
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
            prefs.edit().remove(TvSubtitleService.KEY_ERROR).apply()
            ContextCompat.startForegroundService(this, Intent(this, TvSubtitleService::class.java)
                .setAction(TvSubtitleService.ACTION_START).putExtra(TvSubtitleService.EXTRA_INPUT, input))
            message = ""
            updateStatus()
            moveTaskToBack(true)
        } catch (failure: RuntimeException) {
            message = "无法启动字幕服务：${failure.message}"
            updateStatus()
        }
    }

    private fun updateStatus() {
        if (!::preview.isInitialized) return
        val canWrite = TvAccessibilityAccess.canWrite(this)
        manual.visibility = if (!canWrite && discovery != null && !authorizing) View.VISIBLE else View.GONE
        permission.text = when {
            authorizing -> "正在启用字幕服务…"
            canWrite && TvAccessibilityService.status.value != Status.DISCONNECTED -> "授权状态"
            canWrite -> "启用字幕无障碍服务"
            else -> "自动检测并授权"
        }
        refreshDetails()
        val settings = CaptionAppearance.read(this)
        language.value = "${settings.mode.label}    ${settings.mode.ordinal + 1} / ${CaptionMode.values().size}"
        size.value = "${settings.size.label}    ${settings.size.ordinal + 1} / ${CaptionAppearance.Size.values().size}"
        alignment.value = settings.alignment.label
        margin.value = "${settings.bottomMarginDp} dp"
        offset.value = "${if (settings.offsetMs > 0) "+" else ""}${settings.offsetMs} ms"
        val state = TvAccessibilityService.status.value
        connection.text = "无障碍服务  ·  ${state.label}"
        status.text = when {
            message.isNotEmpty() -> message
            selectedPage == Menu.SYSTEM -> ""
            selectedPage == Menu.ACCESS || selectedPage == Menu.PORT -> ""
            prefs.contains(TvSubtitleService.KEY_ERROR) -> prefs.getString(TvSubtitleService.KEY_ERROR, "")
            TvSubtitleService.running && TvMode.read(prefs) == TvMode.HDMI ->
                "直采已开启 · ${prefs.getString(TvSubtitleService.KEY_HDMI, "准备中")}。返回游戏后自动恢复。"
            state == Status.DISCONNECTED -> "请在「字幕服务 → 授权管理」中启用无障碍服务。"
            else -> ""
        }
        styleRows.forEach { (option, item) ->
            item.value = settings.label(option)
            val visible = when (option) {
                Option.GAP, Option.SOURCE_SIZE -> settings.mode == CaptionMode.STACKED
                Option.OPACITY -> settings.value(Option.BACKGROUND) != 0
                else -> true
            }
            item.visibility = if (visible) View.VISIBLE else View.GONE
        }
        preview.update(settings)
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
}
