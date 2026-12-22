package com.teknogods.input

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent

/** Publish a complete cabinet state on changes, including release on disconnect. */
internal class MappedGamepads private constructor(
    private val pads: AndroidGamepads,
    private val publish: (GamepadBindings.Frame) -> Unit,
) {
    companion object {
        // Keep the player's built-in controller layout for unconfigured games.
        fun create(context: Context, launch: Intent, publish: (GamepadBindings.Frame) -> Unit): MappedGamepads? {
            val pads = AndroidGamepads(context, launch)
            return if (pads.customBindings) MappedGamepads(pads, publish) else null
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val frames = CabinetFrames(
        pads::snapshot, publish,
        { task, delay -> handler.postDelayed(task, delay) },
        { task -> handler.removeCallbacks(task) },
    )

    init {
        pads.setOnDeviceRemoved { frames.disconnected() }
        frames.reset()
    }

    fun resume() = pads.resume()

    fun pause() {
        pads.pause()
        frames.reset()
    }

    fun clear() {
        pads.clear()
        frames.reset()
    }

    fun key(event: KeyEvent): Boolean = pads.key(event).also { if (it) frames.input() }

    fun motion(event: MotionEvent): Boolean = pads.motion(event).also { if (it) frames.input() }
}

/**
 * A native arcade reader polls the last published state independently of Android
 * events. Keep each sample available for one 60 Hz poll. A tap that starts and
 * ends between samples is latched by GamepadBindings and needs a final sample
 * to release it even if the controller sends no more events.
 */
internal class CabinetFrames(
    private val snapshot: () -> GamepadBindings.Frame,
    private val publish: (GamepadBindings.Frame) -> Unit,
    private val post: (Runnable, Long) -> Unit,
    private val cancel: (Runnable) -> Unit,
) : Runnable {
    private var scheduled = false
    private var dirty = false
    private var previous: GamepadBindings.Frame? = null

    fun input() {
        dirty = true
        if (!scheduled) run()
    }

    override fun run() {
        val frame = snapshot()
        if (previous !== frame) publish(frame)
        previous = frame
        scheduled = dirty
        dirty = false
        if (scheduled) post(this, 17L)
    }

    fun reset() {
        cancel(this)
        scheduled = false
        dirty = false
        run()
    }

    fun disconnected() {
        // Immediately release the missing controller. Retain a final poll for
        // a tap from another slot that may have been waiting for publication.
        cancel(this)
        scheduled = false
        input()
    }
}
