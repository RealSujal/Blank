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

<p align="center"><strong>9.60 MiB signed APK · Android 9+</strong><br>
<a href="https://github.com/RealSujal/Blank/releases/download/v0.1.11/Blank-0.1.11.apk">Download v0.1.11</a> · <a href="https://github.com/RealSujal/Blank/releases/tag/v0.1.11">Release notes</a></p>

## Inside Blank

<p align="center">
<a href="https://listenblank.pages.dev/screens/player.png"><img src="https://listenblank.pages.dev/screens/player.png" width="23%" alt="Blank · Now Playing"></a>
<a href="https://listenblank.pages.dev/screens/home.png"><img src="https://listenblank.pages.dev/screens/home.png" width="23%" alt="Blank · Home"></a>
<a href="https://listenblank.pages.dev/screens/search.png"><img src="https://listenblank.pages.dev/screens/search.png" width="23%" alt="Blank · Search &amp; Explore"></a>
<a href="https://listenblank.pages.dev/screens/playlist.png"><img src="https://listenblank.pages.dev/screens/playlist.png" width="23%" alt="Blank · Playlist"></a>
</p>
<p align="center">
<a href="https://listenblank.pages.dev/screens/lyrics.png"><img src="https://listenblank.pages.dev/screens/lyrics.png" width="23%" alt="Blank · Lyrics"></a>
<a href="https://listenblank.pages.dev/screens/stats.png"><img src="https://listenblank.pages.dev/screens/stats.png" width="23%" alt="Blank · Stats"></a>
<a href="https://listenblank.pages.dev/screens/artist.png"><img src="https://listenblank.pages.dev/screens/artist.png" width="23%" alt="Blank · Artist"></a>
<a href="https://listenblank.pages.dev/screens/album.png"><img src="https://listenblank.pages.dev/screens/album.png" width="23%" alt="Blank · Album"></a>
</p>

[Explore Blank](https://listenblank.pages.dev/) · [Download the latest release](https://github.com/RealSujal/Blank/releases/latest)

Browse Spotify artists, albums and playlists. Play local files or connect compatible external sources for lossless playback where available. Follow synced lyrics and review your listening stats. Tap any screenshot for a full-size preview. The Android status bar is standardized for presentation.

## v0.1.11 · Library and profile updates

- **Your Library** has a refresh button for saved music and local scans. Local has a waveform cover and no offline download button.
- **New playlist** immediately creates My Playlist #N. Open the confirmation or use the playlist menu to rename it. Numbering starts from the owned lists available to Blank and remembers successful creations on this device, separately for each account. Deleted playlists from before this update cannot be counted.
- **Search → Profiles** shows people returned by Spotify and matching playlist owners. You can also open an exact Spotify username. Tap a playlist owner to view available public playlists, followers and following. Availability depends on your Spotify session. Tap your name in **You** to open your profile. The Account card opens the same profile. Tap the pencil to change your name and photo inside Blank on this device. Choose **Use Spotify details** to reset them. Spotify account changes must be made in Spotify. Only your own screen shows your top artists and tracks from the last 30 days of Blank listening.
- **Home** opens straight into Recently played. New playlist plays remember their playlist alongside album history. Older entries retain their original album context.
- **Artist releases** load in pages of 50, newest first within each category. If Spotify interrupts a request, Blank keeps the pages received and the popular releases preview. Album headers show type, genre and year. The date, song count and running time follow the last track.
- **Genres** use the Apple iTunes Search catalog (India). Opening a release sends its title and lead artist name for a metadata lookup. Artist pages use the artist name. Matching results are cached in memory. Ambiguous or unavailable genres stay hidden.
- **+ Add to Library** checks your Spotify library before and after saving a public playlist. Album artwork uses the straight-on cover and soft shadow from Now Playing. Playlists keep the cover beside the title. Long titles scale down from 26 to 15 sp before truncating at three lines. Cover shadows scale with the artwork size.
- **Downloads** starts the audio transfer before optional artwork and lyrics. Cancel an active transfer from the track menu or dismiss queued and failed entries with ×. A 403 means the source refused the download. Resuming a partial transfer restarts at byte zero if the server returns the entire file.
- **Playback** keeps YouTube enabled as a fallback, including after restoring older settings. Automatic playback can start with Opus while Blank checks for a higher quality. The upgrade window is 15 seconds. Manual selections and provider availability still apply.
- **Now Playing** puts Change source alongside quality controls for eligible tracks. Classic lyrics show the timed line in white and dim the surrounding lines. Media notifications use Blank’s starburst.
- The app keeps its existing Android ID and signing key. Settings, saved sign-ins, caches and logs are excluded from new Android system backups. Keep your Blank sync recovery key separate. Installing over the previous release keeps local app data.

See the [audit and verification notes](docs/AUDIT-0.1.11.md).

## v0.1.9

### Optional Blank add-on sync
Open **Settings → Add-ons → Blank add-on sync → Create Blank account**. Save the generated private sign-in key in a password manager before enabling sync. This key is the entire login. Anyone who has it can restore your add-ons and there is no password reset.

Blank encrypts add-on links, labels, tiers, order and switches on-device before sending them to a Cloudflare Worker and D1 database. Spotify credentials, music and listening history are excluded. The service receives a derived access token and encrypted backup. Cloudflare processes your IP for rate limiting. Backup size is limited to 32 KiB after encoding.

Changes upload automatically while Blank runs. After reinstalling, enter the key and choose **Sign in and restore** to replace the device’s add-on list. Each installation maintains its own local copy. Changes from another device require a fresh restore. If uploads conflict, save your key before disconnecting and restoring the latest copy. Disconnect keeps the cloud copy. Delete backup removes the remote record while leaving local add-ons intact.


Search results share a continuous accent gradient with the search field and status bar. Expanded artwork uses a slightly taller edge-to-edge cover that blends into a background sampled from the lower edge of the cover. Expanded stats appear directly on that color without a black strip. The Local device playlist only shows your files. Existing download directories remain readable after the Blank rename.

JioSaavn metadata matching and manifest catalog searches have separate implementations. JioSaavn normalizes encoded punctuation and spacing and accepts a text artist credit when structured credits are absent. Song Info can distinguish empty searches, recording mismatches, missing renditions and cached misses. The external details service is unchanged.

## Start listening

1. On Android 9 or newer, download the Android APK from [Blank releases](https://github.com/RealSujal/Blank/releases).
2. Open the APK and allow installation from your browser or file manager if Android asks.
3. Connect Spotify to search its catalog and manage your library, or explore in guest mode. You can also play music stored on your phone.

Blank uses Spotify for catalog and library features. Audio from other providers doesn't count toward Spotify Wrapped.

## Features

| | What you can do |
| --- | --- |
| Library | Browse category tiles and charts, scroll for more search results, and open scanned songs from the Local playlist. Edit playlists, change covers and save songs to multiple lists. |
| Now Playing | Follow synced lyrics, open the queue and inspect the playing source, codec and sample rate in **Song Info**. |
| Transitions | Choose **Settings → Playback → Crossfade**. Set 1–12 seconds for overlap or Off for gapless playback. Consecutive tracks from the same album stay gapless. Mixing requires normal speed and a prepared next track. |
| Queue | Swipe right to add a song below Now Playing. Additional picks play in the order you added them, before the rest of the album or playlist. Swiping a recommendation in Up next moves it out of Autoplay. |
| Autoplay | With Spotify connected and repeat off, turn on **Autoplay similar songs** under Playback. Blank asks for related tracks near the end of the queue and skips blocked songs and previously queued IDs. |
| Offline | Play local files and manage downloads where available. |
| Appearance | Choose light, dark or system mode. Artwork accents adapt to the background. Reduced motion is available. |

## Browse and share

Open Search while signed in to browse genres, moods, podcasts and charts without bringing up the keyboard. Tap the search field to type or revisit recent searches. Category shelves use catalog results and can differ from Spotify’s editorial collections. Release labels use available metadata and explicit title markers.

Blank accepts standard open.spotify.com profile, track, artist, album and playlist links. Shared profile links open the listener page directly and ignore tracking parameters. If links still open elsewhere, go to **Android Settings → Apps → Blank → Open by default** and select the supported address where available. You can also paste a link in Search. Spotify tracks share their original Spotify URL even when another provider supplies audio.

## Check what’s playing

Turn on **You → Settings → Miscellaneous → Stats for nerds** to see the active codec, sample rate, bitrate and channel layout on the artwork. FLAC can also show bit depth. When the decoder omits bitrate, Blank can estimate the average from file size and duration. These are source details. Android or Bluetooth may change what reaches your headphones.

**Miscellaneous → Blocked** lets you review hidden artists and tracks.

## Audio sources

JioSaavn and YouTube are available on a fresh install. Open **Settings → Add-ons** to connect Muzo. Blank requires an HTTPS manifest that supports search and streaming. No account credentials ship with the app.

| Source | When it's used |
| --- | --- |
| Muzo | Connect in your browser and check daily credit usage in Add-ons. Blank requests lossless playback for the current song and avoids speculative Muzo searches. |
| JioSaavn | For eligible Spotify songs on High or Lossless, Blank searches JioSaavn directly using title and artist. It checks the recording, duration and 320 kbps availability, then sends up to three matching IDs to [saavn.sumit.co](https://github.com/sumitkolhe/jiosaavn-api) in one request for playback links. Audio comes from the Saavn CDN. The 320 kbps flag describes catalog availability. Blank can also use 160 kbps. The details service can rate-limit requests or return no usable match, in which case Blank can fall back to YouTube if enabled. Check the source in **Song Info** and enable **Settings → Miscellaneous → Stats for nerds** to see the codec and bitrate when available. |
| YouTube | Last fallback when an earlier source fails or has no confident match. Normal quality selects YouTube directly. |

**Settings → Add-ons** also accepts personal HTTPS manifest links. Drag sources to change their priority. Treat your link like a password and only use providers you trust. They receive search terms and can see your connection. Blank reads data from manifests and does not run provider code.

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
3. Create a [GitHub release](https://github.com/RealSujal/Blank/releases/new) targeting the tested commit. Use a tag matching the version, such as `v0.1.7`. Attach the tested signed APK as `Blank-0.1.7.apk` using the corresponding version. Include detailed changes, setup steps, known limitations, test coverage and the APK SHA-256 in the release notes.
4. Publish it as the latest stable release. Verify discovery on a phone running an older version under **Settings → About**.

With automatic checks enabled, Blank checks for releases when you open the app. You can also check manually in About. Starting with 0.1.4, tap **Install** to follow download progress right in the changelog. Blank verifies the APK and opens Android’s installer. Allow installation from Blank if prompted and confirm the update. Keep the existing app installed to preserve your library and settings.

## Credits

- [ShadeTube Android](https://github.com/shadesofdeath/ShadeTubeAndroid) is the foundation of this fork. Thanks to [ShadeTube desktop](https://github.com/shadesofdeath/ShadeTube) for the catalog, artwork and playback inspiration.
- [BitChord](https://github.com/TeamBitChord/BitChord) inspired the addon experience and quality controls.
- [Auris](https://github.com/OreoMuncher45/Auris) inspired this project guide.
- [Spotishit](https://github.com/obeliskbots/spotishit) informed the separation of source choices and playback policy.

Blank is independent of the music services named here. Use only content and sources you have permission to access. When reporting issues, redact private links, tokens, cookies and personal information.

## v0.1.10 · Lyrics and story cards

Open Lyrics from Now Playing. Tap a timed line to seek. Scroll toward later lines to fade the player down and scroll back to bring it up. The player includes the same seek bar, playback controls, device picker and queue shortcut as Now Playing. Use the header menu for timing adjustments. Under **Settings → Miscellaneous → Lyrics sources**, manage LRCLIB, BetterLyrics and Spotify. Optionally enable [Lastwave Lyrics](https://clashgram.org/) as a fallback when the other sources have no synced lyrics. This sends the track title, artist and duration to Lastwave. The Classic reader and Now Playing preview use the same result and offset.

For Spotify tracks, use Share lyrics in the header menu or the share icon in reading view to select up to four lines within 220 characters, then preview, save or share the image. For artwork alone, choose **Share → Instagram Stories** in the player menu. Blank passes the track URL with the image and copies it for Stories. Paste the copied URL into Instagram’s Link sticker to make it tappable.

The Classic reader draws timed lines directly. Story cards use [Inter](app/src/main/assets/Inter-OFL.txt).
Lyrics use the same 28 sp bold text and equal side margins in reading and selection views. Highlighting changes the color without enlarging or rewrapping the active line.

## Licensing and credits

This product includes software developed by shadesofdeath. See [third-party notices](NOTICE.md) for the desktop license and the scope of the Android attribution. No repository-wide license is granted here.
