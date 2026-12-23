package com.detta.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import com.detta.app.audio.AudioRecorder

/** Barre del volume in tempo reale (16 barre, stile Handy). */
class WaveformView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private var levels: FloatArray = FloatArray(AudioRecorder.BAR_COUNT)
    private var barColor: Int = Color.parseColor("#F7A8CC")
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val maxGap = 3f * resources.displayMetrics.density
    private val minBar = 3f * resources.displayMetrics.density

    fun setLevels(newLevels: FloatArray) {
        levels = newLevels.copyOf()
        invalidate()
    }

    fun setBarColor(color: Int) {
        barColor = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val count = levels.size
        if (count == 0) return
        val availableW = width - paddingLeft - paddingRight
        val availableH = height - paddingTop - paddingBottom
        if (availableW <= 0 || availableH <= 0) return

        // Spaziatura proporzionale: le 16 barre restano dentro anche in poco spazio.
        val gap = ((availableW / count) * 0.28f).coerceAtMost(maxGap)
        val barW = ((availableW - gap * (count - 1)) / count).coerceAtLeast(1f)
        paint.color = barColor
        val centerY = paddingTop + availableH / 2f
        for (i in 0 until count) {
            val level = levels[i].coerceIn(0f, 1f)
            val barH = (minBar + (availableH - minBar) * level).coerceAtMost(availableH.toFloat())
            val centerX = paddingLeft + i * (barW + gap) + barW / 2f
            canvas.drawRoundRect(
                centerX - barW / 2f,
                centerY - barH / 2f,
                centerX + barW / 2f,
                centerY + barH / 2f,
                barW / 2f,
                barW / 2f,
                paint,
            )
        }
    }
}
