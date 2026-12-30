package com.yhcramo.watchlink.wear

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect

/**
 * Rotary crown scroll support.
 *
 * Compose rotary events require a focused node and proved unreliable on Xiaomi
 * watches, so events are caught directly in the Activity's `onGenericMotionEvent`
 * and applied to the currently visible [ScrollState].
 */
object RotaryScroll {
    /** Scroll state currently listening to the crown. */
    @Volatile
    var target: ScrollState? = null

    fun scrollBy(delta: Float): Boolean {
        val state = target ?: return false
        state.dispatchRawDelta(delta * SCALE)
        return true
    }

    /** `input scroll --axis VSCROLL,1` is ~1 notch; 96 px per notch is a reasonable speed. */
    private const val SCALE = 96f
}

/** Registers [state] as the rotary target. */
@Composable
fun rotaryScrollTarget(state: ScrollState) {
    DisposableEffect(state) {
        RotaryScroll.target = state
        onDispose {
            if (RotaryScroll.target === state) RotaryScroll.target = null
        }
    }
}
