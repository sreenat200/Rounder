package com.rounder.app

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.media.audiofx.AudioEffect

@SuppressLint("ViewConstructor")
class SettingsPanel(context: Context, private val settings: Settings, private val actions: Actions) :
    Sheet(context, R.string.settings) {

    interface Actions {
        fun chooseServices()
        fun setLock(on: Boolean): Boolean
        fun openLimitChanged()
        fun freeMemory()
        fun fastScreenChanged()
        fun edgeLineChanged()
        fun textSizeChanged()
        fun clearCache()
        fun signOutEverywhere()
        fun openEqualizer()
    }

    override fun build() {
        actionRow(R.string.your_services, context.getString(R.string.choose_services_hint), actions::chooseServices)
        choiceRow(
            R.string.open_first, null,
            listOf<Pair<StreamApp?, String>>(null to context.getString(R.string.last_used)) + settings.services.map { it to it.label },
            settings.first,
        ) { settings.first = it }

        section(R.string.group_music)
        switchRow(R.string.background_music, R.string.background_music_hint, settings.backgroundMusic) {
            settings.backgroundMusic = it
            it
        }
        if (Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).resolveActivity(context.packageManager) != null) {
            actionRow(R.string.equalizer, context.getString(R.string.equalizer_hint), actions::openEqualizer)
        }

        section(R.string.speed)
        choiceRow(
            R.string.keep_open, R.string.keep_open_hint,
            listOf(
                Settings.AUTOMATIC to context.getString(R.string.automatic, settings.automaticKeepOpen),
                1 to context.getString(R.string.only_current), 2 to "2", 3 to "3", 5 to "5", 8 to "8",
            ),
            settings.keepOpen,
        ) {
            settings.keepOpen = it
            actions.openLimitChanged()
        }
        actionRow(R.string.free_memory, context.getString(R.string.free_memory_hint), actions::freeMemory)
        switchRow(R.string.fast_screen, R.string.fast_screen_hint, settings.fastScreen) {
            settings.fastScreen = it
            actions.fastScreenChanged()
            it
        }

        section(R.string.look)
        choiceRow(
            R.string.text_size, null,
            listOf(R.string.small to 85, R.string.normal to 100, R.string.large to 115, R.string.larger to 130)
                .map { (name, percent) -> percent to context.getString(name) },
            settings.textSize,
        ) {
            settings.textSize = it
            actions.textSizeChanged()
        }
        switchRow(R.string.edge_line, R.string.edge_line_hint, settings.edgeLine) {
            settings.edgeLine = it
            actions.edgeLineChanged()
            it
        }

        section(R.string.privacy)
        switchRow(R.string.lock_title, R.string.lock_hint, settings.lock, actions::setLock)
        actionRow(R.string.clear_cache, context.getString(R.string.clear_cache_hint), actions::clearCache)
        actionRow(R.string.sign_out, context.getString(R.string.sign_out_hint)) {
            AlertDialog.Builder(context, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.sign_out_ask)
                .setMessage(R.string.sign_out_warning)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.sign_out_yes) { _, _ -> actions.signOutEverywhere() }
                .show()
        }

        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        body.addView(text(context.getString(R.string.version, version), 14f, white(0.55f)).apply { setPadding(0, dp(28), 0, 0) })
    }
}
