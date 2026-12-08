package com.genivibe.apps.sandguard.data

import android.app.ActivityManager
import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * What the app was doing when it stopped, kept where a death cannot erase it.
 *
 * A crash reporter only sees deaths that go through an exception. The way this
 * app actually disappears probably does not: Android kills the WebView's
 * renderer process to reclaim memory, and until that is handled the framework
 * kills the whole app with no exception at all. The same is true of the system
 * killing the app itself under pressure, and of a panic inside the Go tunnel.
 * None of those reach a reporter, and all of them look identical to the person
 * holding the phone - the app is simply gone.
 *
 * So this writes a note before the interesting part and deletes it after. A
 * note still there at the next start means the last run did not finish, and
 * what it says is the only account of why.
 *
 * It is deliberately small and local. The session log already holds the
 * hostnames a session visited and stays on the device; what goes *off* the
 * device is decided in one place, by [CrashReports].
 */
object Crashes {

    private const val FILE = "last-run.json"

    /** What the app was doing, updated as it goes. */
    fun mark(context: Context, doing: String, windows: Int = 0) {
        val memory = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(memory)
        runCatching {
            file(context).writeText(
                JSONObject()
                    .put("doing", doing)
                    .put("at", System.currentTimeMillis())
                    .put("windows", windows)
                    // The numbers that say whether this was memory pressure,
                    // which is the answer a silent death usually has.
                    .put("availableMegabytes", memory.availMem / 1_048_576)
                    .put("lowMemory", memory.lowMemory)
                    .put("heapUsedMegabytes", usedHeapMegabytes())
                    .toString(),
            )
        }
    }

    /** The app is ending on purpose; there is nothing to explain. */
    fun endedCleanly(context: Context) {
        runCatching { file(context).delete() }
    }

    /**
     * What the last run was doing when it stopped, or null if it ended
     * cleanly. Reading it clears it: a death is reported once.
     */
    fun lastDeath(context: Context): Death? {
        val stored = runCatching { file(context).takeIf(File::exists)?.readText() }.getOrNull()
            ?: return null
        runCatching { file(context).delete() }
        val json = runCatching { JSONObject(stored) }.getOrNull() ?: return null
        return Death(
            doing = json.optString("doing"),
            at = json.optLong("at"),
            windows = json.optInt("windows"),
            availableMegabytes = json.optLong("availableMegabytes"),
            lowMemory = json.optBoolean("lowMemory"),
            heapUsedMegabytes = json.optLong("heapUsedMegabytes"),
        )
    }

    /**
     * A renderer going is worth writing down even though the app survives it:
     * the next one may not, and the pair together says it is not a one-off.
     */
    fun pageRendererGone(context: Context, why: String) {
        mark(context, "a page was open and $why")
    }

    private fun usedHeapMegabytes(): Long {
        val runtime = Runtime.getRuntime()
        return (runtime.totalMemory() - runtime.freeMemory()) / 1_048_576
    }

    private fun file(context: Context) = File(context.filesDir, FILE)

    /** The account of a run that did not end on purpose. */
    data class Death(
        val doing: String,
        val at: Long,
        val windows: Int,
        val availableMegabytes: Long,
        val lowMemory: Boolean,
        val heapUsedMegabytes: Long,
    ) {
        /**
         * Whether this reads as the system reclaiming memory.
         *
         * Not proof - nothing here is - but it is the difference between "look
         * for a bug" and "the phone was out of memory", and it is the question
         * anybody looking at this asks first.
         */
        val looksLikeMemory: Boolean
            get() = lowMemory || availableMegabytes < LOW_MEMORY_MEGABYTES

        /** One line, with no hostname in it, safe to send anywhere. */
        fun summary(): String = buildString {
            append(doing)
            append(" · ")
            append(if (looksLikeMemory) "memory was short" else "memory looked fine")
            append(" (")
            append(availableMegabytes)
            append(" MB free, heap ")
            append(heapUsedMegabytes)
            append(" MB, ")
            append(windows)
            append(" windows)")
        }

        private companion object {
            const val LOW_MEMORY_MEGABYTES = 200
        }
    }
}

