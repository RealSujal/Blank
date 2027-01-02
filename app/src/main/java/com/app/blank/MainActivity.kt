package com.app.blank

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.blank.catalog.pick
import com.app.blank.core.AppLocale
import com.app.blank.core.Log
import com.app.blank.core.SettingsStore
import com.app.blank.localfiles.LocalPlatform
import com.app.blank.spotify.SpotifyLoginContract
import com.app.blank.ui.shell.AppRoot
import com.app.blank.ui.shell.ShellRequests
import com.app.blank.ui.theme.BlankTheme
import com.app.blank.ui.theme.rememberArtworkAccent

/**
 * The single activity. Services live in [AppGraph] (built by [BlankApp]); this hosts the Compose UI, hands files /
 * playlists opened from other apps to [AppGraph.openUris] and asks for the notification permission (Android 13+).
 * The content is the shell ([AppRoot]); intents asking for Now Playing (media notification) or the debug screen (debug
 * builds) go through [ShellRequests]. The accent follows the playing track's cover.
 */
class MainActivity : ComponentActivity() {
    private val spotifyLogin = registerForActivityResult(SpotifyLoginContract()) { ok ->
        Log.i("app", "Spotify login ${if (ok) "completed" else "cancelled"}")
    }

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        Log.i("app", "notification permission ${if (granted) "granted" else "denied"}")
    }

    /** Settings.language below Android 13 (33+ uses the system per-app locale): see [AppLocale]. */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase, SettingsStore.current.language))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AppGraph.applyLabels(this) // the activity's (per-app) locale
        if (savedInstanceState == null) handleIntent(intent)
        requestNotificationPermission()
        setContent {
            val current by AppGraph.player.current.collectAsStateWithLifecycle()
            val accent by rememberArtworkAccent(current?.album?.images?.pick(300)?.url)
            BlankTheme(artworkAccent = accent) {
                AppRoot(spotifyLinks = spotifyLinks, onSpotifyLogin = { spotifyLogin.launch(Unit) })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /** VIEW / SEND / SEND_MULTIPLE of audio files or a playlist file; shell requests (open the player, debug screen). */
    private val spotifyLinks = kotlinx.coroutines.channels.Channel<String>(kotlinx.coroutines.channels.Channel.CONFLATED)

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.action == Intent.ACTION_VIEW && com.app.blank.playback.Muzo.callback(intent.data)) {
            intent.data = null
            return
        }
        if (intent.action == Intent.ACTION_VIEW && intent.data?.host == "open.spotify.com") {
            val url = intent.dataString.orEmpty()
            val listener = com.app.blank.links.Links.spotifyProfileId(url)
            if (listener != null) spotifyLinks.trySend("https://open.spotify.com/user/$listener")
            else if (com.app.blank.links.Links.parse(url).kind.name.startsWith("Spotify")) spotifyLinks.trySend(url)
            return
        }
        ShellRequests.handle(intent)
        when (intent.action) {
            Intent.ACTION_VIEW, Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE -> {
                val uris = LocalPlatform.urisOf(intent)
                if (uris.isNotEmpty()) AppGraph.openUris(uris, intent.type)
            }
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) return
        val perm = Manifest.permission.POST_NOTIFICATIONS
        if (ContextCompat.checkSelfPermission(this, perm) != PackageManager.PERMISSION_GRANTED) notificationPermission.launch(perm)
    }
}
