package com.fluxtv.app.ui.easymode

import kotlin.math.roundToInt

/*
 * The geometry of the phone's small player (MotionTV, TouchEasyModeScreen): where it sits on the
 * screen, and how the picture is drawn on its way there and back. Plain numbers in pixels, so that it
 * is tested on the build machine.
 */

/** A rectangle in pixels, from the top left of the screen. */
internal data class PixelRect(val left: Int, val top: Int, val width: Int, val height: Int) {
    val right: Int get() = left + width
    val bottom: Int get() = top + height
}

/** The gap between the small player and the edges of the screen (or the system bars), in dp. */
internal const val MINI_PLAYER_MARGIN_DP = 12f

private const val MINI_MIN_WIDTH_DP = 160f
private const val MINI_MAX_WIDTH_DP = 320f

/** The share of the screen's width the small player takes: upright, and sideways. */
private const val MINI_UPRIGHT_SHARE = 0.46f
private const val MINI_SIDEWAYS_SHARE = 0.30f

/** Sideways, the small player is never taller than this share of the height between the bars. */
private const val MINI_MAX_HEIGHT_SHARE = 0.38f

/**
 * Where the small player sits on a screen of [screenWidth] x [screenHeight] px: 16:9, in a bottom
 * corner, clear of the system bars and the camera cut-out ([insetLeft] to [insetBottom], in px; never
 * the keyboard's). [atEnd]: the corner at the end of the reading direction (the right, or the left
 * when [rtl]), where it starts out; else the other one, where the Viewer can drag it ([dockAtEnd]).
 * About half the width of an upright phone, a third of a sideways one, between 160 and 320 dp.
 * [density]: px per dp.
 */
internal fun miniPlayerBounds(
    screenWidth: Int,
    screenHeight: Int,
    insetLeft: Int,
    insetTop: Int,
    insetRight: Int,
    insetBottom: Int,
    density: Float,
    portrait: Boolean,
    rtl: Boolean,
    atEnd: Boolean = true
): PixelRect {
    val margin = (MINI_PLAYER_MARGIN_DP * density).roundToInt()
    val share = if (portrait) MINI_UPRIGHT_SHARE else MINI_SIDEWAYS_SHARE
    val room = (screenWidth - insetLeft - insetRight - 2 * margin).toFloat()
    val tallest = (screenHeight - insetTop - insetBottom - 2 * margin) * MINI_MAX_HEIGHT_SHARE
    val width = (screenWidth * share)
        .coerceIn(MINI_MIN_WIDTH_DP * density, MINI_MAX_WIDTH_DP * density)
        .coerceAtMost(if (portrait) Float.MAX_VALUE else tallest * 16f / 9f)
        .coerceAtMost(room)
        .coerceAtLeast(1f)
    val w = width.roundToInt()
    val h = (width * 9f / 16f).roundToInt().coerceAtLeast(1)
    val onRight = atEnd != rtl
    val left = if (onRight) screenWidth - insetRight - margin - w else insetLeft + margin
    val top = screenHeight - insetBottom - margin - h
    return PixelRect(left, top, w, h)
}

/** How fast (dp a second) a small player that is let go must be moving sideways to go the way it moves. */
internal const val MINI_PLAYER_FLING_DP = 400f

/**
 * The corner the small player goes to when it is let go after a sideways drag: the one it was thrown
 * toward, or else the nearer one. [left]: where its left edge is now, between [leftmost] and
 * [rightmost] (its left edge in the left and in the right corner), in px; [velocityX]: how fast it
 * moves, in px a second, to the right when positive; [density]: px per dp. True: the corner at the end
 * of the reading direction (the right, or the left when [rtl]), as [miniPlayerBounds] takes it.
 */
internal fun dockAtEnd(
    left: Float,
    leftmost: Int,
    rightmost: Int,
    velocityX: Float,
    density: Float,
    rtl: Boolean
): Boolean {
    val fling = MINI_PLAYER_FLING_DP * density
    val onRight = when {
        velocityX >= fling -> true
        velocityX <= -fling -> false
        else -> left >= (leftmost + rightmost) / 2f
    }
    return onRight != rtl
}

/**
 * How the picture is drawn when it is laid out at [frame], its full size, and drawn [progress] of the
 * way (0 to 1) to the small player at [mini]: scaled about its top left corner by [scale], moved by
 * [translationX] / [translationY], and cut down to the clip (in the frame's own pixels, before the
 * scale). At 0 it is drawn as laid out, whole; at 1 the part that becomes the small player covers
 * [mini] exactly.
 */
internal data class PictureTransform(
    val scale: Float,
    val translationX: Float,
    val translationY: Float,
    val clipLeft: Float,
    val clipTop: Float,
    val clipRight: Float,
    val clipBottom: Float
)

/**
 * The [PictureTransform] for [frame] at [progress] toward [mini]. The part that becomes the small
 * player is the largest 16:9 part in the middle of the frame: all of it upright, where the picture's
 * place is 16:9 already, and the middle of a sideways screen, where a 16:9 picture shows with a bar on
 * each side. [away]: how far (0 to 1) the small player has slid down out of a screen [screenHeight]
 * px tall, once closed.
 *
 * The video view itself keeps its size the whole time, and the picture is only drawn smaller: a
 * video surface that is resized or rebuilt can show black frames, and a new one re-tunes the channel.
 */
internal fun pictureTransform(
    frame: PixelRect,
    mini: PixelRect,
    progress: Float,
    away: Float = 0f,
    screenHeight: Int = 0
): PictureTransform {
    val p = progress.coerceIn(0f, 1f)
    val frameWidth = frame.width.toFloat().coerceAtLeast(1f)
    val frameHeight = frame.height.toFloat().coerceAtLeast(1f)
    val regionWidth: Float
    val regionHeight: Float
    if (frameWidth * 9f > frameHeight * 16f) {
        regionHeight = frameHeight
        regionWidth = frameHeight * 16f / 9f
    } else {
        regionWidth = frameWidth
        regionHeight = frameWidth * 9f / 16f
    }
    val regionLeft = (frameWidth - regionWidth) / 2f
    val regionTop = (frameHeight - regionHeight) / 2f

    val scale = lerp(1f, mini.width / regionWidth, p)
    // Where the region's top left corner is drawn on the screen.
    val x = lerp(frame.left + regionLeft, mini.left.toFloat(), p)
    val y = lerp(frame.top + regionTop, mini.top.toFloat(), p) +
        away.coerceIn(0f, 1f) * (screenHeight - mini.top).coerceAtLeast(0)
    return PictureTransform(
        scale = scale,
        translationX = x - frame.left - scale * regionLeft,
        translationY = y - frame.top - scale * regionTop,
        clipLeft = lerp(0f, regionLeft, p),
        clipTop = lerp(0f, regionTop, p),
        clipRight = lerp(frameWidth, regionLeft + regionWidth, p),
        clipBottom = lerp(frameHeight, regionTop + regionHeight, p)
    )
}

private fun lerp(start: Float, stop: Float, fraction: Float): Float = start + (stop - start) * fraction
