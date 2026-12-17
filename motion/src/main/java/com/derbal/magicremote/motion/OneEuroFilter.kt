package com.derbal.magicremote.motion

import kotlin.math.PI
import kotlin.math.abs

/**
 * 1€ filter (Casiez et al.): strong smoothing when the hand is almost still (kills jitter),
 * almost no smoothing when it moves fast (no perceptible lag). Ideal for pointers.
 */
class OneEuroFilter(
    var minCutoffHz: Float = 1.2f,
    var beta: Float = 0.35f,
    private val dCutoffHz: Float = 1.0f
) {
    private var hasPrev = false
    private var xPrev = 0f
    private var dxPrev = 0f

    fun reset() { hasPrev = false }

    fun filter(x: Float, dtSec: Float): Float {
        if (!hasPrev || dtSec <= 0f) {
            hasPrev = true; xPrev = x; dxPrev = 0f
            return x
        }
        val dx = (x - xPrev) / dtSec
        val edx = lerp(dxPrev, dx, alpha(dCutoffHz, dtSec))
        val cutoff = minCutoffHz + beta * abs(edx)
        val ex = lerp(xPrev, x, alpha(cutoff, dtSec))
        xPrev = ex; dxPrev = edx
        return ex
    }

    private fun alpha(cutoff: Float, dt: Float): Float {
        val tau = 1f / (2f * PI.toFloat() * cutoff)
        return 1f / (1f + tau / dt)
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
}
