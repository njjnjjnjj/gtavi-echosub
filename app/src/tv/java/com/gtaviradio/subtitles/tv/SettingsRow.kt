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
    val isAdjustable: Boolean get() = adjust != null
    var isToggle = false
    var toggleChecked = false
    var optionDisabled = false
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
        val color = when {
            optionDisabled && active -> 0x99221a29.toInt()
            optionDisabled -> 0x66f3eaf5.toInt()
            active -> 0xff221a29.toInt()
            else -> 0xfff3eaf5.toInt()
        }
        if (currentTextColor != color) setTextColor(color)
        if (active) {
            ink.style = Paint.Style.FILL
            ink.shader = LinearGradient(
                width * 0.42f, 0f, width.toFloat(), 0f,
                intArrayOf(Color.WHITE, 0xCCEDE3F0.toInt(), 0x55B49FB8),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), ink)
            ink.shader = null
        }
        ink.style = Paint.Style.STROKE
        ink.color = 0x33ffffff
        ink.strokeWidth = maxOf(1f, textSize * .05f)
        canvas.drawLine(0f, height - 1f, width.toFloat(), height - 1f, ink)
        super.onDraw(canvas)

        val y = height / 2f
        val end = width - textSize * 1.1f
        if (isToggle && adjust != null) {
            ink.style = Paint.Style.FILL
            ink.color = color
            ink.textSize = textSize * 0.95f
            ink.textAlign = Paint.Align.RIGHT
            val pillW = textSize * 2.2f
            val pillH = textSize * 1.15f
            val pillLeft = end - pillW
            val pillTop = y - pillH / 2f
            canvas.drawText(value, pillLeft - textSize * 0.65f, y - (ink.ascent() + ink.descent()) / 2f, ink)
            ink.color = when {
                optionDisabled -> 0x26ffffff
                toggleChecked -> 0xffff7eb3.toInt()
                else -> 0x44ffffff
            }
            canvas.drawRoundRect(pillLeft, pillTop, pillLeft + pillW, pillTop + pillH, pillH / 2f, pillH / 2f, ink)
            ink.style = Paint.Style.STROKE
            ink.strokeWidth = maxOf(1f, textSize * 0.07f)
            ink.color = when {
                optionDisabled -> 0x38ffffff
                toggleChecked -> 0x88ffffff.toInt()
                else -> 0x66ffffff
            }
            canvas.drawRoundRect(pillLeft, pillTop, pillLeft + pillW, pillTop + pillH, pillH / 2f, pillH / 2f, ink)
            ink.style = Paint.Style.FILL
            ink.color = if (optionDisabled) 0x88ffffff.toInt() else Color.WHITE
            val knobR = pillH * 0.36f
            val knobX = if (toggleChecked) pillLeft + pillW - pillH / 2f else pillLeft + pillH / 2f
            canvas.drawCircle(knobX, y, knobR, ink)
            return
        }

        ink.style = Paint.Style.FILL
        ink.color = color
        ink.textSize = textSize
        ink.textAlign = Paint.Align.RIGHT
        if (adjust != null) {
            canvas.drawText(value, end - 2.3f * textSize, y - (ink.ascent() + ink.descent()) / 2, ink)
        }
        ink.style = Paint.Style.STROKE
        ink.strokeCap = Paint.Cap.ROUND
        ink.strokeWidth = textSize * .085f
        fun arrow(x: Float, sign: Int) {
            val edge = x - sign * textSize * .28f
            canvas.drawLine(edge, y - textSize * .30f, x, y, ink)
            canvas.drawLine(edge, y + textSize * .30f, x, y, ink)
        }
        if (adjust != null) arrow(end - textSize * 1.55f, -1)
        if (hasOnClickListeners()) arrow(end, 1)
    }
}
