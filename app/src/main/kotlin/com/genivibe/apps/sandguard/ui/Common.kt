package com.genivibe.apps.sandguard.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

@Composable
internal fun stringOf(id: Int, vararg args: Any): String =
    LocalContext.current.getString(id, *args)

internal fun Context.copyToClipboard(label: String, text: String) {
    getSystemService(ClipboardManager::class.java)
        .setPrimaryClip(ClipData.newPlainText(label, text))
}
