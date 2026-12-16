package com.gtaviradio.subtitles.tv

import android.graphics.PixelFormat
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Button
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TvOverlayTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before fun clearSettings() {
        context.getSharedPreferences("caption_appearance", 0).edit().clear().commit()
    }

    @After fun resetSettings() = clearSettings()

    @Test fun windowIsTransparentAndNeverTakesInput() {
        val window = CaptionRenderer.windowParameters(800, 200, 32)
        assertEquals(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, window.type)
        assertEquals(PixelFormat.TRANSLUCENT, window.format)
        assertEquals(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, window.gravity)
        assertEquals(32, window.y)
        val required = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        assertEquals(required, window.flags and required)
        assertEquals(1f, window.alpha, 0f)
    }

    @Test fun defaultsToBottomAndCyclesLanguages() {
        assertEquals(0, CaptionAppearance.read(context).bottomMarginDp)
        for (mode in CaptionMode.values()) {
            assertEquals(mode, CaptionAppearance.read(context).mode)
            CaptionAppearance.changeMode(context)
        }
        assertEquals(CaptionMode.INLINE, CaptionAppearance.read(context).mode)
    }

    @Test fun settingsArePersistentAndBounded() {
        repeat(30) { CaptionAppearance.adjustMargin(context, 8); CaptionAppearance.adjustOffset(context, 50) }
        assertEquals(160, CaptionAppearance.read(context).bottomMarginDp)
        assertEquals(500, CaptionAppearance.read(context).offsetMs)
        repeat(60) { CaptionAppearance.adjustMargin(context, -8); CaptionAppearance.adjustOffset(context, -50) }
        assertEquals(0, CaptionAppearance.read(context).bottomMarginDp)
        assertEquals(-500, CaptionAppearance.read(context).offsetMs)
        CaptionAppearance.changeSize(context)
        assertEquals(CaptionAppearance.Size.LARGE, CaptionAppearance.read(context).size)
    }

    @Test fun styleOptionsPersistCycleAndReset() {
        val defaults = CaptionAppearance.read(context)
        assertEquals(0, defaults.value(CaptionAppearance.Option.BACKGROUND))
        assertEquals(80, defaults.value(CaptionAppearance.Option.SOURCE_SIZE))
        for (option in CaptionAppearance.Option.values()) {
            CaptionAppearance.changeOption(context, option, -1)
            val changed = CaptionAppearance.read(context)
            assertNotEquals(defaults.value(option), changed.value(option))
            assertNotEquals(defaults.label(option), changed.label(option))
            CaptionAppearance.changeOption(context, option, 1)
            assertEquals(defaults.value(option), CaptionAppearance.read(context).value(option))
            CaptionAppearance.changeOption(context, option, 1)
        }
        CaptionAppearance.restoreDefaults(context)
        val restored = CaptionAppearance.read(context)
        for (option in CaptionAppearance.Option.values()) {
            assertEquals(defaults.value(option), restored.value(option))
        }
    }

    @Test fun settingsCanBeRestoredWithoutChangingTheService() {
        CaptionAppearance.changeAlignment(context, -1)
        assertEquals(CaptionAppearance.Alignment.LEFT, CaptionAppearance.read(context).alignment)
        CaptionAppearance.changeSize(context, -1)
        CaptionAppearance.changeMode(context, -1)
        CaptionAppearance.adjustMargin(context, 48)
        CaptionAppearance.adjustOffset(context, 150)
        val service = TvMode.read(TvMode.preferences(context))
        CaptionAppearance.restoreDefaults(context)
        val defaults = CaptionAppearance.read(context)
        assertEquals(CaptionAppearance.Alignment.CENTER, defaults.alignment)
        assertEquals(CaptionMode.INLINE, defaults.mode)
        assertEquals(CaptionAppearance.Size.MEDIUM, defaults.size)
        assertEquals(0, defaults.bottomMarginDp)
        assertEquals(0, defaults.offsetMs)
        assertEquals(service, TvMode.read(TvMode.preferences(context)))
    }

    @Test fun dpadAdjustsPositionAndSwitchesToServices() {
        ActivityScenario.launch(TvSubtitleActivity::class.java).use { scenario ->
            var firstFocus = 0
            scenario.onActivity { activity ->
                assertTrue(activity.currentFocus is Button)
                assertEquals("距底部高度", (activity.currentFocus as Button).text.toString())
                firstFocus = activity.currentFocus!!.id
            }
            val remote = InstrumentationRegistry.getInstrumentation()
            remote.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            remote.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            remote.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
            scenario.onActivity { activity ->
                assertTrue(activity.currentFocus is Button)
                assertNotEquals(firstFocus, activity.currentFocus!!.id)
                assertEquals(8, CaptionAppearance.read(context).bottomMarginDp)
                assertEquals(CaptionAppearance.Alignment.LEFT, CaptionAppearance.read(context).alignment)
            }
            remote.sendKeyDownUpSync(KeyEvent.KEYCODE_BUTTON_R1)
            scenario.onActivity { activity ->
                val label = (activity.currentFocus as Button).text
                assertEquals("HDMI 信号源", label.toString())
            }
            fun press(code: Int) = remote.sendKeyDownUpSync(code)
            fun focused(label: String) = scenario.onActivity { activity ->
                assertEquals(label, (activity.currentFocus as Button).text.toString())
            }
            repeat(3) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
            focused("授权管理")
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            press(KeyEvent.KEYCODE_BACK)
            focused("授权管理")
            press(KeyEvent.KEYCODE_BUTTON_R1)
            focused("系统信息")
            repeat(2) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
            focused("恢复字幕默认设置")
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            focused("取消")
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            focused("确认恢复")
            press(KeyEvent.KEYCODE_BACK)
            focused("恢复字幕默认设置")
            assertEquals(8, CaptionAppearance.read(context).bottomMarginDp)
        }
    }
}
