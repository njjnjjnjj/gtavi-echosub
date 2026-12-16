package com.gtaviradio.subtitles.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.Button

internal class SettingsRow(
    context: Context,
    label: String,
    fontSize: Float,
    val description: String,
    private val adjust: ((Int) -> Unit)? = null
) : Button(context) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private var direction = 1
    var onStep: (() -> Unit)? = null
    var value = ""
        set(newValue) {
            field = newValue
            contentDescription = "$text，$newValue"
            invalidate()
        }

    init {
        id = generateViewId()
        text = label
        isAllCaps = false
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize)
        setPadding(fontSize.toInt(), 0, 0, 0)
        background = null
        stateListAnimator = null
        isFocusable = true
        isSoundEffectsEnabled = false
        setSingleLine(true)
        if (adjust != null) setOnClickListener {
            onStep?.invoke()
            adjust.invoke(direction)
            direction = 1
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            val leftArrow = event.x >= width - 4.3f * textSize && event.x < width - 2.2f * textSize
            direction = if (leftArrow || event.x < width / 2f) -1 else 1
        }
        if (event.actionMasked == MotionEvent.ACTION_CANCEL) direction = 1
        return super.onTouchEvent(event)
    }

    override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
        if (adjust != null && (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            onStep?.invoke()
            adjust.invoke(if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1)
            return true
        }
        return super.onKeyDown(code, event)
    }

    override fun onDraw(canvas: Canvas) {
        val active = isSelected || isFocused || isPressed
        val color = if (active) 0xff221a29.toInt() else 0xfff3eaf5.toInt()
        if (currentTextColor != color) setTextColor(color)
        if (active) {
            ink.shader = LinearGradient(width * .48f, 0f, width.toFloat(), height.toFloat(),
                Color.WHITE, 0xffb49fb8.toInt(), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), ink)
            ink.shader = null
        }
        ink.color = 0x43ffffff
        ink.strokeWidth = maxOf(1f, textSize * .055f)
        canvas.drawLine(0f, height - 1f, width.toFloat(), height - 1f, ink)
        super.onDraw(canvas)
        ink.color = color
        ink.textSize = textSize
        ink.textAlign = Paint.Align.RIGHT
        val y = height / 2f
        val end = width - textSize * 1.4f
        if (adjust != null) {
            canvas.drawText(value, end - 2.45f * textSize, y - (ink.ascent() + ink.descent()) / 2, ink)
        }
        ink.strokeWidth = textSize * .095f
        fun arrow(x: Float, sign: Int) {
            val edge = x - sign * textSize * .29f
            canvas.drawLine(edge, y - textSize * .34f, x, y, ink)
            canvas.drawLine(edge, y + textSize * .34f, x, y, ink)
        }
        if (adjust != null) arrow(end - textSize * 1.65f, -1)
        if (hasOnClickListeners()) arrow(end, 1)
    }
}
