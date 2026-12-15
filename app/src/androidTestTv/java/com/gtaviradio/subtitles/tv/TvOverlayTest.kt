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
        assertEquals(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, window.type)
        assertEquals(PixelFormat.TRANSLUCENT, window.format)
        assertEquals(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, window.gravity)
        assertEquals(32, window.y)
        val required = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        assertEquals(required, window.flags and required)
        assertTrue(window.alpha <= 0.8f)
    }

    @Test fun accessibilityWindowDoesNotInterceptInput() {
        val window = CaptionRenderer.windowParameters(800, 200, 32, accessibility = true)
        assertEquals(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, window.type)
        assertEquals(CaptionRenderer.windowParameters(800, 200, 32).flags, window.flags)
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

    @Test fun dpadMovesBetweenActionButtons() {
        ActivityScenario.launch(TvSubtitleActivity::class.java).use { scenario ->
            var firstFocus = 0
            scenario.onActivity { activity ->
                assertTrue(activity.currentFocus is Button)
                assertTrue((activity.currentFocus as Button).text.contains(if (HdmiInput.current == null) "先退后台，5 秒后显示" else "直采识别"))
                firstFocus = activity.currentFocus!!.id
            }
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            scenario.onActivity { activity ->
                assertTrue(activity.currentFocus is Button)
                assertNotEquals(firstFocus, activity.currentFocus!!.id)
            }
        }
    }
}
