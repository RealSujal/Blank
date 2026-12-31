# Blank 0.1.11 audit

Scope covers repository-wide namespace and resource scans, build configuration, Android components, backup rules, the library, profile and playback UI, and automated tests. This is a record of known findings. A passing build cannot demonstrate that every provider, phone and account works.

| Area | Finding and action |
| --- | --- |
| Upgrade | Migrated application code, tests, stubs and build namespace to com.app.blank. Kept com.realsujal.blank as the application ID. Android uses saved class names for workers and widget receivers, so compatibility classes retain the old paths. |
| Data | Preserved the Keystore alias, previous download directory lookup and shared playlist file dialect. Historical credits and upstream links stay intact. Old log files are not migrated. |
| Backup | Default sample XML had no exclusions. Both backup formats now omit account files, settings containing device-bound add-on data, sync state, matches, caches and logs. A new device needs sign-in again. |
| Branding | The media notification had its own crescent vector. It now uses the monochrome starburst. The year-in-review footer and new log names use Blank. |
| Library | Device tracks previously offered redundant download sync. Removed the chip and disabled its sync target. Added a drawn cover, refresh and a guard against overlapping refresh taps. Failed Spotify fetches retain previous lists. |
| Creation | Replaced the name prompt with account-scoped numbering, collision checks and the existing confirmation with Open. Only successful creations advance the counter. A stale or incomplete server list can affect the starting number. |
| Playback | Added the existing match picker to the player menu. Manual source selection and quality preference are independent. Network availability, bitrate and catalog matches remain provider-dependent. |
| UI | Spaced the update cards. Active and inactive timed lyrics now use separate white opacity levels without changing layout. |
| Profiles | Search reads Spotify user hits and playlist owners. Direct username lookup and separate profile screens use the existing Spotify session. Public lists may be unavailable or incomplete. Profile editing opens Spotify. No credentials go to a new service. |
| Footprint | No new runtime library, bundled image, service or background polling job. The Local cover uses Compose drawing primitives. |

## Profile and Home review

- Profile photos and covers use available Spotify images. Missing images use placeholders. The private ranking is device listening history, separate from Spotify rankings.
- Playlist history stores the source ID and name for new plays. If the playlist is outside the library, the track artwork provides a fallback.
- Genre labels use Apple catalog metadata and require matching artist credits and normalized release titles. Missing or conflicting metadata stays hidden. Regression cases include joint credits, EP suffixes and artist mismatches.
- Automatic playback starts fallback resolution after 1.05 seconds on the default fast path. Brief buffering can now retry during the 15-second upgrade window. Android DNS settings are unchanged.

## Remaining checks and limitations

- Real account writes are excluded from playlist creation testing. Unit tests cover numbering and collisions.
- Profile data comes from Spotify web interfaces and can change. The initial public playlist request asks for 50 entries. Private lists are outside this feature.
- Restore on another phone, previously pinned widgets, in-flight background jobs, Android Auto, every OEM lock screen and large offline libraries require separate device scenarios.
- Timed lyrics depend on available cues. Matching, live bitrate, fallback timing and network recovery cannot be guaranteed by UI tests.
