package com.rounder.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/** Opens a service's own app, or its page in the Play Store if it isn't installed. */
fun openOwnApp(context: Context, app: StreamApp) {
    val name = app.ownApp ?: return
    val installed = context.packageManager.getLaunchIntentForPackage(name)
    val intent = installed ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$name"))
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        // No store and no browser either, so there is nowhere to go.
    }
}
