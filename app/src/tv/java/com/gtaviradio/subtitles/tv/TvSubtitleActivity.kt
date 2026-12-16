package com.gtaviradio.subtitles.tv

import android.Manifest
import android.app.AlertDialog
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
import android.widget.ImageView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.net.SocketTimeoutException
import com.gtaviradio.subtitles.tv.TvAccessibilityService.Status
import androidx.activity.ComponentActivity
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
    private lateinit var alignment: SettingsRow
    private lateinit var margin: SettingsRow
    private lateinit var offset: SettingsRow
    private lateinit var preview: CaptionHudView
    private var selectedPage = 0
    private lateinit var switchPage: (Int) -> Unit
    private val prefs by lazy { TvMode.preferences(this) }
    private var message = ""
    private var pendingMode: TvMode? = null
    private var authorizing = false
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> updateStatus() }

    private val requestNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) message = "通知权限未授予；服务仍可运行，可从本页停止。"
        continueStart()
    }
    private val requestAudio = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) requestNotificationThenStart()
        else {
            pendingMode = null
            message = "未授予录音权限，不能使用 HDMI 采集。接收手机字幕无需录音。"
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
        pendingMode = savedInstanceState?.getString("pending_mode")?.let { name ->
            TvMode.values().firstOrNull { it.name == name }
        }
        val host = FrameLayout(this)
        setContentView(host)
        if (savedInstanceState != null) {
            showSettings(host, savedInstanceState.getInt("page"))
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
                showSettings(host, 0)
                brand.doOnPreDraw {
                    trace("settings_pre_draw exitReceived=$exitReceived")
                    brand.reveal()
                }
            }
        }
    }

    private fun showSettings(host: FrameLayout, initialPage: Int) {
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
        right.addView(preview, LinearLayout.LayoutParams(-1, -2))
        val help = text("", 14)
        right.addView(help, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
        status = text("", 13).apply { setTextColor(0xffffcee0.toInt()) }
        right.addView(status, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })

        val display = column()
        val service = column()
        val footer = text("", 12, true).apply { gravity = Gravity.END }
        root.addView(footer)
        val panels = listOf(display, service).map { content ->
            ScrollView(this).apply {
                isFocusable = false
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
        fun describe(item: SettingsRow, selected: Boolean) {
            current?.isSelected = false
            current = item
            item.isSelected = selected
            heading.text = item.text
            help.text = item.description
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
        margin = row(display, "距底部高度", "左右键调整字幕高度，每次移动 8 dp。浅色区域标出字幕在画面中的位置。") {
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
        section(display, "音画同步")
        offset = row(display, "HDMI 时间偏移", "每次调整 50 ms，正值延后，负值提前。切回 HDMI 后生效。") {
            CaptionAppearance.adjustOffset(this, it * 50)
        }
        row(display, "恢复字幕默认设置", "恢复默认位置、语言、字号和时间偏移。保留授权和当前字幕服务。")
            .setOnClickListener {
                AlertDialog.Builder(this).setTitle("恢复字幕默认设置？")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("恢复") { _, _ -> CaptionAppearance.restoreDefaults(this); updateStatus() }
                    .show()
            }

        section(service, "字幕来源")
        val direct = HdmiInput.current?.let { input ->
            row(service, "启动 ${input.label} 直采识别", "允许录音并切换到 ${input.label}，匹配到游戏音频后显示字幕。").apply {
                setOnClickListener { prepareStart(TvMode.HDMI) }
            }
        }
        val lan = row(service, "接收手机字幕", "将手机与电视接入同一局域网，在手机端填写电视的 IPv4 地址。接收端口为 UDP 18765。")
        lan.setOnClickListener { prepareStart(TvMode.LAN) }
        row(service, "停止字幕", "停止识别或接收，清除画面上的字幕。无障碍服务保持连接。")
            .setOnClickListener { stopAll() }
        section(service, "无障碍服务")
        permission = row(service, "启用字幕无障碍服务", "系统设置中没有无障碍入口时，可使用本机 ADB 授权。")
        permission.setOnClickListener { requestAccessibility() }
        row(service, "无障碍服务设置", "在系统设置中打开或关闭「EchoSub 字幕」。服务仅用于显示字幕。")
            .setOnClickListener { openAccessibility() }

        val firstRows = listOf(margin, direct ?: lan)
        val tabButtons = listOf("字幕设置", "字幕服务").map { label ->
            text(label, 14, true).apply {
                gravity = Gravity.CENTER
                isFocusable = true
                tabs.addView(this, LinearLayout.LayoutParams(px(107), -1).apply { rightMargin = px(5) })
            }
        }
        fun select(index: Int, focusRow: Boolean) {
            selectedPage = index
            panels.forEachIndexed { i, panel ->
                panel.visibility = if (i == index) View.VISIBLE else View.GONE
                tabButtons[i].apply {
                    setBackgroundColor(if (i == index) Color.WHITE else 0x20ffffff)
                    setTextColor(if (i == index) 0xff302035.toInt() else Color.WHITE)
                    paint.isUnderlineText = hasFocus()
                    invalidate()
                }
            }
            describe(firstRows[index], focusRow)
            footer.text = if (!focusRow) "← →  切换页签       ↓  进入列表"
                else if (index == 0) "↑ ↓  选择       ← →  调整       自动保存       返回  退出"
                else "↑ ↓  选择       确认  执行       返回  退出"
            if (focusRow) firstRows[index].requestFocus()
        }
        tabButtons.forEachIndexed { i, tab ->
            tab.setOnClickListener { select(i, true) }
            tab.setOnFocusChangeListener { _, focused ->
                if (focused) select(i, false) else { tab.paint.isUnderlineText = false; tab.invalidate() }
            }
            tab.setOnKeyListener { _, key, event ->
                if (key == KeyEvent.KEYCODE_DPAD_DOWN && event.action == KeyEvent.ACTION_DOWN) {
                    select(i, true)
                    true
                } else false
            }
            firstRows[i].nextFocusUpId = View.generateViewId().also { tab.id = it }
        }
        switchPage = { select(it, true) }
        host.addView(root, 0, FrameLayout.LayoutParams(-1, -1))
        updateStatus()
        select(initialPage, true)
        lifecycleScope.launch {
            TvAccessibilityService.status.collect {
                if (!authorizing) message = ""
                updateStatus()
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!::switchPage.isInitialized) return super.dispatchKeyEvent(event)
        val page = when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_PAGE_UP -> 0
            KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_PAGE_DOWN -> 1
            else -> return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) switchPage(page)
        return true
    }

    private fun requestAccessibility() {
        if (authorizing) return
        if (TvAccessibilityAccess.canWrite(this)) {
            if (TvAccessibilityService.status.value == Status.DISCONNECTED) enableAccessibility(grant = false)
            return
        }
        AlertDialog.Builder(this)
            .setTitle("通过本机 ADB 授权并启用字幕？")
            .setMessage("请先在开发者选项中开启传统网络 ADB 调试。EchoSub 会自动查找本机端口，请只允许本次调试。\n\n" +
                "此授权允许应用长期修改系统安全设置。EchoSub 仅用于按你的操作启用字幕无障碍服务。完成后可关闭调试，也可直接从系统设置手动启用。")
            .setNegativeButton("取消", null)
            .setNeutralButton("系统设置") { _, _ -> openAccessibility() }
            .setPositiveButton("授权并启用") { _, _ -> enableAccessibility(grant = true) }
            .show()
    }

    private fun enableAccessibility(grant: Boolean) {
        if (authorizing) return
        authorizing = true
        message = if (grant) "正在查找本机 ADB 服务…" else "正在启用字幕服务…"
        updateStatus()
        lifecycleScope.launch {
            try {
                if (grant) TvAccessibilityAccess.grant(applicationContext) { port ->
                    message = "正在连接本机 ADB（端口 $port），请在 60 秒内允许本次调试。"
                    updateStatus()
                }
                message = "已授权，等待系统连接字幕服务…"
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
                message = if (failure.wireless)
                    "检测到本机无线调试，当前版本暂不支持配对码和 TLS。请从无障碍服务设置手动启用。"
                else "未找到可连接的本机 ADB。请开启传统网络 ADB 调试，或从无障碍服务设置手动启用。"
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
        pendingMode = null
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
        prefs.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        TvSubtitleService.homeVisible.value = false
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("page", selectedPage)
        outState.putString("pending_mode", pendingMode?.name)
        super.onSaveInstanceState(outState)
    }

    private fun prepareStart(mode: TvMode) {
        if (TvAccessibilityService.status.value == Status.DISCONNECTED) {
            requestAccessibility()
            return
        }
        pendingMode = mode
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
        if (TvAccessibilityService.status.value == Status.DISCONNECTED) {
            message = "无障碍服务已断开，请重新启用。"
            updateStatus()
            return
        }
        try {
            prefs.edit().remove(TvSubtitleService.KEY_ERROR).apply()
            ContextCompat.startForegroundService(this, Intent(this, TvSubtitleService::class.java)
                .setAction(TvSubtitleService.ACTION_START).putExtra(TvSubtitleService.EXTRA_MODE, mode.name))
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
        permission.visibility = if (canWrite && TvAccessibilityService.status.value != Status.DISCONNECTED)
            View.GONE else View.VISIBLE
        permission.text = when {
            authorizing -> "正在启用字幕服务…"
            canWrite -> "启用字幕无障碍服务"
            TvAccessibilityService.status.value != Status.DISCONNECTED -> "本机 ADB 一次授权（可选）"
            else -> "本机 ADB 一次授权并启用"
        }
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
            prefs.contains(TvSubtitleService.KEY_ERROR) -> prefs.getString(TvSubtitleService.KEY_ERROR, "")
            TvSubtitleService.running && TvMode.read(prefs) == TvMode.HDMI ->
                "直采已开启 · ${prefs.getString(TvSubtitleService.KEY_HDMI, "准备中")}。返回游戏后自动恢复。"
            TvSubtitleService.running && TvMode.read(prefs) != TvMode.OFF -> "正在接收手机字幕 · UDP 18765"
            state == Status.DISCONNECTED -> "启用字幕前，请在「字幕服务」中连接无障碍服务。"
            else -> ""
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
