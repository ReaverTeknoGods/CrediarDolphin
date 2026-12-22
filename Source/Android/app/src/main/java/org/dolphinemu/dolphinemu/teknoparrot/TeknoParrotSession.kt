// Copyright 2026 TeknoParrot Project
// SPDX-License-Identifier: GPL-2.0-or-later

package org.dolphinemu.dolphinemu.teknoparrot

import android.content.Context
import android.content.Intent
import android.os.ParcelFileDescriptor
import com.teknogods.input.MappedGamepads
import org.dolphinemu.dolphinemu.NativeLibrary
import org.dolphinemu.dolphinemu.activities.EmulationActivity
import java.io.File
import java.io.RandomAccessFile
import java.lang.ref.WeakReference

/** Signature-protected TPUI companion session for the TeknoDolphin runtime. */
object TeknoParrotSession {
    const val ACTION_LAUNCH_GAME = "com.teknoparrot.dolphin.action.LAUNCH_GAME"
    const val ACTION_STOP_GAME = "com.teknoparrot.dolphin.action.STOP_GAME"
    const val ACTION_QUERY_SESSION = "com.teknoparrot.dolphin.action.QUERY_SESSION"
    const val ACTION_SESSION_STATUS = "com.teknoparrot.dolphin.action.SESSION_STATUS"
    const val ACTION_QUERY_CATALOG = "com.teknoparrot.dolphin.action.QUERY_CATALOG"
    const val ACTION_CATALOG_STATUS = "com.teknoparrot.dolphin.action.CATALOG_STATUS"

    const val EXTRA_GAME_PATH = "com.teknoparrot.dolphin.extra.GAME_PATH"
    const val EXTRA_GAME_ID = "com.teknoparrot.dolphin.extra.GAME_ID"
    const val EXTRA_PROFILE_NAME = "com.teknoparrot.dolphin.extra.PROFILE_NAME"
    const val EXTRA_INPUT_PAGE_PATH = "com.teknoparrot.dolphin.extra.INPUT_PAGE_PATH"
    const val EXTRA_CALLBACK_PACKAGE = "com.teknoparrot.dolphin.extra.CALLBACK_PACKAGE"
    const val EXTRA_SESSION_TOKEN = "com.teknoparrot.dolphin.extra.SESSION_TOKEN"
    const val EXTRA_SESSION_STATUS = "com.teknoparrot.dolphin.extra.SESSION_STATUS"
    const val EXTRA_GAME_IDS = "com.teknoparrot.dolphin.extra.GAME_IDS"

    private const val TPUI_PACKAGE = "com.teknoparrot.ui"
    private val TOKEN = Regex("[A-Za-z0-9_-]{32,128}")
    private val PROFILE = Regex("[A-Za-z0-9_. -]{1,128}")
    private val GAME_EXTENSIONS = setOf("iso", "gcm", "wbfs", "rvz", "wad", "dol", "elf")

    @Volatile private var callbackPackage = ""
    @Volatile private var token = ""
    @Volatile private var status = "stopped"
    internal var gamepads: MappedGamepads? = null
        private set
    var touchEnabled = true
        private set
    @Volatile var profileName = ""
        private set
    @Volatile var gameId = ""
        private set
    @Volatile private var activity = WeakReference<EmulationActivity>(null)

    val isActive: Boolean
        get() = token.isNotBlank() && status != "stopped"

    private var layout: TeknoParrotArcadeLayout? = null

    val isDrivingProfile: Boolean
        get() = layout == TeknoParrotArcadeLayout.MARIO_KART || layout == TeknoParrotArcadeLayout.F_ZERO

    val isVirtuaStriker4: Boolean
        get() = layout == TeknoParrotArcadeLayout.VIRTUA_STRIKER_4

    fun isLaunchIntent(intent: Intent?): Boolean = intent?.action == ACTION_LAUNCH_GAME

    /** Validates the caller envelope, maps JVS input, and resolves private game storage. */
    fun begin(context: Context, intent: Intent): String? {
        if (!isLaunchIntent(intent))
            return null

        val requestedCallback = intent.getStringExtra(EXTRA_CALLBACK_PACKAGE)
            ?.takeIf { it == TPUI_PACKAGE } ?: return null
        val requestedToken = intent.getStringExtra(EXTRA_SESSION_TOKEN)
            ?.takeIf(TOKEN::matches) ?: return null
        val requestedProfile = intent.getStringExtra(EXTRA_PROFILE_NAME)
            ?.takeIf(PROFILE::matches) ?: return null
        val requestedGame = intent.getStringExtra(EXTRA_GAME_PATH)?.let(::File) ?: return null
        val externalRoot = context.getExternalFilesDir(null)?.canonicalFile ?: return null
        val gameRoot = File(externalRoot, "TeknoParrot/games").canonicalFile
        val canonicalGame = runCatching { requestedGame.canonicalFile }.getOrNull() ?: return null
        if (canonicalGame.parentFile != gameRoot)
            return null
        val requestedGameId = intent.getStringExtra(EXTRA_GAME_ID)?.take(128) ?: return null
        val supportedGame =
            TeknoParrotSupportedGames.resolve(requestedGameId, canonicalGame.name) ?: return null
        val selectedDocument = TeknoParrotGameStorage.resolve(context, supportedGame)
        val legacyGame = canonicalGame.takeIf {
            it.isFile && it.length() > 0L && it.extension.lowercase() in GAME_EXTENSIONS
        }?.absolutePath
        val launchTarget = selectedDocument ?: legacyGame ?: return null

        val requestedPage = intent.getStringExtra(EXTRA_INPUT_PAGE_PATH)
            ?.takeIf { it.isNotBlank() }
            ?.let(::File)
            ?: File(externalRoot, "TeknoParrot/bridge/TeknoParrot_JvsState.page")
        val bridgeRoot = File(externalRoot, "TeknoParrot/bridge").canonicalFile
        val canonicalPage = runCatching { requestedPage.canonicalFile }.getOrNull() ?: return null
        if (!canonicalPage.toPath().startsWith(bridgeRoot.toPath()))
            return null

        // Release the previous publisher before resetting a reused page.
        gamepads?.pause()
        if (!attachInputPage(canonicalPage, supportedGame.layout)) {
            gamepads?.resume()
            return null
        }
        TeknoParrotJvsInput.clearOverlayInput()

        callbackPackage = requestedCallback
        token = requestedToken
        profileName = requestedProfile
        gameId = supportedGame.gameId
        layout = supportedGame.layout
        touchEnabled = intent.getBooleanExtra("touchControls", true)
        val saved = intent.getStringArrayExtra("gamepadBindings")
        // Route VS4 defaults through the same two-slot page as saved controls.
        // The generic single-player overlay writes pedals into P2 X/Y.
        val controls = if (isVirtuaStriker4) {
            val mappings = intent.getStringArrayExtra("mappings") ?: emptyArray()
            val axes = intent.getStringArrayExtra("axes")
            Intent(intent)
                .putExtra("gamepadBindings", TeknoParrotVirtuaStriker4.bindings(saved, mappings, axes))
                .putExtra("axes", TeknoParrotVirtuaStriker4.axisTypes(mappings, axes))
        } else intent
        gamepads = if (!isVirtuaStriker4 && saved.isNullOrEmpty()) null else {
            val input = runCatching {
                TeknoParrotMappedInput(canonicalPage, supportedGame.layout)
            }
                .getOrElse {
                    clear()
                    return null
                }
            MappedGamepads.create(context, controls, input::publish)
        }
        status = "accepted"
        publish(context, "accepted")
        return launchTarget
    }

    fun attachActivity(value: EmulationActivity) {
        activity = WeakReference(value)
    }

    fun markRunning(context: Context) {
        if (isActive && status != "running")
            publish(context, "running")
    }

    fun finish(context: Context) {
        if (!isActive)
            return
        publish(context, "stopped")
        clear()
    }

    fun handleControl(context: Context, intent: Intent) {
        val requestedCallback = intent.getStringExtra(EXTRA_CALLBACK_PACKAGE)
            ?.takeIf { it == TPUI_PACKAGE } ?: return
        val requestedToken = intent.getStringExtra(EXTRA_SESSION_TOKEN)
            ?.takeIf(TOKEN::matches) ?: return

        if (!isActive) {
            sendStatus(context, requestedCallback, requestedToken, "stopped", "", "")
            return
        }
        if (requestedToken != token || requestedCallback != callbackPackage)
            return

        when (intent.action) {
            ACTION_QUERY_SESSION -> publish(context, status)
            ACTION_STOP_GAME -> {
                publish(context, "stopping")
                activity.get()?.runOnUiThread {
                    NativeLibrary.StopEmulation()
                    activity.get()?.finishAndRemoveTask()
                }
            }
        }
    }

    fun publish(context: Context, newStatus: String) {
        status = newStatus
        if (callbackPackage == TPUI_PACKAGE && token.isNotBlank())
            sendStatus(context, callbackPackage, token, status, profileName, gameId)
    }

    private fun sendStatus(
        context: Context,
        callback: String,
        sessionToken: String,
        sessionStatus: String,
        profile: String,
        id: String
    ) {
        context.applicationContext.sendBroadcast(
            Intent(ACTION_SESSION_STATUS)
                .setPackage(callback)
                .putExtra(EXTRA_SESSION_TOKEN, sessionToken)
                .putExtra(EXTRA_SESSION_STATUS, sessionStatus)
                .putExtra(EXTRA_PROFILE_NAME, profile)
                .putExtra(EXTRA_GAME_ID, id)
        )
    }

    private fun attachInputPage(page: File, layout: TeknoParrotArcadeLayout): Boolean = runCatching {
        page.parentFile?.mkdirs()
        RandomAccessFile(page, "rw").use { file ->
            if (file.length() < 4096L)
                file.setLength(4096L)
            // A running reader may still have this file mapped during a relaunch.
            val header = ByteArray(64)
            TeknoParrotMappedInput.initialAxes(layout).copyInto(header, destinationOffset = 12)
            file.seek(0L)
            file.write(header)
        }
        ParcelFileDescriptor.open(page, ParcelFileDescriptor.MODE_READ_WRITE).use { descriptor ->
            check(TeknoParrotJvsInput.setInputPageFileDescriptor(descriptor.fd))
        }
        true
    }.getOrDefault(false)

    private fun clear() {
        gamepads?.pause()
        gamepads = null
        touchEnabled = true
        TeknoParrotJvsInput.clearOverlayInput()
        TeknoParrotJvsInput.clearInputPage()
        callbackPackage = ""
        token = ""
        status = "stopped"
        profileName = ""
        gameId = ""
        layout = null
        activity.clear()
    }

    fun readyGameIds(context: Context): ArrayList<String> {
        val gameRoot = context.getExternalFilesDir(null)?.let { File(it, "TeknoParrot/games") }
        val ids = TeknoParrotSupportedGames.all()
            .filter { game ->
                TeknoParrotGameStorage.resolve(context, game) != null ||
                    gameRoot?.let { File(it, game.fileName) }
                        ?.let { it.isFile && it.length() > 0L } == true
            }
            .map { it.fileName }
            .sorted()
            .toList()
        return ArrayList(ids)
    }
}
