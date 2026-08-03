// Copyright 2026 TeknoParrot Project
// SPDX-License-Identifier: GPL-2.0-or-later

package org.dolphinemu.dolphinemu.teknoparrot

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.appcompat.app.AppCompatActivity

/** SAF-based selector which persists read access without copying a selected game image. */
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
                    addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                    )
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
        Thread {
            val linked = runCatching {
                TeknoParrotGameStorage.persist(this, expectedName, source, data.flags)
            }.onFailure { error ->
                Log.e(TAG, "Failed to retain access to $expectedName", error)
            }.getOrDefault(false)
            runOnUiThread { finishWith(linked) }
        }.start()
    }

    private fun finishWith(success: Boolean) {
        setResult(if (success) Activity.RESULT_OK else Activity.RESULT_CANCELED)
        finish()
    }

    private fun isSafeGameName(name: String): Boolean {
        if (name.isBlank() || name.length > 255)
            return false
        return TeknoParrotSupportedGames.isSupportedFileName(name)
    }

    companion object {
        const val EXTRA_EXPECTED_FILE = "com.teknoparrot.dolphin.extra.EXPECTED_FILE"
        private const val PICK_GAME = 0xD011
        private const val TAG = "TeknoParrotImport"
    }
}
