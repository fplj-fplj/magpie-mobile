package cc.fplj.magpiemobile.theme

import androidx.compose.animation.core.CubicBezierEasing

internal object UiMotion {
    const val tap = 42
    const val press = 80
    const val release = 170
    const val fast = 165
    const val normal = 245
    const val predictiveBack = 650
    const val predictiveBackSettle = 320
    const val predictiveBackTravelFraction = 1.02f
    const val predictiveBackUnderlayScale = 0.96f
    val easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
    val predictiveBackSettleEasing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
}
