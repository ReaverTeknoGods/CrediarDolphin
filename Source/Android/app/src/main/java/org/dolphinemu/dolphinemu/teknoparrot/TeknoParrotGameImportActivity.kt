// Copyright 2026 TeknoParrot Project
// SPDX-License-Identifier: GPL-2.0-or-later

package org.dolphinemu.dolphinemu.teknoparrot

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Log
import androidx.appcompat.app.AppCompatActivity
import java.io.File

/** SAF-based importer which lets the companion privately own a selected game image. */
class TeknoParrotGameImportActivity : AppCompatActivity() {
    private var expectedName = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        expectedName = intent.getStringExtra(EXTRA_EXPECTED_FILE)?.trim().orEmpty()
        if (!isSafeGameName(expectedName)) {
            finishWith(false)
            return
        }
        if (savedInstanceState == null) {
            startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    // Providers disagree on arcade-image MIME types (Samsung
                    // exposes ISO files as application/x-iso9660-image). The
                    // exact allowlisted filename is validated before and after
                    // selection, so accepting every provider MIME is safe.
                    type = "*/*"
                },
                PICK_GAME
            )
        }
    }

    @Deprecated("Android still dispatches the SAF result through this callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK_GAME)
            return
        val source = data?.data
        if (resultCode != Activity.RESULT_OK || source == null) {
            finishWith(false)
            return
        }
        val selectedName = runCatching {
            contentResolver.query(
                source,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
        if (!expectedName.equals(selectedName, ignoreCase = true)) {
            Log.w(TAG, "Rejected selected game image: expected=$expectedName selected=$selectedName")
            finishWith(false)
            return
        }

        Thread {
            val imported = runCatching {
                val externalRoot = getExternalFilesDir(null) ?: error("external files unavailable")
                val root = File(externalRoot, "TeknoParrot/games").apply { mkdirs() }
                val destination = File(root, expectedName).canonicalFile
                check(destination.toPath().startsWith(root.canonicalFile.toPath()))
                val temporary = File(root, expectedName + ".importing")
                try {
                    contentResolver.openInputStream(source).use { input ->
                        requireNotNull(input)
                        temporary.outputStream().use(input::copyTo)
                    }
                    check(temporary.length() > 0L)
                    if (destination.exists())
                        check(destination.delete())
                    check(temporary.renameTo(destination))
                } finally {
                    if (temporary.exists())
                        temporary.delete()
                }
                true
            }.onFailure { error ->
                Log.e(TAG, "Failed to import $expectedName", error)
            }.getOrDefault(false)
            runOnUiThread { finishWith(imported) }
        }.start()
    }

    private fun finishWith(success: Boolean) {
        setResult(if (success) Activity.RESULT_OK else Activity.RESULT_CANCELED)
        finish()
    }

    private fun isSafeGameName(name: String): Boolean {
        if (name.isBlank() || name.length > 255 || name != File(name).name)
            return false
        return TeknoParrotSupportedGames.isSupportedFileName(name)
    }

    companion object {
        const val EXTRA_EXPECTED_FILE = "com.teknoparrot.dolphin.extra.EXPECTED_FILE"
        private const val PICK_GAME = 0xD011
        private const val TAG = "TeknoParrotImport"
    }
}
