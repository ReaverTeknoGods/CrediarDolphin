// Copyright 2026 TeknoParrot Project
// SPDX-License-Identifier: GPL-2.0-or-later

package org.dolphinemu.dolphinemu.teknoparrot

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider

/** SAF-based selector which persists read access without copying a selected game image. */
class TeknoParrotGameImportActivity : AppCompatActivity() {
    private var expectedName = ""
    private lateinit var status: TextView
    private lateinit var choose: Button
    private var pickerPending = false

    // Keep a single permission update across activity recreation. A fresh process
    // has no worker, so it must still offer the user a way to choose again.
    class LinkState : ViewModel() {
        var started = false
        val result = MutableLiveData<Boolean>()
    }

    private val link by lazy { ViewModelProvider(this)[LinkState::class.java] }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        expectedName = intent.getStringExtra(EXTRA_EXPECTED_FILE)?.trim().orEmpty()
        if (!isSafeGameName(expectedName)) {
            finishWith(false)
            return
        }
        pickerPending = savedInstanceState?.getBoolean(PICKER_PENDING) == true
        link.result.observe(this) { finishWith(it) }
        if (link.started) {
            showProgress()
            return
        }

        status = TextView(this).apply { text = "Choose $expectedName" }
        choose = Button(this).apply {
            text = "Choose game file"
            setOnClickListener { openPicker() }
        }
        val cancel = Button(this).apply {
            setText(android.R.string.cancel)
            setOnClickListener { finishWith(false) }
        }
        // If Files disappears without a result, leave a way back on screen.
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 48, 32, 48)
            addView(status)
            addView(choose)
            addView(cancel)
        }
        setContentView(ScrollView(this).apply { addView(content) })
        if (savedInstanceState == null) openPicker()
    }

    private fun openPicker() {
        choose.isEnabled = false
        pickerPending = true
        try {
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
        } catch (error: RuntimeException) {
            pickerPending = false
            choose.isEnabled = true
            status.text = "Cannot open the file picker. Check that the system Files app is enabled, then try again."
            Log.w(TAG, "Unable to open the document picker", error)
        }
    }

    override fun onResume() {
        super.onResume()
        if (!link.started && ::choose.isInitialized) choose.isEnabled = true
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(PICKER_PENDING, pickerPending)
        super.onSaveInstanceState(outState)
    }

    private fun showProgress() {
        setContentView(TextView(this).apply {
            gravity = Gravity.CENTER
            text = "Checking $expectedName…"
        })
    }

    @Deprecated("Android still dispatches the SAF result through this callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        // A failed launch can also deliver a synthetic cancellation.
        if (requestCode != PICK_GAME || !pickerPending || link.started)
            return
        pickerPending = false
        val source = data?.data
        if (resultCode != Activity.RESULT_OK || source == null) {
            finishWith(false)
            return
        }
        link.started = true
        showProgress()
        val result = link.result
        val context = applicationContext
        val name = expectedName
        val flags = data.flags
        Thread {
            val linked = runCatching {
                TeknoParrotGameStorage.persist(context, name, source, flags)
            }.onFailure { error ->
                Log.e(TAG, "Failed to retain access to $name", error)
            }.getOrDefault(false)
            result.postValue(linked)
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
        private const val PICKER_PENDING = "pickerPending"
        private const val PICK_GAME = 0xD011
        private const val TAG = "TeknoParrotImport"
    }
}
