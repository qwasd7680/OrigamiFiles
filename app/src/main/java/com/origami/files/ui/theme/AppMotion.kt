package com.origami.files.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import kotlin.math.PI

object AppEasing {
    val standard: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val emphasizedDecelerate: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val standardAccelerate: Easing = CubicBezierEasing(0.3f, 0f, 1f, 1f)
    val glowCurve: Easing = CubicBezierEasing(0.2f, 0.9f, 0.3f, 1f)
    val easeInOut: Easing = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)
}

object AppDurations {
    const val VIDEO_CONTROLS_MS = 3200L
    const val TAB_EXIT_MS = 110
    const val FAST_FADE_MS = 120
    const val ICON_EXIT_MS = 130
    const val OVERLAY_EXIT_MS = 140
    const val PRESS_MS = 150
    const val SHORT_MS = 160
    const val OVERLAY_ENTER_MS = 180
    const val EMPTY_CONTENT_MS = 240
    const val EMPTY_ICON_MS = 260
    const val STATUS_PULSE_MS = 650
    const val EMPTY_ROTATION_MS = 4000
    const val SCAN_ROTATION_MS = 8000
    const val BACKDROP_ROTATION_MS = 18000
    const val WIGGLE_VARIATION_MS = 30
    const val MID_MS = 200
    const val FADE_TAB_MS = 220
    const val COMMON_MS = 300
    const val OPEN_CONTAINER_MS = 340
    const val MIN_LOADING_MS = 400
    const val GLOW_CLOSE_MS = 420
    const val MORPH_BUTTON_MS = 450
    const val GLOW_TINT_MS = 450
    const val POPUP_OPEN_MS = 450
    const val POPUP_DISMISS_MS = 500
    const val SHEET_MS = 500
    const val GLOW_SPAN_MS = 700
    const val PRESS_REVEAL_DELAY_MS = 150L
    const val PRESS_RELEASE_MS = 250
    const val STAGGER_STEP_MS = 60L
    const val BANNER_EXIT_MS = 170
    const val BANNER_HOLD_MS = 3150L
    const val BANNER_ACTION_HOLD_MS = 6000L
    const val SKELETON_PERIOD_MS = 1600
}

object AppSprings {
    fun <T> imageZoom(): SpringSpec<T> = spring(dampingRatio = 0.8f, stiffness = 380f)

    fun <T> fromDurationAndBounce(
        durationMs: Int,
        bounce: Float = 0f,
    ): SpringSpec<T> {
        val seconds = (durationMs / 1000.0).coerceAtLeast(0.05)
        val omega = 2.0 * PI / seconds
        val stiffness = (omega * omega).toFloat()
        val dampingRatio = (1f - bounce).coerceIn(0.2f, 1.5f)
        return spring(dampingRatio = dampingRatio, stiffness = stiffness)
    }

    fun <T> pageTransition(): SpringSpec<T> = fromDurationAndBounce(AppDurations.COMMON_MS, bounce = 0f)
    fun <T> openContainer(): SpringSpec<T> = fromDurationAndBounce(AppDurations.OPEN_CONTAINER_MS, bounce = 0f)
    fun <T> sheetSnap(): SpringSpec<T> = fromDurationAndBounce(AppDurations.SHEET_MS, bounce = 0f)
    fun <T> navLensTravel(): SpringSpec<T> = fromDurationAndBounce(400, bounce = 0.15f)
    fun <T> navLensSettle(): SpringSpec<T> = fromDurationAndBounce(500, bounce = 0.32f)
    fun <T> navLensLift(): SpringSpec<T> = spring(dampingRatio = 0.75f, stiffness = 500f)
    fun <T> navLensJelly(): SpringSpec<T> = spring(dampingRatio = 0.48f, stiffness = 140f)
    fun <T> dragBackFollow(): SpringSpec<T> = fromDurationAndBounce(80, bounce = 0f)
    fun <T> dragBackRelease(): SpringSpec<T> = fromDurationAndBounce(300, bounce = 0f)
    fun <T> sortableMove(): SpringSpec<T> = fromDurationAndBounce(350, bounce = 0f)
    fun <T> dialog(): SpringSpec<T> = fromDurationAndBounce(275, bounce = 0.12f)
    fun <T> cardPress(): SpringSpec<T> = spring(dampingRatio = 0.593f, stiffness = 311f)
    fun <T> bannerDrop(): SpringSpec<T> = spring(dampingRatio = 27.2f / (2f * kotlin.math.sqrt(256f)), stiffness = 256f)
}
