// Copyright 2026 TeknoParrot Project
// SPDX-License-Identifier: GPL-2.0-or-later

package org.dolphinemu.dolphinemu.teknoparrot

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import kotlin.math.abs
import kotlin.math.max

object TeknoParrotInputRouter {
    private const val DEAD_ZONE = 0.35f

    fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!TeknoParrotSession.isActive)
            return false
        TeknoParrotSession.gamepads?.let { return it.key(event) }
        val button = when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_START -> TeknoParrotJvsInput.BUTTON_START
            KeyEvent.KEYCODE_BUTTON_SELECT -> TeknoParrotJvsInput.BUTTON_COIN
            KeyEvent.KEYCODE_BUTTON_A -> TeknoParrotJvsInput.BUTTON_1
            KeyEvent.KEYCODE_BUTTON_B -> TeknoParrotJvsInput.BUTTON_2
            KeyEvent.KEYCODE_BUTTON_X -> TeknoParrotJvsInput.BUTTON_3
            KeyEvent.KEYCODE_BUTTON_Y -> TeknoParrotJvsInput.BUTTON_4
            KeyEvent.KEYCODE_BUTTON_L1 -> TeknoParrotJvsInput.BUTTON_5
            KeyEvent.KEYCODE_BUTTON_R1 -> TeknoParrotJvsInput.BUTTON_6
            KeyEvent.KEYCODE_BUTTON_THUMBL -> TeknoParrotJvsInput.BUTTON_SERVICE
            KeyEvent.KEYCODE_BUTTON_THUMBR -> TeknoParrotJvsInput.BUTTON_TEST
            KeyEvent.KEYCODE_DPAD_UP -> TeknoParrotJvsInput.BUTTON_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> TeknoParrotJvsInput.BUTTON_DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> TeknoParrotJvsInput.BUTTON_LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> TeknoParrotJvsInput.BUTTON_RIGHT
            else -> return false
        }
        if (event.repeatCount == 0)
            TeknoParrotJvsInput.setOverlayButton(button, event.action == KeyEvent.ACTION_DOWN)
        return true
    }

    fun dispatchMotionEvent(event: MotionEvent): Boolean {
        if (!TeknoParrotSession.isActive)
            return false
        TeknoParrotSession.gamepads?.let { return it.motion(event) }
        if (event.source and InputDevice.SOURCE_JOYSTICK != InputDevice.SOURCE_JOYSTICK)
            return false

        val x = centered(event.getAxisValue(MotionEvent.AXIS_X))
        val y = centered(event.getAxisValue(MotionEvent.AXIS_Y))
        val hatX = centered(event.getAxisValue(MotionEvent.AXIS_HAT_X))
        val hatY = centered(event.getAxisValue(MotionEvent.AXIS_HAT_Y))
        TeknoParrotJvsInput.setOverlayAxis(TeknoParrotJvsInput.AXIS_X, x, true)
        TeknoParrotJvsInput.setOverlayAxis(TeknoParrotJvsInput.AXIS_Y, y, true)

        val directionX = if (abs(hatX) > abs(x)) hatX else x
        val directionY = if (abs(hatY) > abs(y)) hatY else y
        TeknoParrotJvsInput.setOverlayButton(TeknoParrotJvsInput.BUTTON_LEFT, directionX < -DEAD_ZONE)
        TeknoParrotJvsInput.setOverlayButton(TeknoParrotJvsInput.BUTTON_RIGHT, directionX > DEAD_ZONE)
        TeknoParrotJvsInput.setOverlayButton(TeknoParrotJvsInput.BUTTON_UP, directionY < -DEAD_ZONE)
        TeknoParrotJvsInput.setOverlayButton(TeknoParrotJvsInput.BUTTON_DOWN, directionY > DEAD_ZONE)

        val gas = max(
            event.getAxisValue(MotionEvent.AXIS_RTRIGGER),
            event.getAxisValue(MotionEvent.AXIS_RZ)
        ).coerceIn(0f, 1f)
        val brake = max(
            event.getAxisValue(MotionEvent.AXIS_LTRIGGER),
            event.getAxisValue(MotionEvent.AXIS_Z)
        ).coerceIn(0f, 1f)
        TeknoParrotJvsInput.setOverlayAxis(TeknoParrotJvsInput.AXIS_GAS, gas, true)
        TeknoParrotJvsInput.setOverlayAxis(TeknoParrotJvsInput.AXIS_BRAKE, brake, true)
        return true
    }

    private fun centered(value: Float): Float = if (abs(value) < 0.08f) 0f else value
}
