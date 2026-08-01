// Copyright 2026 TeknoParrot Project
// SPDX-License-Identifier: GPL-2.0-or-later

package org.dolphinemu.dolphinemu.teknoparrot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class TeknoParrotSessionControlReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val request = intent ?: return
        if (request.action == TeknoParrotSession.ACTION_QUERY_CATALOG) {
            val callback = request.getStringExtra(TeknoParrotSession.EXTRA_CALLBACK_PACKAGE)
                ?.takeIf { it == "com.teknoparrot.ui" } ?: return
            val token = request.getStringExtra(TeknoParrotSession.EXTRA_SESSION_TOKEN)
                ?.takeIf { Regex("[A-Za-z0-9_-]{32,128}").matches(it) } ?: return
            context.applicationContext.sendBroadcast(
                Intent(TeknoParrotSession.ACTION_CATALOG_STATUS)
                    .setPackage(callback)
                    .putExtra(TeknoParrotSession.EXTRA_SESSION_TOKEN, token)
                    .putStringArrayListExtra(
                        TeknoParrotSession.EXTRA_GAME_IDS,
                        TeknoParrotSession.readyGameIds(context)
                    )
            )
            return
        }
        TeknoParrotSession.handleControl(context, request)
    }
}
