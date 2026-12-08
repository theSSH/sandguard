package com.genivibe.apps.sandguard.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.genivibe.apps.sandguard.OpenWindows

/**
 * The door the session notification opens: it puts a window back on screen and
 * gets out of the way.
 *
 * A notification can only start an activity, and a session window cannot be the
 * one it starts - the window activity opens a *new* document every time it is
 * launched, which would leave a second empty window rather than returning to
 * the one already holding the page. So the tap lands here, this moves the right
 * task to the front, and this finishes without ever drawing anything.
 */
class WindowSwitchActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val window = intent.getStringExtra(EXTRA_WINDOW)
        val moved = window != null && OpenWindows.bringToFront(this, window)
        // The window is gone (closed, or the process was restarted): the app
        // itself is the next best answer, and it lists whatever is still open.
        if (!moved) {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    companion object {
        private const val EXTRA_WINDOW = "window"

        fun intent(context: Context, window: String?): Intent =
            Intent(context, WindowSwitchActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(EXTRA_WINDOW, window)
    }
}
