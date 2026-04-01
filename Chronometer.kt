package com.sleeptracker

import android.content.Context
import android.os.SystemClock
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatTextView

/**
 * A simple Chronometer replacement that displays HH:MM:SS.
 * Drop-in alternative to android.widget.Chronometer for full formatting control.
 */
class Chronometer @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : AppCompatTextView(context, attrs) {

    var base: Long = SystemClock.elapsedRealtime()
        set(value) {
            field = value
            updateText()
        }

    private val ticker = object : Runnable {
        override fun run() {
            updateText()
            postDelayed(this, 500)
        }
    }

    fun start() {
        removeCallbacks(ticker)
        post(ticker)
    }

    fun stop() {
        removeCallbacks(ticker)
    }

    private fun updateText() {
        val elapsed = (SystemClock.elapsedRealtime() - base) / 1000
        val h = elapsed / 3600
        val m = (elapsed % 3600) / 60
        val s = elapsed % 60
        text = String.format("%02d:%02d:%02d", h, m, s)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stop()
    }
}
