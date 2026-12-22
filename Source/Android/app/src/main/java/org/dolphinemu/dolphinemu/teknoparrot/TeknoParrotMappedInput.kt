// Copyright 2026 TeknoParrot Project
// SPDX-License-Identifier: GPL-2.0-or-later

package org.dolphinemu.dolphinemu.teknoparrot

import com.teknogods.input.GamepadBindings
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.roundToInt

/** DolphinJvsPipeExtended wire layout. The native reader merges its touch overlay separately. */
internal class TeknoParrotMappedInput(
    page: File,
    private val layout: TeknoParrotArcadeLayout
) {
    private val driving = layout == TeknoParrotArcadeLayout.MARIO_KART ||
        layout == TeknoParrotArcadeLayout.F_ZERO
    private val state = RandomAccessFile(page, "rw").use {
        it.channel.map(FileChannel.MapMode.READ_WRITE, 0, 64).order(ByteOrder.LITTLE_ENDIAN)
    }

    fun publish(frame: GamepadBindings.Frame) {
        var mask = 0
        for (bit in buttons.indices)
            if (frame.pressed(buttons[bit])) mask = mask or (1 shl bit)

        // F-Zero's TPUI profile labels the paddles as P2. The Triforce
        // adapter reads P1 button 8/2 to drive those two P2 cabinet lines.
        if (layout == TeknoParrotArcadeLayout.F_ZERO) {
            if (frame.pressed("ExtensionTwo12")) mask = mask or 0x08000000
            if (frame.pressed("P2Button2")) mask = mask or 0x00000020
        }
        state.putInt(8, mask)
        state.put(12, stick(frame.axis("Analog0")))
        state.put(13, stickY(frame.axis("Analog2")))
        state.put(14, if (driving) pedal(frame.pedal("Analog4")) else stick(frame.axis("Analog4")))
        state.put(15, if (driving) pedal(frame.pedal("Analog6")) else stickY(frame.axis("Analog6")))
        state.putInt(32, if (frame.pressed("Coin1") || frame.pressed("Coin2")) 1 else 0)
    }

    private fun stick(value: Float) = ((value + 1f) * 127.5f).roundToInt().toByte()
    private fun stickY(value: Float) = if (layout == TeknoParrotArcadeLayout.VIRTUA_STRIKER_4)
        TeknoParrotVirtuaStriker4.stickY(value).toByte() else stick(value)
    private fun pedal(value: Float) = (value * 255f).roundToInt().toByte()

    companion object {
        /** Center both sticks before the native reader can see the page. */
        fun initialAxes(layout: TeknoParrotArcadeLayout): ByteArray {
            val center = 0x80.toByte()
            val second = if (layout == TeknoParrotArcadeLayout.VIRTUA_STRIKER_4) center else 0.toByte()
            return byteArrayOf(center, center, second, second)
        }

        private val buttons = arrayOf(
            "Test", "P1ButtonStart", "P1Button1", "P2ButtonStart",
            "P2Button1", "P1Button2", "Service1", "P2Button2",
            "Service2", "P1Button3", "P1ButtonLeft", "P1ButtonUp",
            "P1ButtonRight", "P1ButtonDown", "P2Button3", "P2ButtonLeft",
            "P2ButtonUp", "P2ButtonRight", "P2ButtonDown", "P1Button4",
            "P1Button5", "P1Button6", "ExtensionOne11", "P2Button4",
            "P2Button5", "P2Button6", "ExtensionTwo11", "ExtensionOne12",
            "ExtensionOne13", "ExtensionTwo12", "ExtensionTwo13"
        )
    }
}
