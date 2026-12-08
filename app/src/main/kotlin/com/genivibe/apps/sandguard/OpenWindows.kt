package com.genivibe.apps.sandguard

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * One session window that is open right now.
 *
 * [taskId] is what makes it reachable: each window is its own task (the
 * activity is `documentLaunchMode="always"`), and a task can be brought back to
 * the front by name. Without that, the only way back to a window is the recents
 * list, which buries it as soon as a few other apps are used.
 */
data class OpenWindow(
    val id: String,
    val taskId: Int,
    val profileId: String,
    val profileName: String,
    val title: String,
    val url: String,
    val focusedAt: Long,
)

/**
 * The windows this process currently has open, newest-looked-at first.
 *
 * A session window is a task of its own, so nothing in the app otherwise knows
 * they exist: the notification cannot say which page it is holding open, and
 * the home screen cannot offer a way back to one. This is that shared list.
 *
 * It is deliberately process state rather than storage - a window that is gone
 * when the process dies was never really open.
 */
object OpenWindows {

    private val _windows = MutableStateFlow<List<OpenWindow>>(emptyList())

    /** Most recently looked at first, which is the order to offer them in. */
    val windows: StateFlow<List<OpenWindow>> = _windows.asStateFlow()

    /** A window has a session running: it belongs on the list. */
    fun opened(id: String, taskId: Int, profileId: String, profileName: String, url: String) {
        val current = _windows.value
        val existing = current.firstOrNull { it.id == id }
        val entry = OpenWindow(
            id = id,
            taskId = taskId,
            profileId = profileId,
            profileName = profileName,
            // A window reopened on another profile keeps the page it is showing.
            title = existing?.title.orEmpty(),
            url = existing?.url?.takeIf(String::isNotEmpty) ?: url,
            focusedAt = existing?.focusedAt ?: System.currentTimeMillis(),
        )
        _windows.value = (current.filterNot { it.id == id } + entry)
            .sortedByDescending(OpenWindow::focusedAt)
    }

    /** The page in a window changed - what it says about itself changes with it. */
    fun describing(id: String, title: String, url: String) {
        replace(id) { it.copy(title = title, url = url) }
    }

    /** This window is the one being looked at, so it is the one to offer first. */
    fun focused(id: String) {
        replace(id) { it.copy(focusedAt = System.currentTimeMillis()) }
    }

    fun closed(id: String) {
        _windows.value = _windows.value.filterNot { it.id == id }
    }

    fun find(id: String): OpenWindow? = _windows.value.firstOrNull { it.id == id }

    /** The windows browsing through [profileId] - the ones a tunnel is for. */
    fun on(profileId: String?): List<OpenWindow> =
        if (profileId == null) emptyList() else _windows.value.filter { it.profileId == profileId }

    /**
     * Brings the window's task back to the front.
     *
     * Only works from something already on screen - the app's own UI, or the
     * activity a notification tap starts - because moving a task forward is an
     * activity start, and those are refused from the background.
     */
    fun bringToFront(context: Context, id: String): Boolean {
        val target = find(id) ?: return false
        val manager = context.getSystemService(ActivityManager::class.java) ?: return false
        val tasks = runCatching { manager.appTasks }.getOrNull().orEmpty()
        val task = tasks.firstOrNull { runCatching { taskIdOf(it) }.getOrNull() == target.taskId }
            ?: return false
        return runCatching { task.moveToFront() }.isSuccess
    }

    @Suppress("DEPRECATION")
    private fun taskIdOf(task: ActivityManager.AppTask): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) task.taskInfo.taskId else task.taskInfo.id

    private fun replace(id: String, change: (OpenWindow) -> OpenWindow) {
        val current = _windows.value
        val existing = current.firstOrNull { it.id == id } ?: return
        _windows.value = (current.filterNot { it.id == id } + change(existing))
            .sortedByDescending(OpenWindow::focusedAt)
    }
}
