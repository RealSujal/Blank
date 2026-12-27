<p align="center">
  <img src="docs/blank.svg" width="108" alt="Blank's red starburst">
</p>

<h1 align="center">Blank</h1>

<p align="center"><strong>Lightweight music streaming for Android.</strong><br>Bring your Spotify library, local files and streaming sources into one queue.</p>

<p align="center">
  <a href="https://github.com/RealSujal/Blank/releases"><img alt="Total release downloads" src="https://img.shields.io/github/downloads/RealSujal/Blank/total?label=total%20downloads&amp;color=d82626"></a>
  <a href="https://github.com/RealSujal/Blank/releases/latest"><img alt="Latest release downloads" src="https://img.shields.io/github/downloads/RealSujal/Blank/latest/total?label=latest%20downloads&amp;color=d82626"></a>
</p>

<p align="center">
  <a href="https://github.com/RealSujal/Blank/releases">Releases</a> ·
  <a href="#audio-sources">Audio sources</a> ·
  <a href="#build-from-source">Build</a> ·
  <a href="https://github.com/RealSujal/Blank/issues">Report an issue</a>
</p>

## Start listening

1. On Android 9 or newer, download the Android APK from [Blank releases](https://github.com/RealSujal/Blank/releases). If no release is listed yet, you can [build it locally](#build-from-source).
2. Open the APK and allow installation from your browser or file manager if Android asks.
3. Connect Spotify to search its catalog and manage your library, or explore in guest mode. You can also play music stored on your phone.

Blank uses Spotify for catalog and library features. Audio from other providers doesn't count toward Spotify Wrapped.

## Features

| | What you can do |
| --- | --- |
| Library | Search tracks, albums, artists and playlists. Edit playlists, change covers and save songs to multiple lists. |
| Now Playing | Follow synced lyrics, open the queue and inspect the playing source, codec and sample rate in **Song details**. |
| Transitions | Choose **Settings → Playback → Crossfade**. Set 1–12 seconds for overlap or Off for gapless playback. Consecutive tracks from the same album stay gapless. Mixing requires normal speed and a prepared next track. |
| Autoplay | With Spotify connected and repeat off, turn on **Autoplay similar songs** under Playback. Blank asks for related tracks near the end of the queue and skips blocked songs and previously queued IDs. |
| Offline | Play local files and manage downloads where available. |
| Appearance | A dark interface with red controls, artwork colors in the player and a reduced-motion option. |

## Audio sources

A fresh install has two built-in online sources. For lossless playback, you can configure a compatible HTTPS relay under **Settings → Add-ons → Tidal**. You supply the relay and authorized access. No private addon or token ships with Blank.

| Source | When it's used |
| --- | --- |
| JioSaavn | For eligible Spotify songs on High or Lossless. Blank sends the song title and artist to the [unofficial search service](https://github.com/sumitkolhe/jiosaavn-api) at `saavn.sumit.co`. You can disable this under **Settings → Sources**. |
| YouTube | Last fallback when an earlier source fails or has no confident match. Normal quality selects YouTube directly. |

**Settings → Sources** also accepts personal HTTPS manifest links. Enabled addons run before the built-ins. If you've added Muzo, it gets priority. Treat your link like a password and only use providers you trust. They receive search terms and can see your connection. Blank reads data from manifests and does not run provider code.

Quality settings express a preference. Lossless badges depend on the stream the player can verify. Availability, recording matches and quality vary by provider and region.

## Build from source

Use Android Studio with Android SDK 37. Gradle's daemon toolchain is configured for JDK 25. From a Windows PowerShell checkout, run

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest
```

The debug build uses a separate application ID. For release signing, follow the property names in [app/build.gradle.kts](app/build.gradle.kts) and keep the keystore and `keystore.properties` private. Without signing credentials, the release build is unsigned.

## Publish an update

1. Increase both `versionName` and `versionCode` in [app/build.gradle.kts](app/build.gradle.kts). Keep the package ID and release signing key unchanged.
2. Run `.\gradlew.bat :app:assembleRelease`. Test the signed APK as an upgrade over the previous release.
3. Create a [GitHub release](https://github.com/RealSujal/Blank/releases/new) targeting the tested commit. For version 0.1.1, use tag `v0.1.1` and attach `app/build/outputs/apk/release/app-release.apk` renamed to `Blank-0.1.1-android.apk`.
4. Publish it as the latest stable release. Verify discovery on a phone running an older version under **Settings → About**.

With automatic checks enabled, Blank checks for releases when you open the app. You can also check manually in About. Starting with 0.1.4, tap **Install** to follow download progress right in the changelog. Blank verifies the APK and opens Android’s installer. Allow installation from Blank if prompted and confirm the update. Keep the existing app installed to preserve your library and settings.

## Credits

- [ShadeTube Android](https://github.com/shadesofdeath/ShadeTubeAndroid) is the foundation of this fork. Thanks to [ShadeTube desktop](https://github.com/shadesofdeath/ShadeTube) for the catalog, artwork and playback inspiration.
- [BitChord](https://github.com/kushagrasinghx/BitChord) inspired the addon experience and quality controls.
- [Auris](https://github.com/OreoMuncher45/Auris) inspired this project guide.
- [Spotishit](https://github.com/obeliskbots/spotishit) informed the separation of source choices and playback policy.

Blank is independent of the music services named here. Use only content and sources you have permission to access. When reporting issues, redact private links, tokens, cookies and personal information.
