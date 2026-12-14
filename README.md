# FreeMusicPlayer

A free Android music and podcast player that only plays **legal, free sources**. No ads, no subscriptions,
no payment details, and no services that need a credit card.

* Kotlin, Jetpack Compose (Material 3), dark theme by default
* Media3 (ExoPlayer + MediaSessionService), Room, WorkManager, Retrofit/OkHttp, Coil 3
* Firebase **Spark (free) plan only**: Authentication (email + Google), Cloud Firestore, Cloud Messaging
* Min SDK 26, target/compile SDK 37 (Android 17)

**👉 New here? Follow [docs/SETUP_GUIDE.md](docs/SETUP_GUIDE.md) step by step.**

---

## Content sources

Search merges results from every source into one list. Each item has a small label showing where it came from.

| Source | What it is | Rough size | Key needed? | Download offline? |
|---|---|---|---|---|
| **Jamendo** | Independent music under Creative Commons licences | ~600,000 tracks | Free `client_id` | Yes, when the artist allows it (`audiodownload_allowed`) |
| **Audius** | Music uploaded by the artists themselves | Millions of tracks | Free API key (optional, recommended) | Only tracks the artist marked downloadable. Others stream and are cached |
| **Internet Archive** | Live Music Archive (concerts by bands that allow taping), netlabels, and Creative Commons / public-domain audio | Hundreds of thousands of albums and concerts, most with many tracks each | None | Yes |
| **ccMixter** *(extra source added)* | Creative Commons remixes, a cappellas and instrumentals | ~50,000 tracks | None | Yes |
| **Radio Browser** *(extra source added)* | Public internet radio stations, live | ~50,000 stations | None | No (live streams) |
| **Podcast Index** | Open podcast directory | 4+ million podcasts | Free key + secret | Yes (episodes come from each show's own RSS feed) |
| **Apple iTunes Search API** | Used only to find podcast RSS feeds | ~2.5+ million podcasts | None | Yes (via RSS) |
| **Any RSS feed** | Paste a podcast's RSS URL | — | None | Yes |
| **Your phone** | Audio files already on the phone (MediaStore) | Whatever you have | None (asks for permission) | Already local |
| **Download from link** | A **direct** audio file URL (server must send `audio/*`) | — | None | Yes |

Catalog sizes are rough public figures and change over time.

**Sources I looked at but didn't add:**
- **Free Music Archive**: its public API has been shut down.
- **SoundCloud**: closed to new API apps, and its terms forbid this use.
- **Bandcamp, Musopen**: no public API.
- **Openverse**: mostly duplicates Jamendo, plus sound effects, with tight anonymous limits.
- **Freesound**: mostly sound effects, and full-quality downloads need OAuth.

**Not possible, and deliberately not supported:** mainstream major-label music. It isn't free to stream
legally anywhere without a paid licence. There's no YouTube or Spotify audio, no ripping, no converters
and no DRM bypass. The "download from link" feature rejects streaming-site links and anything not
served as `audio/*`.

## Features

* One search and browse experience across all sources. If one source fails, the others keep working.
* Tap anything to play it right away. Unlimited skips, and a seek bar to jump to any second.
* Podcasts: 15 s back / 30 s forward, speed 0.5×–3×, resume where you stopped, new-episode list.
* Queue: play next, add to queue, drag to reorder, remove, clear, shuffle, repeat off/all/one.
* Background playback with a media notification, lock-screen controls, and Bluetooth/headset buttons.
* Library: your own playlists (mix any source and local files), Liked songs, podcast subscriptions,
  recently played, downloads (with progress and delete), and music on the phone.
* Offline downloads of songs, albums, playlists and episodes through WorkManager. They continue in the background.
* Optional sign-in (email/password with reset, or Google). Syncs playlists, likes, subscriptions and
  podcast positions through Firestore. Works fully without an account.
* In-app updates from GitHub Releases or the `updates/` folder of this repo (`latest.json` + APK): checks at launch plus a "Check for updates" button, shows what's new, downloads the APK and opens the installer.
* Notifications: FCM announcements, plus local notifications for app updates, new episodes, finished downloads and new songs from followed artists, each with its own switch in Settings.
* Discovery without any AI service: "Made for you" mixes from what you play, radio from any song, artist pages with Follow,
  new releases, genre and mood browsing, classical public-domain recordings.
* "Ask about music" chat (Gemini, with Google Search grounding when the free quota allows; on-device Gemini Nano
  for text when there is no key) and sing/hum-to-identify (a short microphone recording sent to Gemini).
* AI playlists: on-device Gemini Nano (ML Kit GenAI) on supported phones, otherwise the user's own free Gemini API key.
  The AI only plans genres and search terms; songs always come from the free sources above.
* Import playlists from a Spotify share link (song names read from Spotify's public embed page; against
  Spotify's terms of use, enabled at the owner's request), Spotify's "Download your data" export (ZIP/JSON),
  a CSV, or a pasted "Artist - Song" list, matched against the free catalogs. No Spotify API and no Spotify audio.
* Sleep timer (minutes or end of song, with fade-out), system equalizer with presets, home-screen widget,
  Android Auto browsing (Recent, Liked, Playlists, Made for you, Downloads, Podcasts) and voice search,
  resume after restart, auto-download of new podcast episodes.

## Project layout

```
app/src/main/java/com/freemusicplayer/app/
  data/remote/     Jamendo, Audius, Internet Archive, ccMixter, Radio Browser, Podcast Index, iTunes, RSS
  data/local/      Room database, MediaStore scanner
  data/            CatalogRepository (merged search), LibraryRepository, Settings
  playback/        PlaybackService (Media3) + PlayerConnection (queue control)
  download/        WorkManager downloads + "download from link"
  sync/            Firebase Auth + Firestore sync (optional)
  update/          GitHub Releases updater
  notify/          Notification channels, periodic checks, FCM service
  ui/              Compose screens
```

## Build

```bash
./gradlew assembleRelease
```

The APK is written to `app/build/outputs/apk/release/app-release.apk`. API keys and signing details
come from `local.properties` (see `local.properties.example`), which is never committed.
