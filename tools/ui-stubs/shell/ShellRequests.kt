package com.app.blank.ui.shell

import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow

// STUB of the shell's ShellRequests (used by MainActivity).
object ShellRequests {
    const val EXTRA_OPEN_NOW_PLAYING = "com.app.blank.extra.OPEN_NOW_PLAYING"
    const val EXTRA_DEBUG = "com.app.blank.extra.DEBUG"
    val openNowPlaying = MutableStateFlow(false)
    val openDebug = MutableStateFlow(false)
    fun handle(intent: Intent?) {}
}
