package com.example.scriptmanager.ui

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import com.example.scriptmanager.R
import com.example.scriptmanager.util.ThemePreferences
import com.google.android.material.dialog.MaterialAlertDialogBuilder

object ThemeDialogHelper {

    fun show(context: Context) {
        val options = arrayOf(
            context.getString(R.string.theme_system),
            context.getString(R.string.theme_light),
            context.getString(R.string.theme_dark)
        )
        val modes = intArrayOf(
            AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
            AppCompatDelegate.MODE_NIGHT_NO,
            AppCompatDelegate.MODE_NIGHT_YES
        )
        val currentMode = ThemePreferences.getThemeMode(context)
        val checkedIndex = modes.indexOf(currentMode).takeIf { it >= 0 } ?: 0

        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.theme_dialog_title)
            .setSingleChoiceItems(options, checkedIndex) { dialog, which ->
                ThemePreferences.setThemeMode(context, modes[which])
                dialog.dismiss()
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }
}
