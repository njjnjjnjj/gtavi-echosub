package com.gtaviradio.subtitles.tv

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.gtaviradio.subtitles.tv.TvAccessibilityService.Status
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

class TvSubtitleActivity : ComponentActivity() {
    private lateinit var connection: TextView
    private var startAfterStop = false
    private var leaveWhenAttached = false
    private lateinit var status: TextView
    private lateinit var permission: Button
    private lateinit var demo: Button
    private lateinit var source: Button
    private lateinit var language: Button
    private lateinit var size: Button
    private lateinit var margin: TextView
    private lateinit var offset: TextView
    private lateinit var preview: CaptionView
    private val prefs by lazy { TvMode.preferences(this) }
    private var message = ""
    private var pendingMode: TvMode? = null
    private var backgroundAfterStart = false
    private var waitingForOverlay = false
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        updateStatus()
        backgroundWhenReady()
    }
    private val requestOverlay = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (waitingForOverlay) {
            waitingForOverlay = false
            if (Settings.canDrawOverlays(this)) resumePendingStart()
            else {
                pendingMode = null
                backgroundAfterStart = false
                message = "尚未允许显示在其他应用上层。请在电视设置 → 应用 → 特殊应用权限中允许 EchoSub；若固件没有此开关，请尝试无障碍 Demo。"
                updateStatus()
            }
        } else updateStatus()
    }

    private val requestNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) message = "通知权限未授予；服务仍可运行，可从本页停止。"
        continueStart()
    }
    private val requestAudio = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) requestNotificationThenStart()
        else {
            pendingMode = null
            message = "未授予录音权限，不能使用 HDMI 采集。模拟字幕不需要录音权限。"
            updateStatus()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingMode = savedInstanceState?.getString("pending_mode")?.let { name ->
            TvMode.values().firstOrNull { it.name == name }
        }
        backgroundAfterStart = savedInstanceState?.getBoolean("background_after_start") ?: false
        waitingForOverlay = savedInstanceState?.getBoolean("waiting_for_overlay") ?: false
        window.statusBarColor = BASE
        window.navigationBarColor = BASE
        val root = column().apply {
            setBackgroundColor(BASE)
            setPadding(dp(32), dp(16), dp(32), dp(12))
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(text("EchoSub", 26f, WHITE).apply { typeface = Typeface.DEFAULT_BOLD })
        header.addView(text("   /   电视字幕", 15f, MUTED), LinearLayout.LayoutParams(0, -2, 1f))
        connection = text("", 14f, MINT)
        header.addView(connection)
        root.addView(header)
        val body = LinearLayout(this).apply { setPadding(0, dp(10), 0, 0) }
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        val controls = column()
        val right = column()
        fun panel(content: LinearLayout) = ScrollView(this).apply {
            background = shape(PANEL, PANEL)
            setPadding(dp(16), dp(10), dp(16), dp(12))
            addView(content)
        }
        body.addView(panel(controls), LinearLayout.LayoutParams(0, -1, 1f))
        body.addView(panel(right), LinearLayout.LayoutParams(0, -1, 1.1f).apply { leftMargin = dp(16) })

        val input = HdmiInput.current
        val direct = input?.let {
            controls.addView(section("游戏字幕  /  ${it.label}"))
            button("启动 ${it.label} 直采识别") { prepareStart(TvMode.HDMI, true) }.also { key ->
                controls.addView(key)
            }
        }
        controls.addView(button("停止所有字幕") { stopAll() })
        status = text("", 14f, WHITE).apply { setPadding(dp(4), dp(3), dp(4), dp(6)) }
        controls.addView(status)
        controls.addView(button("无障碍服务设置") { openAccessibility() })
        controls.addView(section("无障碍 Demo"))
        demo = button("先退后台，5 秒后显示") { startAccessible(true, delayed = true) }
        controls.addView(demo)
        controls.addView(button("先显示字幕，再退后台") { startAccessible(true) })
        controls.addView(button("在本页测试") { startAccessible(false) })
        controls.addView(section("普通悬浮窗"))
        source = button("") { cycleSource() }
        controls.addView(source)
        controls.addView(button("启动所选字幕并退到后台") { prepareStart(selectedMode(), true) })
        controls.addView(button("本页测试普通悬浮窗") { prepareStart(TvMode.DEMO, false) })
        permission = button("") { openOverlaySettings() }
        controls.addView(permission)

        right.addView(section("字幕预览"))
        val scene = android.widget.FrameLayout(this).apply {
            setBackgroundResource(com.gtaviradio.subtitles.R.drawable.tv_sunset)
        }
        preview = CaptionView(this)
        scene.addView(preview, android.widget.FrameLayout.LayoutParams(-1, -1).apply { bottomMargin = 0 })
        right.addView(scene, LinearLayout.LayoutParams(-1, dp(98)).apply { bottomMargin = dp(10) })
        language = button("") { CaptionAppearance.changeMode(this); updateStatus() }
        right.addView(language)
        size = button("") { CaptionAppearance.changeSize(this); updateStatus() }
        right.addView(size)
        margin = adjustment(right, "底部边距") { CaptionAppearance.adjustMargin(this, it * 8) }
        offset = adjustment(right, "时间偏移") { CaptionAppearance.adjustOffset(this, it * 50) }
        right.addView(text("方向键移动  ·  确认键调整  ·  自动保存", 13f, MUTED))
        setContentView(root)
        preview.post { updatePreview() }
        (direct ?: demo).requestFocus()
        lifecycleScope.launch {
            TvAccessibilityService.status.collect { state ->
                if (state == Status.READY) message = ""
                updateStatus()
                if (state == Status.PLAYING && leaveWhenAttached) {
                    leaveWhenAttached = false
                    moveTaskToBack(true)
                } else if (state == Status.ERROR || state == Status.DISCONNECTED) {
                    leaveWhenAttached = false
                }
            }
        }
    }

    private fun section(label: String) = text(label, 17f, MINT).apply {
        typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(4), 0, dp(9))
    }

    private fun openAccessibility() {
        try {
            message = ""
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            message = "电视没有无障碍设置页。请用配套 ADB 脚本启用 EchoSub。"
        } catch (_: SecurityException) {
            message = "系统限制打开无障碍设置。请用配套 ADB 脚本启用 EchoSub。"
        }
        updateStatus()
    }

    private fun startAccessible(background: Boolean, delayed: Boolean = false) {
        if (TvAccessibilityService.status.value == Status.DISCONNECTED) {
            openAccessibility()
            return
        }
        stopAll()
        message = ""
        if (delayed) {
            startAfterStop = true
            Log.i("EchoSubTv", "Moving task to background before demo")
            if (!moveTaskToBack(true)) {
                startAfterStop = false
                message = "无法退到后台，请重试。"
            }
        } else {
            leaveWhenAttached = background
            TvAccessibilityService.startDemo()
        }
        updateStatus()
    }

    private fun stopAll() {
        startAfterStop = false
        leaveWhenAttached = false
        backgroundAfterStart = false
        pendingMode = null
        TvAccessibilityService.stopDemo()
        stopService(Intent(this, TvSubtitleService::class.java))
        prefs.edit().putString(TvMode.KEY, TvMode.OFF.name)
            .putBoolean(TvSubtitleService.KEY_OVERLAY_READY, false)
            .remove(TvSubtitleService.KEY_ERROR).apply()
        message = "字幕已停止。"
        updateStatus()
    }

    override fun onResume() {
        super.onResume()
        TvSubtitleService.homeVisible.value = true
        startAfterStop = false
        if (TvAccessibilityService.status.value == Status.WAITING) {
            TvAccessibilityService.stopDemo()
            message = "已返回首页，取消延迟测试。"
        }
        prefs.registerOnSharedPreferenceChangeListener(preferenceListener)
        updateStatus()
        backgroundWhenReady()
    }

    override fun onPause() {
        prefs.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        leaveWhenAttached = false
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        TvSubtitleService.homeVisible.value = false
        if (startAfterStop && !isChangingConfigurations && !isFinishing) {
            startAfterStop = false
            Log.i("EchoSubTv", "Activity stopped, scheduling demo")
            TvAccessibilityService.startDemo(delayed = true)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pending_mode", pendingMode?.name)
        outState.putBoolean("background_after_start", backgroundAfterStart)
        outState.putBoolean("waiting_for_overlay", waitingForOverlay)
        super.onSaveInstanceState(outState)
    }

    private fun backgroundWhenReady() {
        if (prefs.getString(TvSubtitleService.KEY_ERROR, null) != null) backgroundAfterStart = false
        if (backgroundAfterStart && pendingMode == null &&
            prefs.getBoolean(TvSubtitleService.KEY_OVERLAY_READY, false)) {
            backgroundAfterStart = false
            moveTaskToBack(true)
        }
    }

    private fun selectedMode(): TvMode = TvMode.values().firstOrNull {
        it.name == prefs.getString("selected_source", TvMode.DEMO.name) && it != TvMode.OFF &&
            it != TvMode.HDMI
    } ?: TvMode.DEMO

    private fun cycleSource() {
        val modes = listOf(TvMode.DEMO, TvMode.LAN)
        val next = modes[(modes.indexOf(selectedMode()) + 1) % modes.size]
        prefs.edit().putString("selected_source", next.name).apply()
        message = when (next) {
            TvMode.LAN -> "沿用 UDP 18765 接收协议；WebSocket 接口将在后续阶段接入。"
            else -> "模拟字幕每 20 秒循环一次，不连接 PS5，也不加载指纹库。"
        }
        updateStatus()
    }

    private fun prepareStart(mode: TvMode, background: Boolean) {
        leaveWhenAttached = false
        if (mode == TvMode.HDMI && HdmiInput.current?.accessibility == true &&
            TvAccessibilityService.status.value == Status.DISCONNECTED) {
            openAccessibility()
            return
        }
        pendingMode = mode
        backgroundAfterStart = background
        if (!(mode == TvMode.HDMI && HdmiInput.current?.accessibility == true) && !Settings.canDrawOverlays(this)) {
            waitingForOverlay = true
            openOverlaySettings()
            return
        }
        resumePendingStart()
    }

    private fun resumePendingStart() {
        if (pendingMode == null) return
        message = ""
        updateStatus()
        if (pendingMode == TvMode.HDMI &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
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
        val mode = pendingMode ?: return
        pendingMode = null
        if (!(mode == TvMode.HDMI && HdmiInput.current?.accessibility == true) && !Settings.canDrawOverlays(this)) {
            backgroundAfterStart = false
            message = "悬浮窗权限不可用，请在系统设置中允许。"
            updateStatus()
            return
        }
        try {
            TvAccessibilityService.stopDemo()
            prefs.edit().putBoolean(TvSubtitleService.KEY_OVERLAY_READY, false)
                .remove(TvSubtitleService.KEY_ERROR).apply()
            ContextCompat.startForegroundService(this, Intent(this, TvSubtitleService::class.java)
                .setAction(TvSubtitleService.ACTION_START).putExtra(TvSubtitleService.EXTRA_MODE, mode.name))
            message = ""
            updateStatus()
            if (mode != TvMode.DEMO && backgroundAfterStart) {
                backgroundAfterStart = false
                moveTaskToBack(true)
            }
        } catch (failure: RuntimeException) {
            backgroundAfterStart = false
            message = "无法启动字幕服务：${failure.message}"
            updateStatus()
        }
    }

    private fun openOverlaySettings() {
        message = "请用遥控器允许 EchoSub 显示在其他应用上层，然后按返回；从 Demo 按钮进入时，授权后自动启动。"
        updateStatus()
        val candidates = listOf(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")),
            Intent(Settings.ACTION_SETTINGS)
        )
        for (intent in candidates) {
            try {
                requestOverlay.launch(intent)
                return
            } catch (_: ActivityNotFoundException) {
                continue
            } catch (_: SecurityException) {
                continue
            }
        }
        waitingForOverlay = false
        pendingMode = null
        backgroundAfterStart = false
        message = "此电视没有可打开的授权设置。请在电视系统设置中查找应用特殊权限；请尝试无障碍 Demo。"
        updateStatus()
    }

    private fun updateStatus() {
        val allowed = Settings.canDrawOverlays(this)
        permission.text = if (allowed) "悬浮窗已允许 · 打开系统设置" else "允许显示在其他应用上层"
        source.text = "字幕来源：${selectedMode().label} · 切换"
        val settings = CaptionAppearance.read(this)
        language.text = "字幕语言：${settings.mode.label} · 切换"
        size.text = "字幕字号：${settings.size.label} · 切换"
        margin.text = "底部边距：${settings.bottomMarginDp} dp"
        offset.text = "时间偏移：${if (settings.offsetMs > 0) "+" else ""}${settings.offsetMs} ms"
        val state = TvAccessibilityService.status.value
        connection.text = "无障碍服务  ·  ${state.label}"
        status.text = when {
            state == Status.ERROR -> "无障碍窗口创建失败，请查看 EchoSubTv 日志。"
            state == Status.PLAYING -> "正在显示测试字幕。切换 HDMI 后，观察底部计时是否继续。"
            state == Status.WAITING -> "等待 5 秒后显示字幕。"
            state == Status.STARTING -> "正在创建无障碍窗口…"
            message.isNotEmpty() -> message
            prefs.contains(TvSubtitleService.KEY_ERROR) -> prefs.getString(TvSubtitleService.KEY_ERROR, "")
            TvSubtitleService.running && TvMode.read(prefs) == TvMode.HDMI ->
                "直采已开启 · ${prefs.getString(TvSubtitleService.KEY_HDMI, "准备中")}。返回游戏后自动恢复。"
            TvSubtitleService.running && TvMode.read(prefs) != TvMode.OFF -> "普通悬浮窗运行中 · ${TvMode.read(prefs).label}"
            state == Status.DISCONNECTED -> "请启用「EchoSub 字幕测试」。无障碍服务仅用于显示字幕。"
            HdmiInput.current != null -> "电台、音乐与 NPC 对话 · 启动后切回游戏，匹配成功时显示字幕。"
            else -> "服务已连接。启动测试后切换 HDMI，观察底部计时。"
        }
        updatePreview()
    }

    private fun updatePreview() {
        val display = resources.displayMetrics
        val scale = minOf(display.widthPixels / 1920f, display.heightPixels / 1080f)
        val appearance = CaptionAppearance.read(this)
        preview.translationY = -dp(appearance.bottomMarginDp.coerceAtMost(160) / 4).toFloat()
        preview.setCaption(TvCaption("关掉音乐。", "Turn it off.").tagged("radio", "情感电台"), appearance, scale)
    }

    private fun adjustment(parent: LinearLayout, label: String, change: (Int) -> Unit): TextView {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val value = text("", 15f, WHITE)
        row.addView(value, LinearLayout.LayoutParams(0, -2, 1f))
        for (delta in listOf(-1, 1)) {
            val key = button(if (delta < 0) "−" else "+") { change(delta); updateStatus() }
            key.contentDescription = (if (delta < 0) "减少" else "增加") + label
            key.gravity = Gravity.CENTER
            row.addView(key, LinearLayout.LayoutParams(dp(56), dp(42)).apply {
                leftMargin = dp(6)
                bottomMargin = dp(6)
            })
        }
        parent.addView(row)
        return value
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun text(value: String, size: Float, color: Int) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        setLineSpacing(dp(3).toFloat(), 1f)
    }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        id = View.generateViewId()
        text = label
        textSize = 16f
        isAllCaps = false
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        setTextColor(WHITE)
        setPadding(dp(14), dp(7), dp(14), dp(7))
        minHeight = dp(44)
        minimumHeight = dp(44)
        isFocusable = true
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), shape(FOCUS, MINT))
            addState(intArrayOf(android.R.attr.state_pressed), shape(FOCUS, MINT))
            addState(intArrayOf(), shape(Color.rgb(40, 47, 67), Color.rgb(40, 47, 67)))
        }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
        setOnClickListener { action() }
    }

    private fun shape(fill: Int, stroke: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(10).toFloat()
        setStroke(dp(2), stroke)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private companion object {
        val BASE = Color.rgb(12, 15, 27)
        val PANEL = Color.rgb(24, 29, 46)
        val FOCUS = Color.rgb(40, 80, 92)
        val MINT = Color.rgb(109, 237, 213)
        val WHITE = Color.rgb(243, 244, 247)
        val MUTED = Color.rgb(188, 201, 216)
    }
}
