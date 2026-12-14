package cc.fplj.magpiemobile.theme

import androidx.compose.animation.core.CubicBezierEasing

internal object UiMotion {
    const val fast = 150
    const val normal = 250
    val easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
}
