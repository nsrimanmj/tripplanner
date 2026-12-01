package com.example.tripchecker.ui.common

import android.os.Build
import android.os.Handler
import android.view.Display
import android.os.Looper
import android.view.Window
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import java.util.WeakHashMap

/** Highest refresh rate requested while scrolling; what system apps get on 120 Hz+ phones, without 144 Hz battery cost. */
private const val MAX_SCROLL_REFRESH_RATE = 120f

/** Keeps the high rate briefly after scrolling stops, so back-to-back swipes don't flip display modes. */
private const val RELEASE_DELAY_MS = 600L

/**
 * Switches the window to the display's high-refresh mode while [state] scrolls (drag or fling).
 *
 * Some phones (seen on a vivo with Android 17, "smart" refresh mode) keep apps they don't know at 60 Hz and ignore
 * Compose / View frame-rate votes, while their own View-based apps scroll at 120 Hz, which reads as jank. A
 * window `preferredDisplayModeId` (standard API, honoured by OEM policies) is set only while scrolling and cleared
 * afterwards. Safe elsewhere: phones that already boost get a redundant request; screens that top out at 60 Hz get
 * none, or a request for the 60 Hz mode they're already in (no change, verified on a Pixel 10a emulator); the
 * system still caps it when the owner picks a 60 Hz / battery-saver setting; and only same-resolution, seamless
 * modes are requested ([RefreshModePicker]).
 */
@Composable
fun HighRefreshRateWhileScrolling(state: ScrollableState) {
    val scrolling by remember(state) { derivedStateOf { state.isScrollInProgress } }
    val window = LocalActivity.current?.window ?: return
    if (scrolling) {
        DisposableEffect(window) {
            val booster = RefreshRateBooster.of(window)
            booster.acquire()
            onDispose { booster.release() }
        }
    }
}

/** [rememberScrollState] that runs the display at its high refresh rate while scrolling. */
@Composable
fun rememberBoostedScrollState(): ScrollState = rememberScrollState().also { HighRefreshRateWhileScrolling(it) }

/** [rememberLazyListState] that runs the display at its high refresh rate while scrolling. */
@Composable
fun rememberBoostedLazyListState(): LazyListState = rememberLazyListState().also { HighRefreshRateWhileScrolling(it) }

/** Reference-counted high-refresh request for one window; main thread only. */
private class RefreshRateBooster(private val window: Window) {
    private val handler = Handler(Looper.getMainLooper())
    private var holders = 0
    private val clear = Runnable { setMode(0) }

    fun acquire() {
        handler.removeCallbacks(clear)
        if (holders++ == 0) highModeId().takeIf { it != 0 }?.let(::setMode)
    }

    fun release() {
        holders = (holders - 1).coerceAtLeast(0)
        if (holders == 0) handler.postDelayed(clear, RELEASE_DELAY_MS)
    }

    private fun setMode(modeId: Int) {
        val attrs = window.attributes
        if (attrs.preferredDisplayModeId == modeId) return
        attrs.preferredDisplayModeId = modeId
        window.attributes = attrs
    }

    /** See [RefreshModePicker.pick]; 0 means "no preference" (60 Hz-only screens, or nothing seamless to switch to). */
    private fun highModeId(): Int {
        val display = window.decorView.display ?: return 0
        val current = display.mode.toSpec()
        val supported = display.supportedModes.map { it.toSpec() }
        return RefreshModePicker.pick(current, supported, MAX_SCROLL_REFRESH_RATE)?.id ?: 0
    }

    private fun Display.Mode.toSpec() =
        DisplayModeSpec(
            id = modeId,
            width = physicalWidth,
            height = physicalHeight,
            refreshRate = refreshRate,
            seamlessRates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) alternativeRefreshRates.toList() else null,
        )

    companion object {
        private val boosters = WeakHashMap<Window, RefreshRateBooster>()

        fun of(window: Window): RefreshRateBooster = boosters.getOrPut(window) { RefreshRateBooster(window) }
    }
}
