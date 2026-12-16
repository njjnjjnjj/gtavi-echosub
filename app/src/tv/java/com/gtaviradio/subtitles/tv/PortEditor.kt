package com.gtaviradio.subtitles.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.Button

internal class PortDigits {
    var value = 5555
        private set
    var cursor = 0
        private set
    private var typing = false

    fun reset(port: Int) {
        value = port
        cursor = 0
        typing = false
    }

    fun move(index: Int) {
        cursor = index.coerceIn(0, 4)
        typing = false
    }

    fun step(delta: Int) {
        val place = places[cursor]
        val digit = value / place % 10
        value += (Math.floorMod(digit + delta, 10) - digit) * place
        typing = false
    }

    fun type(digit: Int) {
        value = if (typing && value < 10000) value * 10 + digit else digit
        typing = true
        cursor = 4
    }

    companion object {
        private val places = intArrayOf(10000, 1000, 100, 10, 1)
    }
}

/** A single focus target. OK leaves digit editing without sending an ADB request. */
internal class PortEditor(context: Context) : Button(context) {
    private val digits = PortDigits()
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    val port get() = digits.value

    init {
        id = generateViewId()
        background = null
        stateListAnimator = null
        isFocusable = true
        isFocusableInTouchMode = true
        setPadding(0, 0, 0, 0)
    }

    fun reset(port: Int) {
        digits.reset(port)
        refresh()
    }

    private fun refresh() {
        contentDescription = "端口 $port，第 ${digits.cursor + 1} 位，上下调整，左右移动，确认完成"
        invalidate()
    }

    override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> digits.move(digits.cursor - 1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> digits.move(digits.cursor + 1)
            KeyEvent.KEYCODE_DPAD_UP -> digits.step(1)
            KeyEvent.KEYCODE_DPAD_DOWN -> digits.step(-1)
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> if (event.repeatCount == 0) digits.type(code - KeyEvent.KEYCODE_0)
            in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 ->
                if (event.repeatCount == 0) digits.type(code - KeyEvent.KEYCODE_NUMPAD_0)
            else -> return super.onKeyDown(code, event)
        }
        refresh()
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) requestFocus()
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            digits.move((event.x * 5 / width).toInt())
            if (event.y < height * .35f) digits.step(1)
            if (event.y > height * .65f) digits.step(-1)
            refresh()
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val w = width / 5f
        val h = height.toFloat()
        val string = port.toString().padStart(5, '0')
        for (i in 0..4) {
            val x = (i + .5f) * w
            val active = hasFocus() && digits.cursor == i
            ink.color = if (active) Color.WHITE else 0x3030213e
            canvas.drawRect(x - .47f * w, 0f, x + .47f * w, h, ink)
            ink.color = if (active) 0xff302035.toInt() else Color.WHITE
            ink.textSize = h * .37f
            canvas.drawText(string[i].toString(), x, (h - ink.ascent() - ink.descent()) / 2f, ink)
            ink.strokeWidth = h * .018f
            for (sign in listOf(-1, 1)) {
                val y = h * (.5f + sign * .37f)
                for (side in listOf(-1, 1)) {
                    canvas.drawLine(x, y, x + side * .06f * h, y - sign * .06f * h, ink)
                }
            }
        }
    }
}
