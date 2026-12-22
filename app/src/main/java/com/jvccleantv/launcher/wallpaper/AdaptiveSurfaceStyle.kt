package com.jvccleantv.launcher.wallpaper

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable

/**
 * Construye fondos translúcidos ligeros (sin desenfoque pesado en tiempo real) adaptados
 * al porcentaje de transparencia elegido por el usuario, manteniendo el foco dorado #D4AF70
 * 100 % opaco y legible sobre cualquier imagen de fondo en Android TV 11 ARMv7.
 */
object AdaptiveSurfaceStyle {

    private const val COLOR_SURFACE_RGB = 0x16181D
    private const val COLOR_CARD_RGB = 0x181A1F
    private const val COLOR_CARD_FOCUSED_RGB = 0x22201C
    private const val COLOR_ACTION_RGB = 0x202229
    private const val COLOR_TOPBAR_RGB = 0x101114
    private const val COLOR_GOLD = 0xFFD4AF70.toInt()
    private const val COLOR_BORDER_RGB = 0x2E313A

    fun computePanelAlpha(transparencyPercent: Int, minAlpha: Int = 78): Int {
        val clamped = transparencyPercent.coerceIn(0, 70)
        val opacityFraction = (100 - clamped) / 100f
        return (opacityFraction * 255f).toInt().coerceIn(minAlpha, 255)
    }

    fun buildPanelDrawable(
        context: Context,
        transparencyPercent: Int,
        cornerRadiusDp: Float = 12f
    ): Drawable {
        val density = context.resources.displayMetrics.density
        val alpha = computePanelAlpha(transparencyPercent)
        val borderAlpha = (alpha + 40).coerceAtMost(215)
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = cornerRadiusDp * density
            setColor(withAlpha(COLOR_SURFACE_RGB, alpha))
            setStroke((1f * density).toInt().coerceAtLeast(1), withAlpha(COLOR_BORDER_RGB, borderAlpha))
        }
    }

    fun buildTopBarGlassDrawable(
        context: Context,
        transparencyPercent: Int
    ): Drawable {
        val density = context.resources.displayMetrics.density
        val alpha = computePanelAlpha(transparencyPercent, minAlpha = 90)
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 12f * density
            setColor(withAlpha(COLOR_TOPBAR_RGB, alpha))
        }
    }

    fun buildHeroGlassDrawable(
        context: Context,
        transparencyPercent: Int
    ): Drawable {
        val density = context.resources.displayMetrics.density
        // Ligeramente más translúcido en el banner para lucir el fondo sin perder legibilidad del título
        val alpha = computePanelAlpha((transparencyPercent + 10).coerceAtMost(75), minAlpha = 70)
        val borderAlpha = (alpha + 35).coerceAtMost(200)
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 14f * density
            setColor(withAlpha(COLOR_TOPBAR_RGB, alpha))
            setStroke((1f * density).toInt().coerceAtLeast(1), withAlpha(COLOR_BORDER_RGB, borderAlpha))
        }
    }

    fun buildAppCardSelector(
        context: Context,
        transparencyPercent: Int,
        isActionTile: Boolean = false
    ): Drawable {
        val density = context.resources.displayMetrics.density
        val radiusPx = 14f * density
        val normalAlpha = computePanelAlpha(transparencyPercent, minAlpha = 88)
        val focusedAlpha = (normalAlpha + 48).coerceAtMost(242)
        val borderAlpha = (normalAlpha + 45).coerceAtMost(220)

        val baseRgb = if (isActionTile) COLOR_ACTION_RGB else COLOR_CARD_RGB

        val focusedDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(withAlpha(COLOR_CARD_FOCUSED_RGB, focusedAlpha))
            setStroke((2.5f * density).toInt().coerceAtLeast(2), COLOR_GOLD)
        }

        val normalDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(withAlpha(baseRgb, normalAlpha))
            setStroke((1f * density).toInt().coerceAtLeast(1), withAlpha(COLOR_BORDER_RGB, borderAlpha))
        }

        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), focusedDrawable)
            addState(intArrayOf(android.R.attr.state_focused), focusedDrawable)
            addState(intArrayOf(), normalDrawable)
        }
    }

    fun buildFocusedPreviewCardDrawable(
        context: Context,
        transparencyPercent: Int
    ): Drawable {
        val density = context.resources.displayMetrics.density
        val normalAlpha = computePanelAlpha(transparencyPercent, minAlpha = 88)
        val focusedAlpha = (normalAlpha + 48).coerceAtMost(242)
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 10f * density
            setColor(withAlpha(COLOR_CARD_FOCUSED_RGB, focusedAlpha))
            setStroke((2f * density).toInt().coerceAtLeast(2), COLOR_GOLD)
        }
    }

    private fun withAlpha(rgb: Int, alpha: Int): Int {
        return Color.argb(
            alpha.coerceIn(0, 255),
            (rgb shr 16) and 0xFF,
            (rgb shr 8) and 0xFF,
            rgb and 0xFF
        )
    }
}
