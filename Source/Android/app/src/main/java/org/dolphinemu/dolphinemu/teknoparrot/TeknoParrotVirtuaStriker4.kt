// Copyright 2026 Nico Giansanti
// SPDX-License-Identifier: GPL-2.0-or-later

package org.dolphinemu.dolphinemu.teknoparrot

import android.view.KeyEvent
import android.view.MotionEvent
import kotlin.math.roundToInt

/** VS4 and Ver.2006 have two independent sticks and no pedal channels. */
internal object TeknoParrotVirtuaStriker4 {
    // The game inverts raw Y and can store zero as the opposite calibration
    // limit at full travel. Keep both sticks one count inside each Y endpoint.
    fun stickY(value: Float): Int = ((value + 1f) * 127.5f).roundToInt().coerceIn(1, 254)

    fun touchY(screenY: Float): Float {
        // Native AxisToByte truncates. Stay inside the chosen byte's interval
        // so float conversion cannot round a boundary down to zero.
        return (stickY(-screenY) + 0.25f) / 127.5f - 1f
    }

    fun bindings(
        saved: Array<String>?, mappings: Array<String>, axes: Array<String>?
    ): Array<String> {
        if (!saved.isNullOrEmpty()) {
            // TPUI reverses Up/Down targets for digital alternatives declared as
            // AnalogJoystickReverse. Normalize them before applying stick semantics.
            // A partial user layout is intentional. Leave unassigned actions empty.
            val reversed = mappings.indices.filter {
                isY(mappings[it]) && axes?.getOrNull(it) == "AnalogJoystickReverse"
            }.map { mappings[it] }
            return Array(saved.size) { index ->
                val rule = saved[index]
                if (rule.substringBefore('|') !in reversed) rule
                else when (rule.substringAfterLast('|')) {
                    "-1" -> rule.substringBeforeLast('|') + "|1"
                    "1" -> rule.substringBeforeLast('|') + "|-1"
                    else -> rule
                }
            }
        }
        val result = mutableListOf<String>()
        for (slot in 0..1) {
            val player = "P" + (slot + 1) + "Button"
            val x = "Analog" + slot * 4
            val y = "Analog" + (slot * 4 + 2)
            fun key(action: String, code: Int, target: Int = 0) {
                result.add("$action|$slot|key|$code|0|0|$target")
            }
            fun axis(action: String, code: Int, direction: Int) {
                result.add("$action|$slot|axis|$code|$direction|0|0")
            }

            axis(x, MotionEvent.AXIS_X, 1)
            axis(y, MotionEvent.AXIS_Y, -1)
            key(x, KeyEvent.KEYCODE_DPAD_LEFT, -1)
            key(x, KeyEvent.KEYCODE_DPAD_RIGHT, 1)
            key(y, KeyEvent.KEYCODE_DPAD_UP, 1)
            key(y, KeyEvent.KEYCODE_DPAD_DOWN, -1)

            key("Coin1", KeyEvent.KEYCODE_BUTTON_SELECT)
            key("Service1", KeyEvent.KEYCODE_BUTTON_THUMBL)
            key("Test", KeyEvent.KEYCODE_BUTTON_THUMBR)
            key(player + "Start", KeyEvent.KEYCODE_BUTTON_START)
            key(player + "1", KeyEvent.KEYCODE_BUTTON_A)
            key(player + "2", KeyEvent.KEYCODE_BUTTON_B)
            key(player + "3", KeyEvent.KEYCODE_BUTTON_X)
            key(player + "4", KeyEvent.KEYCODE_BUTTON_Y)
            key(player + "5", KeyEvent.KEYCODE_BUTTON_L1)
            key(player + "6", KeyEvent.KEYCODE_BUTTON_R1)
            val dash = if (slot == 0) "ExtensionOne13" else "ExtensionTwo13"
            axis(dash, MotionEvent.AXIS_RTRIGGER, 1)
        }
        return result.toTypedArray()
    }

    private fun isY(mapping: String) = mapping == "Analog2" || mapping == "Analog6"

    // IOPorts converts stick Y to the cabinet's down-positive coordinate.
    // TPUI labels these sticks AnalogJoystickReverse, also used for light
    // guns. Select stick semantics here so the decoder converts Android Y
    // once, without changing explicit raw-axis reversal.
    fun axisTypes(mappings: Array<String>, axes: Array<String>?): Array<String> =
        Array(mappings.size) { index ->
            if (isY(mappings[index])) "AnalogJoystickY" else axes?.getOrNull(index) ?: "None"
        }
}
