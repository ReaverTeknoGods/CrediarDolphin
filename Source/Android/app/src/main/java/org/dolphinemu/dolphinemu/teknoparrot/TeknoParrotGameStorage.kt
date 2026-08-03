// Copyright 2026 TeknoParrot Project
// SPDX-License-Identifier: GPL-2.0-or-later

package org.dolphinemu.dolphinemu.teknoparrot

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log

/** Persists and validates user-selected game documents without copying their contents. */
internal object TeknoParrotGameStorage {
    private const val PREFERENCES = "teknoparrot_game_images"
    private const val URI_KEY_PREFIX = "uri."
    private const val TAG = "TeknoParrotStorage"

    fun persist(
        context: Context,
        expectedName: String,
        source: Uri,
        grantFlags: Int
    ): Boolean {
        val game = TeknoParrotSupportedGames.findByFileName(expectedName) ?: return false
        if (!source.scheme.equals("content", ignoreCase = true))
            return false

        val resolver = context.contentResolver
        val readGrant = grantFlags and Intent.FLAG_GRANT_READ_URI_PERMISSION
        if (readGrant == 0)
            return false

        val alreadyPersisted = hasReadPermission(context, source)
        try {
            resolver.takePersistableUriPermission(source, readGrant)
        } catch (error: SecurityException) {
            Log.e(TAG, "The selected provider did not grant persistent access to ${game.fileName}", error)
            return false
        }

        if (!hasReadPermission(context, source) || !isReadable(context, game, source)) {
            if (!alreadyPersisted)
                release(context, source)
            return false
        }

        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val key = key(game)
        val previous = preferences.getString(key, null)?.let(Uri::parse)
        if (!preferences.edit().putString(key, source.toString()).commit()) {
            if (!alreadyPersisted)
                release(context, source)
            return false
        }

        if (previous != null && previous != source &&
            preferences.all.values.none { it == previous.toString() })
            release(context, previous)
        return true
    }

    fun resolve(context: Context, game: TeknoParrotSupportedGame): String? {
        val stored = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .getString(key(game), null)
            ?.let(Uri::parse)
            ?: return null
        if (!stored.scheme.equals("content", ignoreCase = true) ||
            !hasReadPermission(context, stored) ||
            !isReadable(context, game, stored))
            return null
        return stored.toString()
    }

    private fun key(game: TeknoParrotSupportedGame): String = URI_KEY_PREFIX + game.gameId

    private fun hasReadPermission(context: Context, uri: Uri): Boolean =
        context.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission
        }

    private fun isReadable(
        context: Context,
        game: TeknoParrotSupportedGame,
        uri: Uri
    ): Boolean = runCatching {
        val selectedName = context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
        if (!game.fileName.equals(selectedName, ignoreCase = true))
            return@runCatching false

        context.contentResolver.openFileDescriptor(uri, "r").use { descriptor ->
            descriptor != null && descriptor.statSize != 0L
        }
    }.onFailure { error ->
        Log.e(TAG, "Cannot read the selected document for ${game.fileName}", error)
    }.getOrDefault(false)

    private fun release(context: Context, uri: Uri) {
        runCatching {
            context.contentResolver.releasePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
    }
}
