package com.teknogods.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MappedGamepadsTest {
    private val bindings = GamepadBindings(null, arrayOf("Analog2"), arrayOf("Gas"), arrayOf(
        "Coin1|0|key|109|0|0|0",
        "Analog2|1|key|96|0|0|0",
    ))
    private var tick: Runnable? = null
    private var latest = bindings.snapshot()
    private val frames = CabinetFrames(
        bindings::snapshot, { latest = it },
        { task, delay ->
            assertEquals(17L, delay)
            assertNull(tick)
            tick = task
        },
        { tick = null },
    )

    private fun press(slot: Int, key: Int, held: Boolean) {
        bindings.key(slot, key, held)
        frames.input()
    }

    private fun poll() {
        val task = checkNotNull(tick)
        tick = null
        task.run()
    }

    @Test
    fun quickTapAndNestedPedalTapEachReachOnePollThenRelease() {
        press(0, 109, true)
        press(0, 109, false)
        press(1, 96, true)
        press(1, 96, false)
        assertEquals(true, latest.pressed("Coin1"))
        poll()
        assertEquals(false, latest.pressed("Coin1"))
        assertEquals(1f, latest.pedal("Analog2"), 0f)
        poll()
        assertEquals(0f, latest.pedal("Analog2"), 0f)
        assertNull(tick)
    }

    @Test
    fun disconnectAndPauseBypassQueuedPressesWithoutDroppingAnotherSlot() {
        press(0, 109, true)
        press(1, 96, true)
        press(1, 96, false)
        bindings.release(0)
        frames.disconnected()
        assertEquals(false, latest.pressed("Coin1"))
        assertEquals(1f, latest.pedal("Analog2"), 0f)
        poll()
        assertEquals(0f, latest.pedal("Analog2"), 0f)
        press(0, 109, true)
        press(1, 96, true)
        bindings.release(-1)
        frames.reset()
        assertEquals(false, latest.pressed("Coin1"))
        assertEquals(0f, latest.pedal("Analog2"), 0f)
        assertNull(tick)
    }
}
