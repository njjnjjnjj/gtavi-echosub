package com.gtaviradio.subtitles.tv

import android.animation.ValueAnimator
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.animation.doOnEnd
import com.gtaviradio.subtitles.R
import kotlin.math.roundToInt

internal class EchoSubIntro(context: Context, private val onFinished: () -> Unit) : FrameLayout(context) {
    private val backdrop = View(context)
    private val icon = ImageView(context)
    private val slot = FrameLayout(context)
    private val wordmark = ImageView(context)
    private val easing = PathInterpolator(.23f, 1f, .32f, 1f)
    private var opening: ValueAnimator? = null

    init {
        contentDescription = "EchoSub"
        setBackgroundResource(R.color.echosub_launch_background)
        isFocusable = false
        isClickable = true
        backdrop.setBackgroundResource(R.drawable.echosub_backdrop)
        backdrop.alpha = 0f
        addView(backdrop, LayoutParams(-1, -1))

        // Match the static launch window. The artwork occupies 56 of 108 vector units.
        val side = (288 * resources.displayMetrics.density).roundToInt()
        icon.setImageResource(R.drawable.echosub_splash)
        addView(icon, LayoutParams(side, side, Gravity.CENTER))

        // Keep the text behind the moving right edge until it enters its own slot.
        slot.clipChildren = true
        slot.visibility = INVISIBLE
        wordmark.setImageResource(R.drawable.echosub_wordmark)
        slot.addView(wordmark, LayoutParams(-1, -1))
        addView(slot, LayoutParams(1, 1, Gravity.CENTER))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val scale = minOf(MeasureSpec.getSize(widthMeasureSpec) / 540f,
            MeasureSpec.getSize(heightMeasureSpec) / 304f)
        slot.layoutParams.width = (181.44f * scale).roundToInt()
        slot.layoutParams.height = (33.6f * scale).roundToInt()
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    fun reveal() {
        // Final proportions match the TV banner (80.64 icon, 12 gap, 181.44 wordmark).
        val scale = minOf(width / 540f, height / 304f)
        val finalSide = 108f * 1.44f * scale
        val gap = 12f * scale
        val travel = (slot.width + gap) / 2f
        fun position(progress: Float) {
            val side = icon.width + (finalSide - icon.width) * progress
            icon.scaleX = side / icon.width
            icon.scaleY = icon.scaleX
            icon.translationX = -travel * progress
            slot.translationX = icon.translationX + side * 28f / 108f + gap + slot.width / 2f
            wordmark.translationX = -slot.width * (1f - progress)
            backdrop.alpha = progress
        }

        slot.visibility = VISIBLE
        setOnClickListener { dismiss() }
        if (!ValueAnimator.areAnimatorsEnabled()) {
            position(1f)
            postOnAnimation { dismiss() }
            return
        }
        position(0f)
        opening = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 280L
            interpolator = easing
            addUpdateListener { position(it.animatedValue as Float) }
            doOnEnd {
                animate().alpha(0f).setStartDelay(180L).setDuration(180L)
                    .setInterpolator(easing).withEndAction { dismiss() }.start()
            }
            start()
        }
    }

    private fun dismiss() {
        val host = parent as? ViewGroup ?: return
        host.removeView(this)
        onFinished()
    }

    override fun onDetachedFromWindow() {
        opening?.removeAllListeners()
        opening?.cancel()
        animate().cancel()
        super.onDetachedFromWindow()
    }
}
