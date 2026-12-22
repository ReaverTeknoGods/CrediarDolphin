// Copyright 2026 TeknoParrot Project
// SPDX-License-Identifier: GPL-2.0-or-later

package org.dolphinemu.dolphinemu.teknoparrot

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import kotlin.math.abs
import kotlin.math.min

/** Compact multi-touch arcade controls used only for authenticated TPUI sessions. */
class TeknoParrotArcadeOverlay {
    private data class Button(val id: Int, val label: String, val bounds: RectF)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(105, 18, 18, 22)
        style = Paint.Style.FILL
    }
    private val pressedFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(180, 0, 170, 210)
        style = Paint.Style.FILL
    }
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(210, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    private val states = BooleanArray(17)
    private var width = 0f
    private var height = 0f

    fun draw(canvas: Canvas) {
        width = canvas.width.toFloat()
        height = canvas.height.toFloat()
        val size = min(width, height)
        text.textSize = size * 0.035f

        for (button in buttons()) {
            canvas.drawOval(button.bounds, if (states[button.id]) pressedFill else fill)
            canvas.drawOval(button.bounds, outline)
            canvas.drawText(
                button.label,
                button.bounds.centerX(),
                button.bounds.centerY() - (text.ascent() + text.descent()) / 2,
                text
            )
        }

        val control = movementBounds()
        canvas.drawOval(control, fill)
        canvas.drawOval(control, outline)
        canvas.drawText(
            if (TeknoParrotSession.isDrivingProfile) "STEER" else "MOVE",
            control.centerX(), control.centerY() - (text.ascent() + text.descent()) / 2, text
        )

        if (TeknoParrotSession.isDrivingProfile) {
            drawPedal(canvas, gasBounds(), "GAS")
            drawPedal(canvas, brakeBounds(), "BRAKE")
        }
    }

    fun onTouch(event: MotionEvent): Boolean {
        if (width <= 0f || height <= 0f)
            return true

        val next = BooleanArray(states.size)
        var xAxis = 0f
        var yAxis = 0f
        var xActive = false
        var yActive = false
        var gas = 0f
        var brake = 0f
        var gasActive = false
        var brakeActive = false
        val releasedPointer = if (
            event.actionMasked == MotionEvent.ACTION_UP ||
            event.actionMasked == MotionEvent.ACTION_POINTER_UP
        ) event.getPointerId(event.actionIndex) else -1

        if (event.actionMasked != MotionEvent.ACTION_CANCEL) {
            for (index in 0 until event.pointerCount) {
                if (event.getPointerId(index) == releasedPointer)
                    continue
                val x = event.getX(index)
                val y = event.getY(index)
                buttons().firstOrNull { it.bounds.contains(x, y) }?.let {
                    next[it.id] = true
                    continue
                }

                val movement = movementBounds()
                if (movement.contains(x, y)) {
                    xAxis = ((x - movement.centerX()) / (movement.width() / 2f)).coerceIn(-1f, 1f)
                    yAxis = ((y - movement.centerY()) / (movement.height() / 2f)).coerceIn(-1f, 1f)
                    xActive = true
                    yActive = true
                    if (!TeknoParrotSession.isDrivingProfile) {
                        next[TeknoParrotJvsInput.BUTTON_LEFT] = xAxis < -0.35f
                        next[TeknoParrotJvsInput.BUTTON_RIGHT] = xAxis > 0.35f
                        next[TeknoParrotJvsInput.BUTTON_UP] = yAxis < -0.35f
                        next[TeknoParrotJvsInput.BUTTON_DOWN] = yAxis > 0.35f
                    }
                    continue
                }

                if (TeknoParrotSession.isDrivingProfile && gasBounds().contains(x, y)) {
                    gas = (1f - (y - gasBounds().top) / gasBounds().height()).coerceIn(0f, 1f)
                    gasActive = true
                } else if (TeknoParrotSession.isDrivingProfile && brakeBounds().contains(x, y)) {
                    brake = (1f - (y - brakeBounds().top) / brakeBounds().height()).coerceIn(0f, 1f)
                    brakeActive = true
                }
            }
        }

        for (id in states.indices) {
            if (states[id] != next[id]) {
                states[id] = next[id]
                TeknoParrotJvsInput.setOverlayButton(id, next[id])
            }
        }
        TeknoParrotJvsInput.setOverlayAxis(TeknoParrotJvsInput.AXIS_X, xAxis, xActive)
        val stickY = if (TeknoParrotSession.isVirtuaStriker4 && yActive)
            TeknoParrotVirtuaStriker4.touchY(yAxis) else yAxis
        TeknoParrotJvsInput.setOverlayAxis(TeknoParrotJvsInput.AXIS_Y, stickY, yActive)
        TeknoParrotJvsInput.setOverlayAxis(TeknoParrotJvsInput.AXIS_GAS, gas, gasActive)
        TeknoParrotJvsInput.setOverlayAxis(TeknoParrotJvsInput.AXIS_BRAKE, brake, brakeActive)
        return true
    }

    fun clear() {
        states.fill(false)
        TeknoParrotJvsInput.clearOverlayInput()
    }

    private fun buttons(): List<Button> {
        val unit = min(width, height)
        val diameter = unit * 0.125f
        val gap = diameter * 0.12f
        fun oval(cx: Float, cy: Float) = RectF(
            cx - diameter / 2, cy - diameter / 2,
            cx + diameter / 2, cy + diameter / 2
        )

        val utilityY = diameter * 0.7f
        val actionRight = width - diameter * 0.75f
        val actionBottom = height - diameter * 0.75f
        val buttons = mutableListOf(
            Button(TeknoParrotJvsInput.BUTTON_COIN, "COIN", oval(width * 0.35f, utilityY)),
            Button(TeknoParrotJvsInput.BUTTON_START, "START", oval(width * 0.5f, utilityY)),
            Button(TeknoParrotJvsInput.BUTTON_SERVICE, "SERVICE", oval(width * 0.65f, utilityY)),
            Button(TeknoParrotJvsInput.BUTTON_TEST, "TEST", oval(width * 0.8f, utilityY)),
            Button(TeknoParrotJvsInput.BUTTON_1, "B1", oval(actionRight, actionBottom)),
            Button(TeknoParrotJvsInput.BUTTON_2, "B2", oval(actionRight - diameter - gap, actionBottom)),
            Button(TeknoParrotJvsInput.BUTTON_3, "B3", oval(actionRight, actionBottom - diameter - gap)),
            Button(TeknoParrotJvsInput.BUTTON_4, "B4", oval(actionRight - diameter - gap, actionBottom - diameter - gap)),
            Button(TeknoParrotJvsInput.BUTTON_5, "B5", oval(actionRight, actionBottom - 2 * (diameter + gap))),
            Button(TeknoParrotJvsInput.BUTTON_6, "B6", oval(actionRight - diameter - gap, actionBottom - 2 * (diameter + gap)))
        )
        if (TeknoParrotSession.isVirtuaStriker4) {
            buttons.add(Button(TeknoParrotJvsInput.BUTTON_9, "DASH",
                oval(actionRight - 2 * (diameter + gap), actionBottom)))
        }
        return buttons
    }

    private fun movementBounds(): RectF {
        val size = min(width, height) * 0.34f
        return RectF(width * 0.05f, height - size - height * 0.05f, width * 0.05f + size, height * 0.95f)
    }

    private fun gasBounds(): RectF {
        val unit = min(width, height)
        return RectF(width * 0.48f, height - unit * 0.34f, width * 0.57f, height - unit * 0.05f)
    }

    private fun brakeBounds(): RectF {
        val unit = min(width, height)
        return RectF(width * 0.36f, height - unit * 0.34f, width * 0.45f, height - unit * 0.05f)
    }

    private fun drawPedal(canvas: Canvas, bounds: RectF, label: String) {
        canvas.drawRoundRect(bounds, 14f, 14f, fill)
        canvas.drawRoundRect(bounds, 14f, 14f, outline)
        canvas.drawText(label, bounds.centerX(), bounds.centerY(), text)
    }
}
