package com.genivibe.apps.sandguard.data

import com.genivibe.apps.sandguard.core.SessionRules

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The last few hundred log lines, kept in memory so they can be read on the
 * phone itself.
 *
 * Everything here also goes to logcat, but a person debugging a tunnel on a
 * train has no adb - and "it loaded and then died" is only diagnosable from the
 * counters either side of the moment it died.
 */
class SessionLog {

    private val timestamp = SimpleDateFormat("HH:mm:ss", Locale.US)
    private val lock = Any()
    private val lines = ArrayDeque<String>()

    private val _entries = MutableStateFlow<List<String>>(emptyList())
    val entries: StateFlow<List<String>> = _entries.asStateFlow()

    fun add(message: String) {
        Log.i(TAG, message)
        synchronized(lock) {
            lines.addLast("${timestamp.format(Date())}  $message")
            while (lines.size > CAPACITY) lines.removeFirst()
            _entries.value = lines.toList()
        }
    }

    fun clear() = synchronized(lock) {
        lines.clear()
        _entries.value = emptyList()
    }

    /** One blob, ready to paste into a bug report. */
    fun asText(): String = _entries.value.joinToString("\n")

    private companion object {
        const val TAG = "sandguard"
        const val CAPACITY = SessionRules.LOG_CAPACITY
    }
}
