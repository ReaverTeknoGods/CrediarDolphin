// Copyright 2026 TeknoParrot Project
// SPDX-License-Identifier: GPL-2.0-or-later

package org.dolphinemu.dolphinemu.teknoparrot

import com.teknogods.input.GamepadBindings
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class TeknoParrotMappedInputTest {
    @Test
    fun fZeroPaddlesReachTriforceWithoutChangingOtherGames() {
        val page = File.createTempFile("jvs", ".page")
        try {
            page.writeBytes(ByteArray(4096))
            val pad = GamepadBindings(null, null, null, arrayOf(
                "ExtensionTwo12|0|key|102|0|0|0", "P2Button2|0|key|103|0|0|0"
            ))
            val input = TeknoParrotMappedInput(page, TeknoParrotArcadeLayout.F_ZERO)
            fun mask() = ByteBuffer.wrap(page.readBytes()).order(ByteOrder.LITTLE_ENDIAN).getInt(8)
            pad.key(0, 102, true)
            input.publish(pad.snapshot())
            assertEquals(0x28000000, mask())
            pad.key(0, 102, false)
            pad.key(0, 103, true)
            input.publish(pad.snapshot())
            assertEquals(0xa0, mask())
            TeknoParrotMappedInput(page, TeknoParrotArcadeLayout.VIRTUA_STRIKER_3).publish(pad.snapshot())
            assertEquals(0x80, mask())
            pad.release(-1)
            input.publish(pad.snapshot())
            assertEquals(0, mask())
        } finally {
            page.deleteOnExit()
        }
    }
}
