// Copyright 2026 Nico Giansanti
// SPDX-License-Identifier: GPL-2.0-or-later

package org.dolphinemu.dolphinemu.teknoparrot

import com.teknogods.input.GamepadBindings
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class TeknoParrotVirtuaStriker4Test {
    private val mappings = arrayOf("Analog0", "Analog2", "Analog4", "Analog6")
    private val axes = arrayOf("AnalogJoystick", "AnalogJoystickReverse",
        "AnalogJoystick", "AnalogJoystickReverse")

    private fun bindings(vararg saved: String) = GamepadBindings(
        null, mappings, TeknoParrotVirtuaStriker4.axisTypes(mappings, axes),
        TeknoParrotVirtuaStriker4.bindings(arrayOf(*saved), mappings, axes)
    )

    @Test
    fun startCentersFourAxesAndKeepsDrivingPedalsReleased() {
        val profile = checkNotNull(TeknoParrotSupportedGames.resolve(
            "VirtuaStriker4", "Virtua Striker 4 Ver.2006 (Export).gcm"))
        fun initial(layout: TeknoParrotArcadeLayout) =
            TeknoParrotMappedInput.initialAxes(layout).map { it.toInt() and 255 }
        assertEquals(listOf(128, 128, 128, 128), initial(profile.layout))
        assertEquals(listOf(128, 128, 0, 0), initial(TeknoParrotArcadeLayout.MARIO_KART))
        assertEquals(listOf(128, 128, 0, 0), initial(TeknoParrotArcadeLayout.F_ZERO))
    }

    @Test
    fun bothSticksReturnToCenterAndIgnorePedals() {
        val page = File.createTempFile("vs4", ".page")
        try {
            page.writeBytes(ByteArray(4096))
            val input = TeknoParrotMappedInput(page, TeknoParrotArcadeLayout.VIRTUA_STRIKER_4)
            val pad = bindings()
            fun read(): List<Int> {
                pad.update()
                input.publish(pad.snapshot())
                return page.readBytes().slice(12..15).map { it.toInt() and 255 }
            }
            val center = listOf(128, 128, 128, 128)
            assertEquals(center, read())
            for (axis in listOf(11, 14, 17, 18, 22, 23)) pad.axis(0, axis, 1f)
            pad.axis(0, 0, .05f)
            assertEquals(center, read())
            pad.axis(0, 0, -1f)
            pad.axis(0, 1, -1f)
            assertEquals(listOf(0, 254, 128, 128), read())
            pad.axis(1, 0, 1f)
            pad.axis(1, 1, 1f)
            assertEquals(listOf(0, 254, 255, 1), read())
            pad.axis(0, 1, 1f)
            pad.axis(1, 1, -1f)
            assertEquals(listOf(0, 1, 255, 254), read())
            pad.release(0)
            assertEquals(listOf(128, 128, 255, 254), read())
            pad.release(-1)
            assertEquals(center, read())
            pad.key(0, 19, true)
            pad.key(1, 22, true)
            assertEquals(listOf(128, 254, 255, 128), read())
            pad.key(0, 19, false)
            pad.key(1, 22, false)
            assertEquals(center, read())
            pad.axis(1, 15, -1f)
            pad.axis(1, 16, 1f)
            assertEquals(listOf(128, 128, 0, 1), read())
            pad.axis(1, 15, 0f)
            pad.axis(1, 16, 0f)
            assertEquals(center, read())
        } finally {
            page.deleteOnExit()
        }
    }

    @Test
    fun touchMatchesBothSticksWithoutSendingCalibrationEndpoints() {
        // Match the Android native overlay conversion, including truncation.
        for (raw in 0..255) {
            val y = raw / 127.5f - 1f
            val overlay = TeknoParrotVirtuaStriker4.touchY(-y)
            val expected = raw.coerceIn(1, 254)
            assertEquals(expected, TeknoParrotVirtuaStriker4.stickY(y))
            assertEquals(expected, ((overlay + 1f) * 127.5f).toInt())
        }
    }

    @Test
    fun savedDigitalTargetsFromReverseProfileDriveBothSticksUp() {
        val pad = bindings("Analog2|0|key|19|0|0|-1", "Analog2|0|key|20|0|0|1",
            "Analog6|1|key|19|0|0|-1", "Analog6|1|key|20|0|0|1")
        for (key in 19..20) {
            pad.key(0, key, true)
            pad.key(1, key, true)
            val expected = if (key == 19) 1f else -1f
            for (mapping in listOf("Analog2", "Analog6"))
                assertEquals(expected, pad.snapshot().axis(mapping), 0f)
            pad.release(-1)
        }
    }

    @Test
    fun dashAndServiceDefaultsKeepSticksAtRest() {
        val pad = bindings()
        pad.key(0, 105, true)
        pad.axis(1, 18, 1f)
        pad.key(0, 106, true)
        val frame = pad.snapshot()
        for (name in listOf("ExtensionOne13", "ExtensionTwo13", "Service1"))
            assertEquals(true, frame.pressed(name))
        for (key in mappings) assertEquals(0f, frame.axis(key), 0f)
        pad.release(-1)
        for (name in listOf("ExtensionOne13", "ExtensionTwo13", "Service1"))
            assertEquals(false, pad.snapshot().pressed(name))
    }

    @Test
    fun partialRemapsDoNotEnableDefaultsAndPreserveRawReversal() {
        val pad = bindings("Analog2|1|axis|1|-1|0|0", "Analog4|0|raw|11|1|1|0",
            "Analog6|0|key|96|0|0|-1")
        pad.axis(0, 0, 1f)
        pad.axis(0, 11, 1f)
        pad.axis(1, 1, -1f)
        pad.key(0, 96, true)
        val frame = pad.snapshot()
        assertEquals(0f, frame.axis("Analog0"), 0f)
        assertEquals(1f, frame.axis("Analog2"), 0f)
        assertEquals(-1f, frame.axis("Analog4"), 0f)
        assertEquals(1f, frame.axis("Analog6"), 0f)
        assertEquals(false, frame.pressed("P1Button1"))
        pad.release(-1)
        for (key in mappings) assertEquals(0f, pad.snapshot().axis(key), 0f)
    }
}
