# Hand-off notes

Running log between milestones. Newest entries at the bottom.

## Milestone 1 — Gradle scaffold + `:core` API client

### Layout
- `settings.gradle.kts`: `:core`, `:ui-common`, `:tv`, `:mobile`. Versions in `gradle/libs.versions.toml`
  (AGP 8.7.3, Kotlin 2.1.0 + compose plugin, Compose BOM 2024.12.01, tv-material 1.0.0, media3 1.5.1,
  OkHttp 4.12, kotlinx-serialization 1.7.3, coroutines 1.9.0, Coil 2.7.0, navigation 2.8.5, lifecycle 2.8.7,
  DataStore 1.1.1). Wrapper: Gradle 8.14.3. Java/Kotlin target 17 (no `jvmToolchain`, the container has JDK 21 only).
- minSdk 26 for all Android modules (adaptive icons only, no legacy PNG launcher icons), compile/target 35
  (36 since "Google Play preparation").
- CI: `.github/workflows/ci.yml` runs `./gradlew :core:test assembleDebug` on JDK 17 (extended since; see
  "Release engineering + screenshots").
- `local.properties` (`sdk.dir=/opt/android-sdk`) is gitignored; create it in fresh clones.

### `:core` (pure Kotlin/JVM, package `app.antresol.core`)
- `api/AntresolClient` — suspend functions for the whole native API: health, setup, profiles,
  auth/token (`signIn`), me, logout, devices, media-key; home, items, item, search, library status;
  progress get/put, watched, watchlist; play, HLS keepalive/stop, subtitle VTT download; music home,
  albums, album, artists, artist, songs, track, genres, shuffle, lyrics (404 → null), plays, star/unstar,
  playlists CRUD; books home/list/detail; comic pages. Errors → `ApiException(status, message, code, retryAfterSec)`.
  A 401 on an authenticated call invokes `onUnauthorized` (not for a wrong password at sign-in).
- `api/AntresolHeadersInterceptor` adds Bearer + `Accept-Language` and strips `Origin`, **only for the
  configured server origin**, and skips Bearer when the URL carries `mk` (so HLS gives the VOD playlist).
  `client.httpClient` already has it — share it with Coil and ExoPlayer's `OkHttpDataSource`.
- `api/MediaUrls` (`client.urls`): image/stream/download/playback(HLS+mk)/track/audio/comic page/zip URLs,
  and `normalizeBaseUrl` (bare host → `http://host:8420`). `api/MediaKeyCache` (`client.mediaKeys.get()`)
  refreshes the 12 h key when < 1 h is left.
- `model/*` — kotlinx.serialization models; lenient `AntresolClient.json` (ignoreUnknownKeys,
  coerceInputValues, explicitNulls=false). Card-shaped detail types implement `CardFields` (`toCard()`).
- `session/` — `SessionStore` interface (device id + `SessionState`: server URL, active session, one saved
  token per (serverId, userId) for instant profile switching), `InMemorySessionStore`, `DeviceIds`.
- `playback/PlaybackReporter` — progress every 10 s when moved ≥ 0.5 s (audiobook preset 1 s), HLS keepalive
  every 20 s, `flush()` on pause/background, `stop()` = final write + `DELETE /api/hls`; keepalive 404 →
  `onSessionLost`. Takes a `CoroutineScope` (use Main for ExoPlayer) and a `PlaybackApi` (`client.playbackApi()`).
- `playback/Timelines.kt` — `StreamTimeline` (HLS startSec offset, when a seek needs a new session,
  subtitle offset), `AudiobookTimeline` (whole-book ↔ part/offset), `Resume` rules, `ScrobbleTracker`.
- `PlaybackCaps.EXOPLAYER_BASELINE` (h264/hevc; aac/mp3/ac3/eac3/opus/flac; mp4/mkv/webm). Apps should
  refine it from `MediaCodecList` (AV1/VP9, audio passthrough) — not done yet.

### Tests
- `./gradlew :core:test` — 43 unit tests: every `api-samples/*.json` decodes (a new sample without a
  registered decoder fails the test), request shapes via MockWebServer, URL building, reporter timing
  with virtual time, timelines, session state.
- Integration: `ANTRESOL_TEST_SERVER=1 ./gradlew :core:test` (or a base URL instead of `1`;
  `ANTRESOL_TEST_PASSWORD` defaults to `admin123`). 6 read-only tests against the live server, all
  passing on 0.3.0: sign-in admin + kid, me/devices/media key, every movie/series/season/episode detail,
  images with Bearer, direct play (206 with mk) and HLS (playlist via mk, keepalive, VTT, stop), music
  endpoints + track stream, books/audiobooks (audio stream) /comics (pages + page image). The test device
  id is fixed (`antresol-android-core-tests`) and logs out at the end, so no tokens pile up.
  Wrong-password sign-in is intentionally not hit live (failed logins throttle the whole IP).

### `:ui-common` (Android library, package `app.antresol.ui`)
- `theme/` — `AntresolColors`, `AntresolGradients` (grad-1..8 avatars at 145°, brand 160°, CSS-angle
  linear gradients, placeholder/hero fades), `AntresolTypography.phone/.tv`, `AntresolShapes`
  (12/10/12/20/pill/6), `AntresolMotion` (focus 1.07, card 1.04, ease-out curve, durations, aspect ratios),
  `AntresolTheme` (Material3 dark scheme + `Antresol.typography`).
- `components/` — `ProfileAvatar`, `ArtworkImage`/`PosterImage` (title-on-gradient fallback, progress bar),
  `Badge`/`BadgeRow`, `BrandSplash`, `LogoMark`.
- `image/AntresolImageLoader` — Coil `ImageLoader` with the Bearer interceptor, 256 MB disk cache.
- `format/` — `Durations` (clock, localized spoken, remaining), `Badges` (classify/order), `TrackLabels`.
- `data/DataStoreSessionStore` — DataStore-backed `SessionStore` (lives here because it is the only shared
  Android module).
- Strings: `values/strings.xml` + `values-ru/strings.xml` (nav, sign-in, actions, sorts, kinds, detail,
  states, durations). Add new shared UI strings here in both languages.
- Font: SF Pro is not licensed for Android; the system sans is used with SF-like weights/tracking.

### `:tv` / `:mobile`
- `MainActivity` shows `BrandSplash` (the design's launch splash) inside the theme; real navigation is
  the next milestone. TV: leanback + phone launcher intents, `tv_banner` 320×180 (xhdpi),
  `touchscreen`/`leanback` not required, cleartext allowed (LAN http servers). `AntresolTvTheme`
  wraps the shared theme with tv-material3 colours.
- Icons: adaptive icons — gradient vector background + `ic_launcher_foreground` PNGs (mdpi..xxxhdpi)
  rendered from `docs/design-ref/logo-mark.svg` with Playwright; `ui-common` `drawable-nodpi/logo_mark.png`.

### Build environment notes
- Maven Central answered 429 (rate limiting) in this container. Locally I built with an init script that
  prefers Google's mirror: `./gradlew -I <init> ...` with
  `beforeSettings { val m = "https://maven-central.storage-download.googleapis.com/maven2/"; pluginManagement.repositories { maven(m) }; dependencyResolutionManagement.repositories { maven(m) } }`.
  The repo itself uses plain `google()` + `mavenCentral()`.

### Known gaps
- No screens yet beyond the splash (server entry, profile picker, home, detail, player are milestone 2+).
- `PlaybackCaps` device probing (MediaCodecList / passthrough) not implemented.
- SSE (`/api/events`) and admin endpoints (settings, users, scan trigger, app passwords) are not wrapped;
  `libraryStatus()` is. Not needed by the TV/phone clients so far.
- `:ui-common` has no unit tests (formatters use Android resources).

## TV milestone 1 — onboarding, profiles, shell, home

### `:core`
- `session/SessionManager` (shared with `:mobile`): owns the `AntresolClient` and an `AuthState` flow
  (`Starting` → `NoServer` → `ChooseProfile` → `SignedIn`). `restore()` re-uses the stored token (validated
  with `/api/me`; offline keeps the stored session), `connect(address)` validates `/api/health` + `/api/setup`
  (`NotAntresolServerException`, `ServerNeedsSetupException`), `resume(profile)` / `signIn(profile, password)`,
  `switchProfile()`, `signOut()` (best-effort `/api/logout`), `changeServer()`. A 401 for the active token
  forgets it and returns to `ChooseProfile(notice = SessionExpired)`.
- `SessionState` gained `serverId`, `connected()`, `disconnected()`. 9 new unit tests (`SessionManagerTest`).
- Decision: saved tokens are re-used only for **passwordless** profiles; switching into a password profile always
  asks for the password (a shared TV must not let a kid hop into the admin profile). The active session still
  survives app restarts.

### `:ui-common`
- `AntresolTypography.tv` re-scaled for the 960×540 dp TV canvas (about half the web's 1920 px sizes).
- `components/AntresolIcons` (24-grid line icons: search, info, chevron, lock, server, sign-out, profile, play).
- `image/ArtworkTint` + `rememberArtworkTint(url, fallback)`: vivid, readable tint from artwork (hero glow).
- New EN/RU strings: server/onboarding errors, password, account, home empty, search sections, detail rows.

### `:tv` (namespace `app.antresol.tv`; since 2026-11-14 the Play package is `app.antresol.mobile`, see Store metadata)
- `AntresolTvApp` builds the `SessionManager` (DataStore store, device name `Android TV (<Build.MODEL>)`,
  `Accept-Language` from the system locale) and is Coil's `ImageLoaderFactory` (Bearer images).
- `ui/root/AntresolTvRoot`: crossfades splash → `ServerScreen` → `ProfilesScreen` (avatars, lock icon,
  password step, "Change Server") → `MainShell` (keyed per profile, so a switch resets navigation).
- `ui/shell`: type-safe navigation-compose routes (`Routes.kt`), `TopNav` (brand, centred glass pill: search icon,
  Home, Movies, TV Shows, Music, Books; avatar → `AccountScreen`). Tabs switch on OK with save/restore state.
  Entering the pill from the content lands on the current tab. The nav fades out while content is scrolled
  and returns when focused. Detail pages hide it.
- `ui/home`: hero (backdrop + artwork-tinted glow, eyebrow "NEW IN LIBRARY · MOVIE", huge title, year/badges,
  white Play/Resume + glass Details pills, rotation every 10 s while the hero is focused, dots), Continue
  Watching as 16:9 wide cards with progress, every non-empty `/api/home` shelf (albums square, others 2:3).
  When the server sends no hero, the first video card of Continue/Recent/Watchlist is used.
- Focus: initial focus on hero Play; `FocusMemory` (rememberSaveable keys) restores the focused card after Back;
  rows use `focusRestorer` (up/down returns to the row's last card) and `trapHorizontalFocus()` (Left/Right at a
  row end stays in the row); `VerticalShelfScrolling`/`HorizontalRowScrolling` keep the focused card inside a
  comfortable zone (captions stay visible). Back deep in Home returns to the hero first. Screens never steal
  focus from the nav (switching tabs keeps focus on the pill).
- Also usable already: Movies / TV Shows grids (sort pills, paging), Music / Books shelf pages, Search
  (debounced, sections; songs open their album), a basic detail page for every card kind (backdrop/artwork,
  meta, overview, seasons → episode rows, artist albums, comic volumes), Account (switch profile, sign out,
  change server).
- Tests: `HomeContentTest` (JVM). `TvLiveUiTest` (Robolectric, NATIVE graphics) drives the real UI against the
  live server with D-pad key events — server entry (error + success), profile picker, password, Play focused,
  shelves, detail, Back focus restore, row focus restore, nav entry on the current tab, Movies, Music — and writes
  screenshots to `tv/build/screenshots/`. Run: `ANTRESOL_TEST_SERVER=1 ./gradlew :tv:testDebugUnitTest`
  (excluded otherwise). Robolectric's `android-all-instrumented` runtime now comes through Gradle (see "CI flakes", last section).
- CI now runs `:core:test :tv:testDebugUnitTest assembleDebug`. `:tv:assembleRelease` (R8) also builds.

### Known gaps (for TV milestones 2–3)
- **No player yet**: hero Play/Resume and Continue Watching cards open the detail page. Milestone 2 should route
  `onPlay` in `MainShell` to the player.
- Detail page is basic (no Play/watchlist/watched actions, no track lists, no cast, no audio/subtitle pickers).
- Tokens are stored in app-private DataStore, not encrypted with the Keystore (nice-to-have).
- No on-device run was possible (no emulator/KVM here); behaviour was verified with Robolectric only.
- Account page is minimal; settings (language override, quality, devices) belong to milestone 3.

## Mobile milestone 1 — onboarding, shell, home, browse, detail, search

### `:mobile` (package `app.antresol.mobile`, Compose Material 3, dark only, edge to edge)
- `AntresolMobileApp` builds the shared `SessionManager` (DataStore store, device name = phone model such as
  "Google Pixel 8", `Accept-Language` from the system locale) and is Coil's `ImageLoaderFactory` (Bearer images).
- `ui/root/AntresolMobileRoot`: crossfades splash → `ServerScreen` (address, Connect, specific errors for
  unreachable / not Antresol / needs setup) → `ProfilesScreen` (avatars with lock badge, password step with
  show/hide, "wrong password" on 401, session-expired notice, Change Server) → `MainShell` (keyed per profile).
- `ui/shell`: type-safe navigation-compose routes (`Routes.kt`). Floating glass `BottomBar` like phone_*.png:
  pill with Home, Movies, TV Shows, Music, Books plus a round Search button. Each tab keeps its back stack
  (save/restore state); re-tapping the current tab pops to its root. The tab header (logo + "Antresol",
  avatar) scrolls with the content; the avatar opens `AccountSheet` (switch profile, change server, sign out).
  `LocalBottomBarPadding` tells scrolling content how much room the bar needs.
- Home: hero pager (artwork-tinted glow, eyebrow, huge title, white Play + glass Details; rotates every 8 s,
  centred on phones, left-aligned on tablets) and every `/api/home` shelf (Continue Watching as 16:9 tiles).
  Shelf chevrons open the matching library grid, or the shelf's own cards (`GridSource.forShelf`).
- Grids (`browse/CardGridScreen` + `GridSource`): Movies / TV Shows tabs and pushed pages (All Albums, genre
  albums, Artists, Playlists, All Books, Audiobooks, Manga & Comics, shelf "see all"), adaptive columns
  (3 across a phone, 5–7 on tablets), segmented sort pills (New / A–Z / By Year / By Artist / By Author), paging.
- Music page: links, genre chips, music shelves. Books page: links + books shelves.
- Detail: `VideoDetailScreen` (movie/series/season/episode): tinted backdrop header, meta and badges,
  Watchlist and Watched toggles (optimistic, undone with a snackbar on failure), overview, Up Next, season pills,
  episode rows with their own watched toggle, "Mark Season as Watched", file/audio/subtitle info, cast.
  Movie/episode watched state comes from `/api/progress/{id}.finished`. `MediaDetailScreen` covers albums,
  artists, playlists, books, audiobooks and comics (track list, chapters, volumes, artist albums, Want to Read).
- Search: debounced `/api/search`, filter pills (All / Movies / TV Shows / Music / Books regroup the last answer),
  results as shelves, songs as rows that open their album; with an empty query the coloured Browse tiles.
- Strings: mobile-only strings in `mobile/src/main/res/values{,-ru}`; shared ones from `:ui-common`.
  `LoadState`/`userMessage` and `kindLabel` are small copies of the TV ones (kept in `:mobile` so the two chains
  did not edit shared files at the same time) — a later cleanup can move them into `:ui-common`.
- No changes to `:core` or `:ui-common` in this milestone.

### Tests
- `BrowseLogicTest` (JVM): grid source route encoding (found and fixed a genre containing `|`), shelf chevron
  mapping, search filter grouping. Runs in CI (`:mobile:testDebugUnitTest`).
- `MobileLiveUiTest` (Robolectric, NATIVE graphics, only with `ANTRESOL_TEST_SERVER`): phone flow — server error
  + connect, profiles, password, home, Movies sort, movie detail (watchlist toggled on the server and back),
  series detail with seasons, Music, All Albums, Books, Search browse + results, account sheet, switch profile;
  tablet (1024×768) home, Movies grid, detail. Screenshots in `mobile/build/screenshots/`. (Phone size and the tablet
  coverage changed in "Release engineering + screenshots".)
  Waits advance Robolectric's paused main looper so `delay()`-based work (search debounce) runs.

### Known gaps (for mobile milestone 2)
- **No player yet**: hero Play opens the detail page (`MainShell` `onPlay`), detail pages have no Play/Resume,
  album/playlist track rows and audiobook chapters are not tappable, books/comics have no Read/Listen. Milestone 2
  should add the player, the MediaSessionService for music/audiobooks, readers, and wire these.
- Music: no Songs list and no Shuffle All button yet (both need playback). Settings screen not built.
- Android has no backdrop blur behind the tab bar; it uses a 97 % opaque elevated fill.
- No on-device run (no emulator here); verified with Robolectric screenshots only.

## TV milestone 2 — browse, details, search, player

### `:core` (shared with `:mobile`)
- `playback/VideoSession`: opens a **file** through `/api/play` with caps/quality/audioIndex, signs the URL with
  `?mk=` (`VideoSource` = response + URL + `StreamTimeline`), replaces its own HLS session on every reopen
  (`replaceSession`), `sessionLost()` after a keepalive 404, `suspendSession()` (DELETE now, reopen later).
  Keepalives/progress/final stop stay in `PlaybackReporter` (`attachSession` after each reopen).
- `playback/WebVtt.shift(vtt, offsetMs)`: moves cues to player time for HLS (`timeline.subtitleOffsetMs`), drops
  cues before 0. `playback/CodecSupport.caps(decoderMimes, passthrough)`: h264 always, hevc/vp9/av1 by decoder,
  aac/mp3/opus/flac always, ac3/eac3 by decoder or passthrough; containers mp4/mkv/webm.
  `playback/Episodes`: season/episode order, `after(series, id)` (autoplay), `toPlay(series)` (`next` or first).
- Tests: `WebVttTest`, `CodecSupportTest`, `EpisodesTest`, `VideoSessionTest`; live
  `ServerIntegrationTest.videoSessionSwitchesTracksAndQuality` (direct mkv → audio track forces remux HLS with the
  keyframe-snapped start → VOD playlist with mk → VTT shift → 480p replaces the session (old keepalive 404) →
  suspend/reopen). All 7 live tests pass against 0.3.0.

### `:ui-common`
- `playback/DeviceCaps.current(context)`: `MediaCodecList` decoders (video: hardware decoders only, so a software
  AV1/VP9 decoder does not claim support) + AC-3/E-AC-3 encodings of HDMI/optical outputs. Use it from `:mobile` too.
- Icons: Pause, Plus, Check, CheckCircle, Audio, Subtitles, Sliders, SkipNext, Restart. EN/RU strings for detail
  actions and the player (`player_*`, `detail_play_episode`, …).

### `:tv`
- Routes: `PlayerRoute(itemId, resume)` (`ResumeMode` Ask / Resume / FromStart). Hero Play and Continue Watching
  cards resume video kinds directly; a series/season id plays its `next` episode (or the first).
- Detail (`DetailScreen`/`DetailViewModel`): movies/episodes/series/seasons show Play / Resume (or
  "Play S1 E3" / "Resume S1 E3" for series), Play from Beginning, Want to Watch (movie/series, optimistic) and
  Mark as Watched/Unwatched (refetches), an "Audio: … · Subtitles: …" line and cast. Series: season pills
  (select on focus; entering lands on the selected season) and 16:9 episode cards with progress / watched check;
  OK on an episode opens the player with the resume prompt. The page refreshes silently when it resumes (back from
  the player). Watched state of a movie/episode = `/api/progress.finished`.
- Player (`ui/player`): ExoPlayer (+HLS, OkHttp data source sharing `client.httpClient`) owned by
  `PlayerViewModel`, `PlayerView` only as surface + subtitle renderer. Custom TV controls: title/eyebrow, focusable
  seek bar (Left/Right ±10 s, OK pause), Play/Pause, Audio, Subtitles, Quality, Next Episode pills; side glass
  menus with check marks (quality menu explains the stream mode and the server's reason). Controls hide after 5 s
  of playing; with them hidden OK pauses, Left/Right seek, Up/Down show them; media keys (play/pause, ff/rew, next)
  always work. Back closes a menu → hides controls → leaves.
  - Flow: item → file `files[0]` → progress → resume prompt (≥ 10 s saved, Ask mode) → `VideoSession.open` →
    `PlaybackReporter` (progress 10 s, keepalive 20 s, flush on pause, final write + DELETE on exit via the app
    scope so it survives the ViewModel). HLS seeks before `startSec` debounce 0.7 s, then reopen with
    `replaceSession`; audio/quality changes reopen at the current position. Keepalive 404 or a player error →
    DELETE (best effort) + reopen without `replaceSession` (max 2 tries, then an error screen). 429 → "This
    profile is already watching on another device." with Try Again.
  - Subtitles: only text tracks with a `url`; the VTT is downloaded with the Bearer header (retries on
    `Retry-After`), shifted to the stream start, written to `cacheDir/subtitles`, side-loaded as
    `SubtitleConfiguration` (re-shifted after every reopen); embedded MKV text tracks are never auto-selected.
  - Background (ON_STOP): pause, flush, DELETE the HLS session; ON_START reopens it paused at the same spot.
  - Next episode: on end, "Up Next" with a 10 s countdown (Play Now / Back), then the next episode resumes.
- `TvTextField`: Up/Down leave the field (a single-line field otherwise eats them), so search results are
  reachable with the D-pad. With `focusRightAtEnd` a Right at the end of the text goes on to the control beside the
  field (the field keeps the cursor as a `TextFieldValue` to know where it is; a text the screen sets puts it at the end).
- Voice search (Search page): a round glass microphone button (`PillButton`, `AntresolIcons.Mic`) right of the field, shown
  only when `queryIntentActivities(RECOGNIZE_SPEECH)` finds an app (the `<queries>` entry in the TV manifest; a box without
  Google's has none). It starts `ACTION_RECOGNIZE_SPEECH` (free-form, one result, `EXTRA_LANGUAGE` = the activity resources' locale, which
  is the profile's interface language, not the TV's) through `rememberLauncherForActivityResult`; the first phrase goes to
  `SearchViewModel.onQueryChange`, a cancel or a blank changes nothing, and focus returns to the button either way. The system's
  recognizer hears the voice, so there is no `RECORD_AUDIO`. Tests: `VoiceSearchTest`, `TvVoiceSearch{En,Ru}UiTest`.
- Tests: `VideoInfoTest` (JVM, Play target / watched rules). `TvLiveUiTest.searchDetailActionsAndPlayer` (live):
  search → movie detail (facts, watchlist toggled and back) → player controls → back → series detail (season
  pills, episode cards) → episode → player with Next Episode. It snapshots and restores the progress of the items
  it plays (outer rule, after the player's final write). Screenshots `tv/build/screenshots/1*.png`.
  `:tv:assembleRelease` (R8) builds.

### Decisions
- Audio track changes always go through the server (`audioIndex` → remux), even for direct-play MKV, so the
  behaviour is the same for every file and matches the web player.
- Only the first file of a movie/episode is played (no version picker yet).
- Image (PGS/VobSub) subtitles are not offered (they need `burnSubtitle`, a full transcode).
- Resume prompt only from episode cards (Ask); Resume buttons and Continue Watching resume silently.

### Known gaps (for TV milestone 3)
- Never run on a real device/emulator: decoding, passthrough detection, subtitle rendering and HLS behaviour on
  hardware are unverified (Robolectric has no decoders; the player UI and server flows were exercised).
- No MediaSession for the video player (no system "now playing" / Assistant transport controls).
- No multi-version picker, no image-subtitle burn-in, no trick-play thumbnails, no chapter markers.
- Home refreshes Continue Watching on return only when its data is older than 30 s.

## Mobile milestone 2 — player, audio service, audiobooks, readers, settings

### Video (`player/`)
- `VideoPlayerActivity` is a separate landscape activity (`sensorLandscape`, `supportsPictureInPicture`,
  handles its own config changes). Only one runs at a time: starting a video finishes the previous one. Starting
  it pauses music. PiP: auto-enter on Android 12+ while playing, `onUserLeaveHint` below that, aspect ratio from
  the video, and a Media3 `MediaSession` (id `antresol-video`) supplies the PiP and headset controls. Closing the
  PiP window finishes the player.
- `VideoPlayerViewModel` is a **copy** of the TV `PlayerViewModel` (same `/api/play` flow, caps from
  `DeviceCaps`, HLS keepalive and replace, VTT side-load and shift, recovery, background suspend). It adds
  absolute `seekTo` for the scrubber, the default quality setting and the autoplay setting (`UpNext.secondsLeft`
  is null when autoplay is off). I kept it in `:mobile` so I would not touch `:tv` while the TV chain is working.
  A later cleanup should move one copy into `:ui-common`.
- Controls (`VideoPlayerScreen`): a tap shows or hides them (they hide after 4 s while playing). A double tap
  on the left or right third skips 10 s; in the middle it pauses. There are skip ±10 s buttons, a scrubber,
  audio/subtitle/quality bottom sheets (the quality sheet explains direct/remux/transcode and the reason),
  Next Episode, a resume prompt (Ask mode from episode thumbnails), an Up Next panel and an error panel.
- Entry points: hero Play (video kinds resume), the detail page's Play/Resume ("Resume S1 E3" for a series),
  Play from Beginning, and episode thumbnails (Ask). Tapping episode text still opens the episode page.

### Music & audiobooks (`playback/`)
- `PlaybackService` (`MediaSessionService`, id `antresol-audio`, `foregroundServiceType=mediaPlayback`): one
  ExoPlayer that streams through the signed-in client's OkHttp with the Bearer header (no `mk` needed; the
  client is resolved for each stream). The default Media3 notification is used. Artwork comes through
  `CoilBitmapLoader`, because server images need the Bearer header. Tapping the notification opens Now Playing
  (`MainActivity.ACTION_SHOW_NOW_PLAYING`).
- Queue entries carry a `MediaRef` in `mediaId` (`track:<id>`, `book:<bookId>:<part>:<fileId>`) and extras
  (duration, star, part start, book length). `onAddMediaItems` rebuilds the stream URI from the id, because
  URIs do not cross the controller boundary.
- The service also sends one `POST /api/music/plays` per track after min(30 s, half) of real playing
  (`ScrobbleTracker`). Audiobooks get a `PlaybackReporter` (AUDIOBOOK timing) that saves the whole-book
  position every 10 s and on pause, with a final write when the book stops being current.
- `PlaybackConnection` (in the Application) wraps the `MediaController` and holds the Compose state. It binds
  on the first command. Commands: play tracks, shuffle, play or resume an audiobook from a book position,
  chapter seek, ±15/30 s across parts, speed (remembered for audiobooks), sleep timer (minutes, or end of
  track/chapter), star (shown at once, undone if the server refuses), queue jump. Playback stops when the
  signed-in profile or server changes.
- UI: `MiniPlayer` above the tab bar (`LocalBottomBarPadding` grows by `MiniPlayerSpace`). `NowPlayingScreen`
  is a full-screen overlay with an artwork tint. It has synced lyrics that follow the song and seek on tap
  (plain lyrics scroll), the queue, chapters, speed and sleep sheets, and a two-column layout on landscape
  tablets.
- Music page: a Songs link (paged `/api/music/songs` list with Play/Shuffle) and Shuffle All
  (`/api/music/shuffle`). Album and playlist pages have Play/Shuffle and tappable tracks; the track that is
  playing is shown in the accent colour. Artist pages: Play plays the top tracks, Shuffle plays everything by
  the artist. Audiobooks: Listen/Resume (resume rules from the spec) and tappable chapters.
- On Android 13+ the app asks for notification permission once, the first time something plays.

### Readers (`reader/`)
- Comics: `ComicReaderRoute(volumeId)` → `readFileId` → `/api/comics/{fileId}/pages`. A `HorizontalPager`
  shows the pages, reversed for `rtl`. Pinch or double tap zooms (around the fingers); paging is off while
  zoomed. Tapping an edge turns the page in that direction; tapping the middle shows the bar with a page
  slider (it runs in the reading direction) and Next Volume on the last page. The reader is immersive.
  Progress is saved as `page:<n>`/fraction 1.5 s after a page change and on close. A comic series page
  continues the volume in progress.
- PDF: `PdfReaderRoute(bookId)` downloads `/api/stream/{fileId}` (Bearer) into `cacheDir/books` once, then
  renders with `PdfRenderer` on demand in a vertical list, with pinch zoom. Progress uses the same `page:<n>`
  locator. **Decision**: the web app's PDF locator format is unknown, so I reused the comic format.
- EPUB, FB2, MOBI, AZW3: `BookReaderRoute(bookId)`. The book page opens the file the server names (`readFileId`),
  so every app keeps one place in one file. The page is the server repository's `web/reader-native.html`, built by
  `scripts/build-reader.sh` at a pinned commit into `assets/reader` (not minified, with licences and `SHA256SUMS`;
  `BookReaderAssetsTest` fails on a hand edit).
  - The file is downloaded natively (Bearer header) into `cacheDir/books` and served to the web view from there.
    The web view has no network, no file access, no navigation and never sees the token or the server's address
    (`ReaderRequests` lists all it may load). Books are untrusted: the page's CSP and its sanitizer stop their scripts.
  - No JavaScript interface: the page talks through a message port given to its main window
    (`assets/reader-bridge.js` stands in for `webkit.messageHandlers.vault`); calls go in as `window.vault.*`.
  - The place is `locator` (an EPUB CFI) and `fraction`, saved 2 s after a move, on background and on close. Opening,
    rotating and changing the text size are not moves (`ReadingPlace`). `SavedStateHandle` keeps it over process death.
  - A fresh install's text size follows the phone's font size. Bookmarks and highlights are not in the app yet.
  - To try it: `scripts/fake-server.py --books`.

### Settings (`ui/settings`, `settings/AppSettings`)
- Opened from the account sheet. It has the profile (switch, sign out), the server (address, version from
  `/api/health`, change), default video quality, autoplay next episode, language (System / English / Русский)
  and signed-in devices (`/api/me/devices`, sign out others after a confirmation), plus the app version.
- `AppSettings` uses SharedPreferences because the language must be known in `attachBaseContext`. The language
  applies to every activity and the service and sets `Accept-Language`. Changing it restarts `MainActivity`
  from scratch, so server text reloads in the new language.

### Tests
- `PlaybackLogicTest` (JVM): MediaRef encoding, chapter lookup, reader locators, Listen/Read/Unsupported
  decisions (audiobook resume tail, comic series continue, which file a book opens).
- `reader/BookReader*Test`, `ReaderWebPageTest` (Robolectric) and `core/reading/Reader*Test`: the text reader.
- `MobilePlaybackLiveUiTest` (Robolectric, live): the video player activity (controls and quality sheet,
  landscape), then album → track → mini-player → Now Playing (the star is flipped on the server and back,
  queue, lyrics, sleep timer), audiobook Resume → Now Playing chapters and speed, comic series → reader, and
  Settings (server version, this device). It binds the real `PlaybackService` by handing its binder to
  Robolectric. Progress it touches is restored afterwards. Screenshots: `mobile/build/screenshots/play-*.png`.
- Verified: `ANTRESOL_TEST_SERVER=1 ./gradlew :core:test :mobile:testDebugUnitTest assembleDebug` is green.

### Known gaps
- Never run on a real device or emulator. Robolectric cannot decode media, so actual audio/video output,
  PiP, the notification, lock-screen controls and Bluetooth are unverified on hardware.
- Transcoded audio (`X-Vault-Transcode`, e.g. ALAC/WAV sources) is not seekable; `&t=` reload seeking is not
  implemented. FLAC/MP3/AAC/Opus/Vorbis files are served as originals and seek normally.
- No custom notification buttons for audiobooks (the default prev/next skip parts there; ±15/30 s is in the app).
- No playback resumption after the process dies (`onPlaybackResumption` not implemented), and no offline
  downloads.
- No video MediaSession metadata beyond what Media3 derives; no trick-play thumbnails, no image subtitles, and
  only the first file version.
- The text reader has no bookmarks, highlights or notes. PDF uses the `page:<n>` locator.
- ~~`VideoPlayerViewModel` duplicates the TV one (see above).~~ Shared since "Android reconcile + gaps".
- The TV chain added `core/playback/Chapters.kt`, `LyricsSync.kt` and `core/reading/ComicProgress.kt` at the
  same time as this milestone. `:mobile` still uses its own `PlaybackConnection.chapterAt` and
  `reader/ReaderProgress`, which do the same jobs. A cleanup should switch `:mobile` to the `:core` versions.

## TV milestone 3 — music, audiobooks, comics, settings, polish

### `:core` (shared)
- `playback/Chapters` (chapter at a book position, previous/next targets with a 3 s restart threshold,
  chapter end), `playback/LyricsSync` (`Lyrics.lineIndexAt`, `plainText`), `reading/ComicProgress`
  (`page:<n>` locator, fraction, start page). Unit tests `ChaptersTest`, `ComicProgressTest`.

### `:tv`
- `playback/AudioEngine` (app-scoped, created on first use by `AntresolTvApp.audio`): one ExoPlayer for
  music queues and audiobooks. Streams go through the signed-in client's OkHttp (Bearer header), not `mk`,
  so a long queue never outlives a media key. Compose snapshot state (content, index, position, duration,
  shuffle, repeat, speed, sleep timer, error). Music scrobbles once per track (`ScrobbleTracker`);
  audiobooks play `files` as one book, `PlaybackReporter` (AUDIOBOOK timing) writes the whole-book position
  every 10 s, on pause, at the end and when the book is replaced or stopped (the final position is frozen
  first). Sleep timer: 15/30/45/60 min or end of chapter/song. Speeds 0.75–3× (audiobooks only, kept for
  the session). Stops when the profile or server changes; a video start pauses it.
- `playback/TranscodeSeekingPlayer` (ForwardingPlayer): transcoded audio (no Range) seeks by replacing the
  item with `&t=<sec>` and adding that offset to every reported position/duration; resume positions of
  unseekable parts are applied once the stream is known to be unseekable. Everything (UI, session,
  reporter) uses it.
- `playback/PlaybackService` (`MediaSessionService`, `foregroundServiceType=mediaPlayback`) wraps the
  engine's player in a MediaSession (Coil-backed `BitmapLoader` for Bearer artwork, session activity opens
  Now Playing via `MainActivity.ACTION_NOW_PLAYING`; the activity is `singleTask`).
- UI: Music page (header links All Albums / Artists / Songs / Playlists, Shuffle All pill, genre chips →
  albums of the genre with a Shuffle pill, shelves), Books page (All Books / Audiobooks / Manga & Comics),
  generic `CardGridScreen` + `GridSource` (movies, shows, albums with 4 sorts, artists, playlists, books with
  3 sorts), `SongsScreen` (paged, Play / Shuffle all), Now Playing (`ui/nowplaying`: artwork-tinted
  background, transport row, lyrics or Up Next panel for music, chapters panel, speed and sleep side panels
  for audiobooks), now-playing chip with animated bars in the top nav. Detail pages: albums/playlists/
  artists get Play, Shuffle (artists shuffle on the server), Favorite (albums; the artist detail has no
  starred flag) and track rows; audiobooks Listen/Resume, Listen from Beginning, Want to Read, time left,
  chapter rows; comic volumes Continue · Page N / Read from Beginning, comic series open the first
  unfinished volume (both removed since); e-books explain they are not readable on TV.
- `ui/comics` (removed since, see «No reader on the TV»): reader with Left/Right (swapped for rtl), media/page keys, page counter overlay, prefetch of
  the next two pages (and the previous one) through Coil, progress saved 1.2 s after a turn and on close
  (app scope), end-of-volume prompt with Next Volume (replaces the reader route).
- `ui/settings` (replaces the Account page; avatar → Settings): Switch Profile, Sign Out, Video Quality
  (default for `/api/play`), Subtitles (language auto-selected at start, matching 2- and 3-letter codes,
  non-forced first), App Language (System / English / Русский), server address/version/library counts,
  Change Server, app version. `settings/TvSettings` is SharedPreferences (read synchronously in
  `attachBaseContext` of the app and the activity); a language change restarts the activity task so server
  text reloads in the new language.
- Shared TV components: `OptionsPanel`/`MenuOption` (the player's track menu now uses it), `RoundIconButton`,
  `LinkButton`, `TrackRow`, `TvIcons`. TV-only strings live in `tv/src/main/res/values{,-ru}` (not
  `:ui-common`), so the two chains do not edit the same resource file.
- **Fixed (from milestone 1)**: Down from the top nav never entered the page — the page's focus group spans
  the whole screen behind the nav, so geometric search found nothing below the pills. The nav now handles
  Down by focusing the destination's focus group (`page<T>()` in `MainShell`, each with its own
  `focusRestorer`) and entering it, which returns to the element focused there last. A single restorer
  around the whole NavHost crashed in Compose 1.7 ("Release should only be called once") after the
  destination changed, hence one per destination.
- Media3 unstable APIs are opted in (`@androidx.annotation.OptIn(UnstableApi::class)`), so
  `:tv:lintDebug` passes (warnings only); it also failed on milestone 2's player before.

### Tests
- JVM: `TvSettingsTest` (subtitle language matching), `ComicTargetTest` (Continue page, series volume; removed with the reader).
- `TvLiveUiTest.musicAndSettings` (live): Down from the nav into Home, Music page → album (track list) → Play →
  Now Playing (lyrics) → nav chip; Settings from the gear → quality panel. It once went through Books too, which
  the TV no longer shows. Screenshots `tv/build/screenshots/2*.png`, `3*.png`.
- Verified locally: `ANTRESOL_TEST_SERVER=1 ./gradlew :core:test :tv:testDebugUnitTest` (all 3 live UI tests
  pass), `:mobile:testDebugUnitTest`, `assembleDebug`, `:tv:assembleRelease` (R8) and `:tv:lintDebug`.

### Known gaps
- Never run on a real device or emulator: audio output, the MediaSession on the TV's now-playing card,
  foreground-service behaviour, transcoded-audio seeking and comic image rendering are unverified on
  hardware (Robolectric decodes nothing; artwork often has not loaded when screenshots are taken).
- The video player still has no MediaSession.
- No playback resumption after the process dies; the speed is not persisted across launches.
- No queue editing, playlist editing or per-track favorite in lists (favorite is on Now Playing and albums).
- Comics show one page at a time (no two-page spreads, no zoom).
- E-books are not readable on TV (by design for this milestone).
- ~~Search results for songs still open the album instead of playing the song.~~ Fixed in the TV
  milestone 3 follow-up below.

## TV review fixes (after milestone 3)

Reviewer findings for `:core`, `:ui-common` and `:tv`, verified against the code and fixed:

### Core (affects the phone app too)
- `MediaKeyCache` is bound to the token: a different `client.token` refetches the key (another
  profile never streams with the previous one's key; a re-sign-in that revoked the old session gets a
  fresh key). `get(minRemaining)` lets callers ask for a lifetime: `VideoSession.open` asks for the
  rest of the video plus 1 h, so long films never outlive their key. `VideoApi.mediaKey(minValidMs)`.
- `AntresolClient` sends the token read when the request starts and reports 401s with that token
  (`onUnauthorized: (failedToken: String) -> Unit`), so a late 401 for profile A no longer signs out B.
- `AntresolClient.pinned()` and `playbackApi()` (now pinned to the token at creation): final progress
  writes and HLS stops after a profile switch still reach the server as the right profile.
- `SessionManager.beforeSignOut` (suspend hook) runs before the token is revoked; the TV app stops the
  audio engine there and waits for the audiobook's final write (`AudioEngine.stopAndFlush`).
  **Phone chain:** set it too if the phone plays audiobooks in a service.
- `StreamTimeline.needsNewSession(target, availablePlayerMs)`: growing EVENT playlists
  (`hlsComplete` false) reopen for seeks past the produced part.
- `CodecSupport.caps(..., maxHeight)`; `DeviceCaps` fills it with the tallest H.264/HEVC hardware decode,
  ignoring values below 720. Never the display's modes: a 4K TV stick may name only the 1080p mode its interface is
  drawn in (media3's `Util.getCurrentDisplayModeSize` works around the same), and got every 4K file transcoded.
- `MediaUrls.normalizeBaseUrl` throws `InvalidServerAddressException`; the TV maps only that to
  "invalid server address" (decode errors used to show it). **Phone chain:** `mobile/.../LoadState.kt`
  still maps every `IllegalArgumentException`.
- `ui-common`: `<plurals name="song_count">` (EN/RU one/few/many). `detail_song_count` stays only
  because the phone uses it; switch it to the plural and delete the string.

### TV player
- Reopens are queued, never cancelled: `/api/play` runs in `NonCancellable`, and a session nobody
  wants any more (closed player, superseded request, finished item) is DELETEd. Failed reopens stop
  keepalives and the old session; `onSessionLost` only reopens while playing.
- Backgrounding detaches the HLS session synchronously (a quick return can no longer stop the new
  one); a stream opened while in background loads paused and is suspended at once.
- `recover()` stops keepalives before stopping the session; an HTTP 401 from the stream drops the
  media key. `begin()` releases a previous attempt's reporter/session. Subtitle files live in a
  per-player cache directory. Seeks work without a known duration (falls back to the player's).
- Seeking: Left/Right scrub while held (10 s, then 30 s, 60 s, 2 % of the video per repeat), one seek on
  release (or after 1.2 s without keys); number keys 0–9 jump to 0–90 %.
- Up Next has Cancel (and Back): stays on the last frame with the controls.

### TV screens
- `MainShell` owns a `ViewModelStore` cleared when it leaves composition (profile switch, sign-out,
  session expiry): the player, comic reader and other back-stack ViewModels are released then.
- The top nav shows on every page except Player, Comic Reader and Now Playing (no tab selected on
  detail/grid/songs pages, fading when scrolled); it hides while a Settings panel is open.
  `OptionsPanel` is opaque (`BackgroundElevated`) over a 50 % black scrim, with `focusIndex`.
- Sign Out and Change Server ask for confirmation (Cancel focused).
- Focus: Music/Books header links, the grid's Shuffle and sort pills remember focus; Home refreshes on
  every resume and moves focus to the neighbouring card when the focused one disappears; error views
  never take focus from the nav; a comic volume without pages focuses its rows and says why.
- Long press OK on a Continue Watching card opens its detail page (short press resumes).
- Songs: Play queues the whole library (`AudioEngine.appendTracks` adds the remaining pages).
- Shell shuffles show a glass notice on failure or an empty result. Grids page by server offset.
  Seasons keep their own row state. Detail toggles ignore presses while a request is in flight.
- Comic reader: the end-of-volume prompt gets the D-pad; OK retries a page that failed.
- Lyrics show "Loading lyrics…"; transcoded seeks keep the scrobble counter.
- The profile password field is no longer saved in the instance state.

### Verified
`ANTRESOL_TEST_SERVER=1 ./gradlew :core:test :tv:testDebugUnitTest assembleDebug` (live UI tests pass).

### Known gaps (from the review, not fixed)
- Device tokens are stored as plain JSON in DataStore (app backup is off). Keystore encryption needs
  real-device testing (Robolectric has no AndroidKeyStore), so it is left for a later milestone.
- The scrub preview shows the target time on the seek bar only (no thumbnails).

## TV milestone 3 follow-up (re-verification)

- Re-ran the milestone on a clean checkout of `origin/main`: music, audiobooks, comics, settings
  and polish were already complete (see the two sections above).
- Search: OK on a song now plays the found songs from that one and opens Now Playing; long press
  opens the song's album. Song cards use the track id, so several songs from one album all show
  (they used to be collapsed into one album card).
- Verified: `ANTRESOL_TEST_SERVER=1 ./gradlew :core:test :tv:testDebugUnitTest :tv:assembleDebug`
  (live UI tests against 127.0.0.1:8420 pass).
- Known gaps are unchanged from the sections above (never run on hardware; no video MediaSession;
  tokens not Keystore-encrypted; single-page comics; e-books not readable on TV).

## Mobile milestone 2 follow-up — review fixes ported to the phone

Applied the "Phone chain" items from the TV review fixes and the TV player hardening:

- **Sign-out flush**: `SessionManager.beforeSignOut` now calls `PlaybackConnection.stopAndFlush()`, which
  stops the audio service, waits (≤ 3 s) for the queue to empty and then for the service's final audiobook
  progress write (`FinalProgressWrites`) before the token is revoked. Profile switches keep using `stop()`
  (the reporter's API is pinned to the old token, which stays valid).
- `userMessage` maps only `InvalidServerAddressException` to "invalid server address" (decode errors and
  other `IllegalArgumentException`s now show the generic error).
- Album/playlist song counts use the `song_count` plural (EN one/other, RU one/few/many);
  `detail_song_count` was removed from `:ui-common`.
- `:mobile` now uses the `:core` helpers: `Chapters` (current chapter, previous with the 3 s restart
  threshold, next), `Lyrics.lineIndexAt` / `plainText`, and `ComicProgress` for comic and PDF progress.
  The phone's own `ReaderProgress` and `PlaybackConnection.chapterAt` are gone (their tests live in
  `:core` as `ChaptersTest` / `ComicProgressTest`).
- `VideoPlayerViewModel` got the TV player's session hardening: `/api/play` runs in `NonCancellable` and
  unwanted sessions are DELETEd; reopens are queued and merged instead of cancelled; backgrounding detaches
  the HLS session synchronously and a stream opened in the background is loaded paused and suspended;
  `recover()` stops keepalives before stopping the broken session; an HTTP 401 from the stream drops the
  media key; a retry releases the previous attempt's reporter/session; subtitle files live in a
  per-player cache directory; seeks use `needsNewSession(target, availablePlayerMs)` (growing EVENT
  playlists) and work without a known duration.
- **Transcoded audio seeks** on the phone too: `playback/TranscodeSeekingPlayer` (copied from `:tv`) wraps
  the service's ExoPlayer; the MediaSession and the progress/scrobble code use it. A seek in a stream
  without Range support (`X-Vault-Transcode`) reloads the entry with `&t=<sec>` and adds the offset to
  every reported position. It also applies a `setMediaItems` start position (audiobook resume) once the
  stream turns out to be unseekable, so the "transcoded audio is not seekable" gap above is closed.

### Still open
- ~~`VideoPlayerViewModel` and `TranscodeSeekingPlayer` remain copies of the TV ones.~~ Both live in
  `:ui-common` now (see "Android reconcile + gaps").
- The other "Mobile milestone 2 → Known gaps" above still apply (no device testing, no
  playback resumption, no EPUB/FB2 reader).
- Verified: `ANTRESOL_TEST_SERVER=1 ./gradlew --no-daemon :core:test :mobile:testDebugUnitTest assembleDebug`
  passes with these changes (local build is authoritative).

## TV review fixes, round 2

### Repo housekeeping
- This clone held an unpushed phone commit ("Harden phone video sessions and audio playback
  shutdown") that conflicted with the phone chain's pushed `35c66fb`, plus stray uncommitted
  `mobile/` edits. Both are kept locally only: branch `stray/phone-hardening-unpushed` and
  `git stash` "stray uncommitted mobile edits found in TV clone". Their shared parts were taken over:
  `TranscodeSeekingPlayer` now lives in `ui-common` (app.antresol.ui.playback), `DeviceCaps.current`
  took `limitToDisplay` (gone since), `Episodes.toPlay` picks the first unfinished episode when the server sends no
  `next`. **Phone chain:** `mobile/.../playback/TranscodeSeekingPlayer.kt` is a copy of the old one
  (without the duplicate-track fix below); switch to the ui-common class and delete the copy.

### Core / ui-common (affects the phone app too)
- `VideoSession.open`: a failed media key stops the session `/api/play` just created; `session` is set
  as soon as `/api/play` answers. `VideoSession.caps` is mutable (lowered after decoder failures).
- `CodecSupport.withoutFailingVideo/withoutFailingAudio`: H.264 ≤ 1080p, or decoded audio only.
- `AntresolClient` sends the Bearer token only to the server's origin (a foreign subtitle URL gets none).
- `AudiobookTimeline.isComplete`; unknown part lengths start at part 0 (a single part uses the book
  length). The TV writes no progress for such a book.
- `PendingWrites`: final progress writes of closed players; Home and detail refresh after them.
- `DeviceCaps`: decoder height from `isSizeSupported` (2160/1080/720 landscape), cached including
  "unknown"; Dolby passthrough from media3 `AudioCapabilities` (what the audio sink will bitstream).
  It enumerates codecs: call it off the main thread (the phone still calls it on Main).
- `Badge`: every badge is the dark outlined chip (quality first). `LogoTile`: the mark on the brand tile.
- `error_retry_after` string.

### TV
- Player: one client pinned to the starting profile for sessions, keepalives, progress, media key and
  subtitles. Keepalive 404s only count for the session still held; the replaced session gets no
  keepalives during a reopen. HLS stops are chained and every `/api/play` waits for them (no transient
  third session → no false 429). Background suspends the stream during Up Next (countdown restarts on
  return), errors and in-flight reopens. Giving up after errors stops the session. Decoder / audio
  output errors reopen with smaller caps before counting as a failure. Direct play selects the audio
  track the server reports. `playNext` only from Playing/Up Next, once. Resume falls back to the
  item's watched fraction when `/api/progress` fails. `/api/play` 429 → `StreamLimitException`.
- Shell: per-profile ViewModel stores live in an Activity-retained `ShellStores` (survive recreation);
  `configChanges` adds density, fontScale, layoutDirection, uiMode. NavHost fades are 160 ms; the nav
  enters only the current page (a focus requester per back stack entry). On detail/grid pages the tab
  they came from keeps a grey pill and Up lands on it. No backup or device transfer
  (`data_extraction_rules.xml`).
- Focus: OptionsPanel scrolls to the selected row and falls back to its first row; Settings, Now
  Playing and player menus give focus back to the control that opened them; Up Next keeps focus in
  the panel; detail pages without Play focus their first action or row; Music/Books fall back to the
  first genre or header link.
- Design: grid header pills flush right; logo on the brand tile; Search has the page title, search
  icon, scope pills (All/Movies/TV Shows/Music/Books, filtered on the device) and Browse tiles;
  shelves with a full list show the title chevron and end with a "See All" tile (decision: a tile
  instead of a focusable title, so Up/Down between shelves stays one press). Hero Left on Play /
  Right on Details steps through the hero items. Long press OK on an episode opens its page (hint
  line under the seasons). Comic pages show a spinner while loading.

### Verified
`ANTRESOL_TEST_SERVER=1 ./gradlew :core:test :tv:testDebugUnitTest assembleDebug` green (live UI test
updated for the scope pills on Search).

### Known gaps
- ~~Device tokens are still plain JSON in DataStore.~~ Sealed with an AndroidKeyStore key since
  "Android reconcile + gaps" (still to be verified on a real device).
- A "See All" tile is not a focusable shelf title as on the web; Search scope is client-side.

## Phone review fixes

### Fixed
- Video player (ported from TV and extended): one client pinned to the starting profile; the player
  closes on a profile switch or sign-out. Decoder or audio-output errors reopen with
  `CodecSupport.withoutFailingVideo/Audio`. The recovery budget refills only after 30 s of healthy
  playback. HLS stops are chained, and `/api/play` waits for them (no false 429). `StreamLimitException` is raised for
  `/api/play` 429s only. Caps come from `DeviceCaps.current()` off the main thread.
  Every pause saves progress. `playNext` runs once, from Playing or Up Next only. The final write starts in `onPause` when the activity
  is finishing and is tracked in `app.pendingWrites`. Media sessions get unique ids and are released before
  the player. PlayerView is detached on release. `configChanges` matches TV. The scrubber keeps the controls
  visible while dragging.
- Pending writes: `PendingWrites.completions`. `LoadViewModel(pendingWrites = …)` (Home, video/media detail)
  waits for writes before a refresh and refreshes after each finished write. Reader final saves are tracked too.
- Audio: a `FLUSH_AND_STOP` custom session command finishes the last audiobook write before sign-out.
  The controller reconnects after the service dies, pending commands are dropped when a connect fails, and the controller
  is released on stop. Positions are polled only while playing and while a screen is started (`PositionUpdates`). The service ticks
  only while playing. Books with unknown part lengths start at 0 and write no progress (`REPORTS_PROGRESS`).
  The repeat-one sleep timer and scrobbles work. The mobile `TranscodeSeekingPlayer` copy was deleted; the
  ui-common one now tracks the offset entry by index.
- Shell: per-profile ViewModel stores (`ShellStores`, same as TV). Sign Out, Switch Profile and Change Server run in
  `appScope`; Sign Out and Change Server ask for confirmation first. Readers use pinned clients.
- PDF: the cache is per server (hash of the base URL) and per file size. Downloads go through `AntresolClient.download`
  (401 handling, localized errors) into a unique temp file. A corrupt copy is fetched again once. `PdfDocument.closeSafely`
  closes under the render lock.
- UI: paging errors show Try Again plus a loading footer (grids, Songs). Songs Play/Shuffle queue the whole
  library (`appendTracks`). Shuffle All and artist Shuffle show a busy state and notices. Artist Play is hidden
  without top tracks. Restart buttons appear for audiobooks, comics and PDFs (`fromStart` routes). There is an album favorite.
  Continue Watching resumes (long press opens the page). Tapping a song in Search plays it (long press opens the album).
  Search focuses its field and hides the keyboard on scroll. The header uses LogoTile and the avatar has a content description.
  Custom clickables show a focus ring. The Now Playing panel falls back when it no longer applies, and a lyrics error offers retry. Comic pages
  offer retry, and Next Volume shows on reaching the end. Episodes and seasons link to their series. Cast keys are unique.
  Settings shows device errors with retry, and a failed revoke shows a notice. 429 at sign-in reads "Too many attempts". Toggling
  Watched resets the resume position. The password is not saveable. `data_extraction_rules.xml` is added. `mov` is a container.
  The hero artwork fades smoothly.

### Rejected / not changed
- Finding "LoadViewModel refresh race" and "onCleared final write" were the same issue: fixed once (see above).

### Known gaps
- ~~Tokens are still plain JSON in DataStore.~~ ~~Songs queue stops on a failed page.~~ ~~One-off rows use plain
  `clickable`.~~ All three fixed in "Android reconcile + gaps".

### Verified
`ANTRESOL_TEST_SERVER=1 ./gradlew :core:test :mobile:testDebugUnitTest assembleDebug` green (live UI tests
updated for the avatar description "Account: Admin").

## Android reconcile + gaps

### Reconciled lost work (`backup/phone-hardening-unpushed` 8cf6d96, `backup/phone-stash` d1fcbd7)
- Compared both with main. 8cf6d96 (phone video/audio hardening) was redone, more thoroughly, in 35c66fb,
  5937f80, 30190d5 and 5f281b5: the video session fixes, `STOP_AND_FLUSH`/`FLUSH_AND_STOP`, controller
  reconnect, position polling only while watched, `Episodes.toPlay`, the
  shared `TranscodeSeekingPlayer`, closing the video player on a profile switch and the scrubber keeping the
  controls are all on main. **Ported** the one fix main lacked: the audiobook reporter keeps its own last
  position (`LastPosition`), so a final write after the queue moved to another book no longer uses the new
  book's position.
- The stash (working tree on top of 8cf6d96 plus two untracked files) held phone UI work that main never got.
  **Ported**: pull to refresh (`RefreshBox`) on Home, Music, Books and every grid; `PagedViewModel` (grids and
  Songs share paging, Try Again, refresh); Shuffle All above the Music links so it works while the shelves
  failed. **Not ported** (main has newer equivalents): the 429 `streaming` flag (main uses
  `StreamLimitException`), `NothingToPlayException`/`LocalNotices` (main shows notices per page), the stash's
  own Songs queue (replaced, see below).
- The branches and the local `stray/phone-hardening-unpushed` / stash are kept (not deleted).

### Shared code (`:core` / `:ui-common`)
- `ui-common/playback/VideoPlayerViewModel` is the one video player for both apps (sessions, progress,
  tracks, subtitles, recovery, Up Next, background suspend, `close()`), with `VideoPlayerOptions`
  (default quality, subtitle language, autoplay). `ResumeMode`, `PlayerPhase`,
  `PlaybackUnavailableException`, `StreamLimitException` moved there too. The TV `PlayerViewModel` is a
  subclass that adds remote scrubbing and number keys (`preview`/`targetBaseMs`/`canSeek` hooks); the phone uses
  the base class directly. Behaviour is the union of both copies: every pause saves, the recovery budget
  refills after 30 s of healthy playback, direct play follows the server's audio track, a 401 on the stream
  drops the media key and re-checks the token, Up Next pauses its countdown in the background (and has no
  countdown when autoplay is off).
- The player after its process was killed (both apps): the screen's saved state holds the item or the way's run it was at
  (`PlayingNow`, over the launch's arguments, which only say how the first start goes). A restored player starts that with
  `ResumeMode.Resume`: the progress is the server's, no prompt, no start-at, no watch-together session.
- `core/playback/SubtitleLanguages` (was `TvSettings.sameLanguage`) picks the auto-enabled subtitle.
- Already done before this task and verified: one `TranscodeSeekingPlayer` (with the duplicate-track fix),
  `PendingWrites` on the phone (no `FinalProgressWrites`), `DeviceCaps` off the main thread, `LogoTile`.
- `core/music/PlaylistEdits`: PATCH bodies (rename, append, remove, move → `order` permutation) and the same
  edits applied locally. Tests `PlaylistEditsTest`, `SubtitleLanguagesTest`.

### Token encryption
- `ui-common/data/TokenCipher` + `KeystoreTokenCipher` (AES-256-GCM, non-exportable AndroidKeyStore key
  `antresol_session`, IV prepended, Base64). `DataStoreSessionStore(store, cipher)` stores the session state as
  `sealed1:<…>`. Plain JSON from older versions is sealed on the first load. If sealing fails the state is stored
  as plain JSON and a warning is logged (sign-in keeps working). A sealed state that cannot be opened (key lost)
  reads as signed out. `DataStoreSessionStoreTest` (Robolectric, fake cipher). CI now also runs
  `:ui-common:testDebugUnitTest` (the authoritative check command does not include it; run it too).
  Robolectric has no AndroidKeyStore, so the live UI tests exercise the plain fallback.

### Phone
- Songs: Play/Shuffle queue the whole list through `PagedViewModel.followToEnd`: failed pages are retried
  (2 s, 5 s, 15 s), then wait for Try Again; pages loaded later (retry or scrolling) still join the queue. The
  queue follows while the Songs page is open (leaving the page stops appending). `PagedViewModelTest`.
- Focus rings: every remaining plain `clickable` (settings, chapter, track, episode, account and sheet rows,
  genre chips, sort pills, section titles, Now Playing toggles, mini-player) uses `focusClickable`.
  **Note:** the task listed this for the TV, but the TV rows were already tv-material `Surface`s with the
  shared focus treatment (white fill); the plain-`clickable` gap was the phone's.
- Playlists: Playlists page "New Playlist"; "Add to Playlist" sheet (album button, or long press on a song in
  album/artist/playlist pages and Songs) with a new-playlist option; playlist page Edit (move up/down, remove),
  Rename, Delete (confirmation sheet). Edits are optimistic, one at a time, rolled back on failure.
  Decision: name entry and the delete confirmation are bottom sheets, not `AlertDialog`s — opening an
  `AlertDialog` from a click inside the signed-in shell never got idle under Robolectric (a standalone dialog
  did), so it could not be tested; sheets match the app's other sheets anyway.
- Live test `MobileLiveUiTest.phonePlaylists` (create, add album, move, remove, rename, delete; cleans up).

### TV
- Settings: Signed-in Devices section (last): this device, then others; OK asks to sign one out.
- Playlists: album pages "Add to Playlist" (panel with New Playlist → name panel with `TvTextField`), playlist
  pages "Delete Playlist" with confirmation (also for empty playlists). The nav hides while a panel is open
  (`MainShell.panelOpen`, shared with Settings). Live test `TvLiveUiTest.playlistsCreateAddDelete`.
- **Observed, not fixed:** under Robolectric, focus does not move into an `OptionsPanel` (the existing Settings
  panels behave the same: focus stays on the opener behind the scrim), and tv `Surface`s take no touch input,
  so the live tests press panel rows through their semantics click action. Verify panel focus on a device.

### Verified
`ANTRESOL_TEST_SERVER=1 ./gradlew --no-daemon :core:test :tv:testDebugUnitTest :mobile:testDebugUnitTest assembleDebug`
green, plus `:ui-common:testDebugUnitTest`.

### Known gaps
- Never run on a device: Keystore sealing, panel focus on TV, PiP, audio output remain unverified on hardware.
- Phone has no subtitle-language setting (the shared player supports it; only the TV sets it).
- TV playlists: no rename, remove or reorder (phone only).
- Test runs leave many "robolectric" device sessions on the test server (pre-existing; seen in the new
  devices list).

## Release engineering + screenshots

### Release builds
- Root `build.gradle.kts` configures both apps (`plugins.withId("com.android.application")`): `versionName` from
  `antresolVersionName` in `gradle.properties` (1.0.0), `versionCode` = `GITHUB_RUN_NUMBER` or 1 (since 29 December always `antresolVersionCode`), release = R8 +
  resource shrinking + `proguard-android-optimize.txt`, signing from `ANTRESOL_KEYSTORE_FILE` / `_PASSWORD` /
  `ANTRESOL_KEY_ALIAS` / `ANTRESOL_KEY_PASSWORD` (env or Gradle property), unsigned when absent. The modules no
  longer set versions or release build types themselves. Details and secret names: `docs/RELEASE.md`.
- Keep rules: nothing new was needed. `ui-common/consumer-rules.pro` keeps `$$serializer`/`serializer()` for
  `app.antresol.**`; kotlinx.serialization, Media3, OkHttp, Coil ship their own rules. No reflection or
  `getIdentifier` in the code base (checked), so resource shrinking is safe.
- **R8 proof**: `verifyReleaseSerialization` (in the root script) runs before every `assembleRelease`/`bundleRelease`.
  It reads `mapping.txt` + `usage.txt` (which together list every class R8 saw) and fails unless each serializable
  app class kept its `$$serializer` unrenamed with all members and a surviving class kept `serializer()` unrenamed.
  Current result: phone 71/71, TV 72/72 serializable classes, all kept. A doctored mapping (renamed serializer)
  makes it fail, so the check is live.
- Decision: no Robolectric run of the release variant. Unit tests (also `testReleaseUnitTest`) run the unminified
  classes, so they cannot show R8 damage; the mapping check is the honest proof available without a device.
  A real-device smoke test of the release APK remains to be done.
- Verified: `:tv:assembleRelease :mobile:assembleRelease :tv:bundleRelease :mobile:bundleRelease` (APKs ≈ 3.4–3.7 MB,
  AABs ≈ 7 MB), and signing with a throwaway keystore (`apksigner verify` OK, versionCode 42 from
  `GITHUB_RUN_NUMBER=42`).

### CI
- Push/PR: unit tests + debug builds (unchanged). Push to main and tags: release APKs + AABs, uploaded with the
  debug APKs and R8 mappings as workflow artifacts `debug-apks` and `release`. Tags `v*`: job `github-release`
  (`contents: write`) runs `gh release create` with `GITHUB_TOKEN`; notes = both apps' en-US changelog.
  Signing secrets: `ANTRESOL_KEYSTORE_BASE64`, `ANTRESOL_KEYSTORE_PASSWORD`, `ANTRESOL_KEY_ALIAS`,
  `ANTRESOL_KEY_PASSWORD`; without them files are named `*-unsigned.*`. Not run on GitHub from here (no way to
  trigger it); YAML parsed locally.

### Store metadata
- 2026-11-14, supersedes the next item: the owner wanted one Play app, as on iOS/tvOS. The TV build now has
  `applicationId = app.antresol.mobile`, version code + 1 000 000, `leanback` required (so Play never offers the
  TV bundle to phones) and goes to the Android TV form-factor track of the phone app. One listing:
  `mobile/fastlane` holds the TV banner and TV screenshots too; `tv/fastlane` is gone. The old Play app
  `app.antresol.tv` (closed test since 2026-11-10) is no longer fed.
- Decision (superseded): two apps need two listings, so the fastlane folders live per module:
  `{mobile,tv}/fastlane/metadata/android/{en-US,ru-RU}/` (title, short/full description, `changelogs/1.txt`), within
  Play's length limits. Copy follows the server README (own server required, no content, no data collected) and only
  claims what the Android apps do (no offline downloads, no EPUB reader on Android).
- `docs/PLAY_STORE.md`: data safety answers (no data collected or shared, traffic only to the user's server),
  permissions, TV review notes (leanback banner present, 1280×720 banner and TV screenshots still needed, reviewers
  need a demo server), graphics to make.

### Screenshot gallery
- `docs/screenshots/{tv,mobile/phone,mobile/tablet}` (59 PNGs) + `docs/screenshots/README.md`, produced by
  `scripts/update-screenshots.sh` (runs the live UI tests, then copies a fixed selection under stable names;
  `--copy-only` reuses the last run).
- Tests changed: phone qualifiers are now `w360dp-h800dp-xxhdpi` (1080×2400; the player `w800dp-h360dp`). New shots:
  clean server screens (TV + phone). The tablet test became `tabletOnboardingBrowseAndSearch` (profiles, home,
  movies, movie and series detail, music, albums, books, search) and `MobilePlaybackLiveUiTest` gained
  `tabletVideoPlayer` and `tabletNowPlayingAudiobookAndSettings` (album, two-column Now Playing, audiobook,
  settings); shared steps are helpers (`videoPlayer`, `playFirstTrackOfTestAlbum`, `openAudiobook`, `openSettings`).
- Fix: Media3 keeps session ids in a static map, so a second test creating `PlaybackService` failed with "Session ID
  must be unique"; the outer rule now destroys the service after each test.
- Fix (test isolation): with `org.gradle.parallel` the TV and phone live tests ran at the same time as the same
  profile on the same items, so the phone's progress snapshot captured the TV player's position and "restored" it
  (Big Buck Demo kept 881 ms of progress; the TV test then saw Resume instead of Play). `:mobile` test tasks now
  `mustRunAfter(":tv:testDebugUnitTest")`; the phone playback test re-restores until a late final write no longer
  changes the progress; the TV music test accepts the hero's Play or Resume. The stray progress on the server was
  reset (movie 19 unwatched, as the tests expect).
- Observed, not fixed: comic pages never decode under Robolectric (TV shows "This page couldn't be loaded", the
  phone a black page), so readers are left out of the gallery; verify on a device. The test library has almost no
  posters, so most cards show the gradient placeholder. On a landscape tablet the Settings column is capped at
  720 dp and left-aligned (by design of the existing screen, looks sparse).

### Verified
`ANTRESOL_TEST_SERVER=1 ./gradlew --no-daemon :core:test :tv:testDebugUnitTest :mobile:testDebugUnitTest assembleDebug`
green (11 live UI tests), `scripts/update-screenshots.sh` green, plus the release/bundle builds above.

### Known gaps
- The release APKs were never installed on a device or emulator; GitHub Actions release/tag jobs never ran.
- Play listing graphics (icon 512, feature graphic, TV banner 1280×720, real-device screenshots) are not made.

## Design fidelity pass (screenshots vs docs/design-ref)

Every gallery shot was compared with the web/iOS reference shots and DESIGN.md; fixes below, gallery re-rendered.

### Shared (`:ui-common`)
- `ArtworkImage`: the title-on-gradient placeholder now sits *under* the image and stays until it loads. Before,
  it was removed on success and Coil's crossfade faded in from the empty dark box, so posters flashed (and many
  gallery shots showed) plain dark tiles. Boxes narrower than 96 dp (queue/track thumbnails, mini player) show
  the title's initial instead of an ellipsised title ("S…", "…").
- `BadgeRow` wraps (FlowRow) instead of cutting badges in narrow cards ("Audio EN RU" became "Audio").

### Phone
- Grids: minimum column 100 dp, so posters are three across on a 360 dp phone as in the reference (104 dp gave
  two huge columns). Shelf cards 140 dp (poster/square) and 124 dp (circle), matching the reference proportion.
- Album page: Add to Playlist and the star moved to the top bar opposite Back (`BackBar`/`DetailHeader`
  `actions`), so Play and Shuffle keep full labels ("Pl…", "Sh…" before). `PlayShuffleRow` lost its now unused
  `trailing` slot.
- Book actions and playlist edit actions use FlowRow: they wrap rather than truncate ("Want t…", "Delete P…"),
  which also covers the longer Russian labels.
- `SegmentedPills` scrolls as a whole from the page gutter to the screen edge (new `gutter` parameter) instead
  of clipping inside its own capsule (Search's "Books" was cut). Pill padding 14 dp.
- Artwork placeholders of Now Playing, the mini player and the queue are seeded by the album title, so they match
  the album's card instead of each song getting another colour.
- Now Playing: Speed and Sleep toggles are plain like the panel toggles until active (they had a stray dark disc).
- A bottom fade behind the mini player and tab bar, so content no longer shows through the bar edges.
- Pill buttons use 14 dp side padding (was 18), so "Перемешать" fits a half-width pill on a 360 dp phone.

### TV
- Search: title, field and scope pills start on the page gutter, aligned with the result rows (the centred
  column did not line up with anything).
- Detail pages: no uniform 30 dp LazyColumn spacing; sections keep 30 dp above them and song/chapter rows sit
  close (tracks were ~65 dp apart).
- Settings no longer dims the tab it was opened from in the top bar (it belongs to the avatar).
- Now-playing chip: the equalizer bars rest at uneven heights and start desynchronised; flat bars read as "…".

### Tests
- `MobilePlaybackLiveUiTest` waits for the Music page's shelves before its shot (it captured the spinner).

### Known gaps (observed, not fixed)
- Robolectric does not move focus into the TV side panels (see the TV live test comment), so the Settings
  quality and Add to Playlist shots show no focused row; on a device the first/selected row takes focus.
- The faint rectangle behind the focused profile circle on TV is how Robolectric draws the tv-material glow; not
  checked on a device.
- Hero/now-playing artwork in some shots is still mid-crossfade (Robolectric clock), showing the placeholder.

## Play listing graphics

- `scripts/render-store-graphics.js` (Playwright/Chromium, Inter font) renders into
  `{mobile,tv}/fastlane/metadata/android/{en-US,ru-RU}/images/`: `icon.png` 512×512 (full-bleed `app-icon.svg`,
  re-encoded as RGBA because Chromium writes opaque PNGs as 24-bit and Play wants 32-bit), `featureGraphic.png`
  1024×500 and, for TV, `tvBanner.png` 1280×720 (gradient + mark + wordmark + localized tagline).
- Screenshots: phone shots are framed 1080×1920 with localized captions (raw 1080×2400 exceeds Play's 2:1 aspect
  limit); tablet (`tenInchScreenshots/`) and TV (`tvScreenshots/`) gallery shots are copied unchanged. Selections
  and captions are lists at the top of the script. Details and caveats in `docs/PLAY_STORE.md` → Graphics.

## Google Play preparation (API 36, real screenshots, version 2)

- **API 36**: `compileSdk`/`targetSdk` 36 in `:tv`, `:mobile` (`:ui-common` compiles against 36). AGP stays 8.7.3:
  it links, dexes and runs R8 against android-36 without problems, so `android.suppressUnsupportedCompileSdk=36`
  silences its "untested API level" warning instead of an AGP/Kotlin bump. Robolectric tests keep their pinned
  `@Config(sdk = 34/35)`.
- API 36 behaviour checked on emulators (phone, tablet, TV): edge to edge was already on (`enableEdgeToEdge`,
  insets per screen) and is correct; the one visible problem was scrolled titles colliding with the transparent
  status bar, fixed with a short status-bar gradient in `MainShell` (not on readers/player). Back handling is all
  `BackHandler` (predictive back works); the player's `sensorLandscape` is ignored on large screens from API 36,
  which is fine (the tablet is landscape anyway, and the player handles any orientation).
- **Version**: every build takes `versionCode` from `antresolVersionCode` in `gradle.properties`, raised once for each
  version, whose Play upload and GitHub release share it (`docs/RELEASE.md`). CI's builds had the run number until 29 December: an app from Play (46) was offered
  each GitHub release (148), which Play did not have.
  `changelogs/2.txt` (copy of 1.txt) in all four locale folders.
- **Store screenshots**: emulator captures (API 36 Google APIs / Android TV images, Pixel 8, Pixel Tablet, TV 1080p)
  of the debug builds signed in to a demo server with open-licensed content, demo-mode status bar; 8 per form factor
  in `docs/store-screenshots/`. `scripts/render-store-graphics.js` turns them into posters with CSS device frames
  (`--screenshots` for posters only). Details in `docs/PLAY_STORE.md` → Graphics. The Robolectric gallery in
  `docs/screenshots` is unchanged and no longer feeds the store.
- Observed, not fixed: the profile picker shows the server as `host:443` for an https address (explicit default port).
- Release AABs for both apps signed with the upload key and verified (`jarsigner -verify`, bundletool: versionCode 2,
  targetSdk 36). The release builds were still not installed on a device.

## Live TV channels («ТВ»)

### `:core`
- `model/Channels.kt`: `Channel`, `ChannelProgram`, `ChannelList`, `ChannelGuide` (editor fields such as
  `rules` are ignored). `AntresolClient.channels()`, `channelGuide(id, hours)`, `openLiveChannel(id)` (fetches a
  media key with ≥ 6 h left, GETs the live playlist so the server starts the encoder and reports 503/403/404 as
  `ApiException`, returns the signed URL). `MediaUrls.liveChannel(id, mk)`.
- `channels/ChannelLogic.kt`: `Channels.sections` (web's `byCategory`), `neighbour` (zap by number, wrapping),
  `progress`, `onAir` (guide → now/next), `showing` (a card moves on to `next` when `now` ended between
  refreshes), `programLine`; `LiveStartPolicy` (503 with `Retry-After` ≤ 5 s = "starting", retried up to 15
  times; everything else shows the server's message).
- `channels/LiveTvSession.kt`: the player's logic without ExoPlayer (`LiveApi`, state flow of channels, current
  channel, guide and `LiveStream` Starting/Ready/Failed; zap, retry, refresh every 30 s, reopen after a player
  error with the same retry budget). Tests: `ChannelLogicTest`, `LiveTvSessionTest`, sample decoding
  (`channels.json`, `channel-guide.json`), client request shapes.

### `:ui-common`
- `playback/LivePlayerViewModel`: ExoPlayer (OkHttp data source, HLS by MIME type) driven by `LiveTvSession`;
  behind-live-window → back to the live edge; a 401 drops the media key; background stops the stream and
  reopens it at the live edge on return. No progress, no HLS keepalive (the live stream has no session).
- `channels/ChannelsViewModel` (shared by both apps; sections, picked section, `onAir`, 30 s refresh while a page
  is started, pull to refresh, keeps data on a failed refresh), `ChannelLogo`/`ChannelLogoBadge` (gradient tile),
  `rememberNowMs`, `programClock`. EN/RU strings `nav_tv`, `tv_*`. `AntresolIcons.ChevronUp/Down` (moved from
  `MobileIcons`). Test `ChannelsViewModelTest`.

### Apps
- TV: `NavTab.Tv` («ТВ») between TV Shows and Music; `ChannelsRoute` → `ui/channels/ChannelsScreen` (title +
  section pills, rows or a 3-column section grid of `ChannelCard`s built on `CardSurface`), `LiveRoute` →
  `ui/player/LivePlayerScreen` (full screen, nav hidden). Up/Down/Channel±/Page± zap; other keys show the
  overlay; the error panel's Try Again takes focus. Audio pauses before live TV.
- Phone: decision as on the web — no sixth tab; `OnAirShelf` on Home after the first shelf, its title opens
  `ChannelsRoute` (pushed page). `player/LivePlayerActivity` (landscape, closes an open video player, pauses
  music, closes on profile switch) + `LivePlayerScreen` (tap = overlay, buttons and vertical swipe zap).

### Verified
- `./gradlew :core:test :ui-common:testDebugUnitTest :tv:testDebugUnitTest :mobile:testDebugUnitTest assembleDebug`.
- On emulators (API 36 Google APIs image; the TV app on a 1920×1080 / 320 dpi D-pad AVD, as no Android TV
  image was installed) against a test server: tab, sections, live playback (frames advance), zapping with
  D-pad and Channel+, wrap from 1 to the last channel, the server's "too many channels" refusal with Try
  Again, Back restoring focus; phone Home shelf, TV page, section, live playback, button and swipe zapping.

### Known gaps
- Not run on a real Android TV image/device (leanback launcher, real remote CH± keys); no Robolectric live UI
  test for the channels screens yet.
- A server keeps a channel's encoder running for a while after the viewer leaves, and allows 3 at once, so
  quick zapping through many channels shows "too many channels" (server behaviour, same on the web).
- The live player has no MediaSession (headset buttons / system now-playing) and no picture-in-picture
  (done in the next round, below).

## Live TV, second round (continue, zap without black, mini-guide, PiP)

### `:core`
- `channels/LastChannel.kt`: `LastChannels` (per server + profile, a `StateFlow` per key) over a
  `LastChannelStorage`; `InMemoryLastChannelStorage` for tests. `Channels.continueWith` (the last
  channel while it is still listed), `Channels.miniGuide` (the current channel's section by number,
  `startIndex` = the channel on; unknown channel → every channel from 0). `LiveTvSession.tune(id)` (the
  guide), `LiveTvState.onAir(nowMs)` (guide first, else the list's now/next), `liveMiniGuide` (the
  channel on screen shows its guide's now/next, the list is up to 30 s older). Tests in
  `LastChannelsTest`, `ChannelLogicTest`, `LiveTvSessionTest`.

### `:ui-common`
- `PrefsLastChannelStorage` (SharedPreferences `last_channels`), `lastChannels(context)`; both apps keep
  one `LastChannels` in their Application. `ChannelsViewModel(lastChannel = …)` exposes `continueChannel`.
- `LivePlayerViewModel(…, lastChannel)`: remembers the channel on its first rendered frame; `tune`,
  `miniGuide`, `awaitingPicture` / `hasPicture`. A switch or reopen now only `stop()`s the player (no
  `clearMediaItems`), and both apps' `VideoSurface(keepLastFrame = true)` set
  `keepContentOnPlayerReset`, so the old frame stays (dimmed 45 % with a spinner) until the new
  channel's first frame. The media item carries metadata (title = programme, artist = channel,
  `MEDIA_TYPE_TV_CHANNEL`), updated in place with `replaceMediaItem` as programmes change.
- `LiveMediaSession.build`: a Media3 session over a `ForwardingPlayer` without seek/skip/speed commands
  and without a duration, so the platform session has no scrubber (verified: actions 17031, no
  ACTION_SEEK_TO). `LiveBadge` («● LIVE»). Strings `tv_continue`, `tv_continue_watching`,
  `tv_next_at_long` («Далее в HH:MM — …»), `tv_guide_hint`, `tv_watching`.

### TV
- `ContinueChannel` (392 dp card + eyebrow, programme title, «● N · name», time, next) first on the page
  and the initial focus. Cards gained the «Next at» line, `width`, `watching` (red dot), `showNext`.
- `LivePlayerScreen`: one bottom banner (logo, «N · name ● LIVE», programme, start–progress–end,
  next, an «OK Channels» hint) sliding in on every switch and on OK, hiding after 5 s; OK with the
  banner up — or Down after OK — opens the mini-guide (section title + 172 dp cards, focus on the
  channel on, OK tunes, Up/Back closes, auto-hides after 15 s idle); Back: guide → banner → leave.
  Channel±/Page±/Media Next/Previous zap everywhere; Up/Down zap when the guide is closed.
  The media session lives while the screen is composed.

### Phone
- `ContinueChannel` on top of the TV page (stacked; side by side from 600 dp). Player: banner at the
  top (back, logo, channel + live, programme, progress, next, up/down buttons), a tap opens it with
  the bottom strip of the section (164 dp cards, a tap tunes), another tap hides; swipes zap as
  before. Picture-in-picture (auto-enter on Android 12+, `onUserLeaveHint` before), overlays hidden in
  PiP, closing the PiP window ends the channel; one live activity at a time, and a video closes it
  (and vice versa). `LocalMediaUrls` is provided in the activity so the strip shows programme art.

### Verified
- `./gradlew :core:test :ui-common:testDebugUnitTest :tv:testDebugUnitTest :mobile:testDebugUnitTest assembleDebug`.
- Emulators (API 36 Google APIs; TV app on a 1920×1080/320 dpi D-pad AVD, phone on a Pixel 8 AVD)
  against a test server: Continue after watching, focus, banner on open and on zap, the held frame
  right after a zap (dimmed, never black), mini-guide open/move/tune, Back order, phone strip, swipe
  zap, picture-in-picture, media session state and metadata (`dumpsys media_session`).

### Known gaps
- Not run on a real Android TV image or device; the emulator image is a phone image (status bar and
  gesture handle visible in captures).
- Other channels' cards in the strip use the 30 s channel list, so with very short programmes a card
  can show a programme that just ended for up to 30 s (the channel on screen uses its guide).
- No PiP actions (channel up/down buttons in the PiP window); headset next/previous don't zap.
- No Robolectric UI test for the new player overlays.

## Live TV: external IPTV channels

- The server merges channels of external IPTV sources into `GET /api/channels` and the guide by
  number (from 100): `external: true`, `stream {url, userAgent, referrer, fallbacks, unsupported}`;
  their programmes have `kind: "external"`, `itemId: 0` (no item page).
- `LiveTvSession` plays them straight from the provider (never the own live route): the stream,
  then the fallbacks in order, skipping ones marked unsupported on `android`/`androidtv`. A source
  that fails before playing hands over at once; one that broke while playing is reopened up to twice.
  When none plays: `LiveStream.Failed(external = true)` («Канал сейчас не открывается»), no automatic
  retry; Try Again starts over, zapping works.
- The server's hidden-address form `/api/channels/live/ext/{id}/{n}` (a 302) gets `?mk=`; provider
  URLs never do. The player loads external streams through a plain `DefaultHttpDataSource`
  (`setUserAgent`, `setDefaultRequestProperties(Referer)`, cross-protocol redirects), never the
  authorised OkHttp client. A URL without an extension is tried as HLS, then as a plain stream.
- Audio/subtitles of an external channel: the stream's own track groups with their labels
  (`ExternalTracks`, duplicates get «(CC)»/«5.1»/a number); the choice is kept per channel in the
  device's preferences (`live_external_tracks`, language + label); default = the profile's language.
- Silent channels (audio the device cannot decode: MP2, AC-3, E-AC-3 on some boxes): the server marks
  such a stream `remuxAudio: true` (primary and each fallback) and gives it `relay`, a path of its own
  that converts the audio to AAC. `StreamSource.viaRelay` (= flag and a relay) makes the session hand
  the player `LiveApi.relayUrl(relay)` (absolute, no `?mk=`) with `LiveStream.Ready.relayed` and
  `viaServer` set and no provider headers (the relay sends them itself). The player opens a relayed
  stream with its own authorised client (`player.setMediaItem`, not the plain data source): the relay's
  playlists link to relay paths without a media key, so the Bearer must go with every request. The
  source's identity (device memory of bad sources, the banner) stays the provider's URL. A server that
  does not send the flag, or a flag without a relay, plays the provider's URL as before. The server
  decides per stream after its first look at the audio (about a second after tune-in): the very first
  play of a never-seen channel can still be silent, a retune after the list reloads takes the relay.
  Tests: `ExternalAudioRelayTest` (JSON fixture `core/src/test/resources/channels/external-audio.json`).
- «ТВ» calls `POST /api/channels/opened` when it opens (at most every 10 minutes) and reloads the list.
- Verified on emulators (phone 360 dp and Pixel 9 Pro XL on API 36, Android TV API 34 image): the three
  demo HLS streams, alternate audio and subtitles, the per-channel memory, a failing channel and
  zapping out of it, the hidden-address form. Fallback order and TV-is-TV are unit-tested
  (`ExternalChannelSessionTest`, `LiveTvNoHistoryTest`).
- Not verified: real providers (User-Agent/Referer requirements, MPEG-TS without extension),
  fallbacks with real duplicate channels; on the TV emulator the Apple «advanced» stream rendered
  zoomed (goldfish decoder), the other two were fine.

## Episode guide on series pages

- `:core`: `AntresolClient.episodeGuide(kind, tmdbId)` (`GET /api/tracking/{kind}/{tmdbId}/episodes`,
  server 0.5.0+, docs/API.md §4.6), models in `model/EpisodeGuide.kt`, and `library/EpisodeGuide`:
  `fetch` (null for anything but a series with a `tmdbId`, for every failure — 404 from the age
  filter, 404/405 from older servers, network, decoding — and after 6 s) and `build`, which merges the
  series detail with the guide into `GuideSeason`s of `GuideEpisode`s (`Downloaded` / `NotDownloaded`
  / `Upcoming`). A library source's `meta.itemId` picks the library card (so title, still, progress,
  watched and the watched toggles stay the library's); a library episode at the same season and number
  also counts as downloaded; library episodes the guide misses are kept; a library source the detail
  does not list becomes a minimal card that still plays. Upcoming = air date after today or none.
  No guide = the library's seasons, unchanged, and no «Скачана» marks.
- `:ui-common`: `EpisodeLabels` (marks, localized air date «21 ноября» / "November 21", the year only
  when it is another year's, «Спецвыпуски» for season 0, the dim levels) and the strings.
- Phone: not-downloaded rows are dimmed without still/Play/watched toggle and tapping one shows «Серии
  нет в медиатеке»; upcoming rows are greyed and not clickable. The season watched toggle shows only
  for seasons the library has, and marks the library season item as before.
- TV: every guide episode is a card in the season row; library ones play on OK and open on hold as
  before. The others stay focusable so the row scrolls to them, but OK does nothing; the hint under
  the row says «Серии нет в медиатеке» / «Ещё не вышла» while one is focused.
- Tests: `EpisodeGuideTest` (states, numbering mismatches, fallback, fetch failures and timeout),
  `SampleDecodingTest.episodeGuide` (`tracking-episodes.json`), `VideoInfoTest` (TV), `EpisodeLabelsTest`
  (phone module, where Robolectric sees the merged resources).
- Not verified on a device or against a live 0.5.0 server.

## TV UI fixes from the owner's TV (keyboard, player focus, icon buttons, Back on panels)

- Text fields over the keyboard: Gboard for TV floats over the middle and bottom of the screen and
  covered the centred server address. `components/TvTextField.kt`: `rememberTvKeyboardOpen()` (the
  root window insets' IME visibility, polled every 150 ms; Compose's `WindowInsets.isImeVisible` is
  useless here, without an edge-to-edge window it says "visible" from the start), with a fallback for
  keyboards that report no IME at all: the field's own OK → `keyboard.show()` counts as open until a
  submit, focus loss or a D-pad key reaching the field. `KeyboardAwarePage` slides the page to the
  top (animated, 40 dp gap) and `WhileNotTyping` folds the logo/avatar/subtitle. Used by the server
  address and the profile password; search and the playlist-name panel already have the field in the
  top third. Addresses and passwords ask for no suggestions: `TYPE_TEXT_FLAG_NO_SUGGESTIONS` is added
  through `InterceptPlatformTextInput` (Compose never sets it; autocorrect off is not enough for Gboard).
- Player controls (`ui/player`): Play/Pause, Audio, Subtitles, Quality (and Next Episode) are round
  glass icon buttons (`PlayerIconButton`, 48 dp; focus = white fill, black glyph, 1.07 scale, glow, the
  name as a caption under the focused one only), like the Apple TV transport bar and the live banner.
  Play is no longer a white "primary" pill, so with focus on the seek bar nothing else looks focused.
  Down from the seek bar goes to Play. `PlayingOverlayContent` is the overlay without the view model.
- Back on side panels: Compose turns an unused Back key into a focus "exit" and counts a cancelled one
  (OptionsPanel's `exit = Cancel`) or a move to a focusable parent (the player's root box) as used, so
  the key never reached the activity's `BackHandler`s: player menus closed only by choosing. Now
  `OptionsPanel` takes Back itself (preview key handler, closes on key-up without choosing, plus its
  own `BackHandler`); every screen already puts focus back on the opener. The player's Back with the
  controls up is taken at the overlay root and hides them in one press (as a key on a focused button it would otherwise go to that focus exit first).
  KeyPanel-style panels (channels, guide, live player) keep focus outside and were not affected.
- Tests: `OptionsPanelBackTest`, `PlayerControlsFocusTest` (fill colours of focused/unfocused buttons,
  captions, D-pad order, Back on a track menu: closed, nothing chosen, focus on the opener, player not
  left), `ServerScreenKeyboardTest` (field in the top third while typing and back, NO_SUGGESTIONS +
  URI variation in the EditorInfo). All with real KEYCODE_BACK events through the window: the old
  tests' `onBackPressed()` path never went through Compose's focus exit.
- Not verified on a real TV: whether Gboard for TV reports IME insets (either way the fallback moves
  the field), and the look of the floating keyboard over the moved page. The TV emulator did not run
  (not enough disk space for its data partition); screenshots are Robolectric renders.

## LAN server discovery and TV sign-in by QR (phone and TV)

Implements the server's client contract for LAN discovery and QR sign-in (server 1.4.0+, the server
side of the same feature: UDP probe on port 8420, mDNS `_antresol._tcp`, `POST /api/auth/pair/*`).

### `:core`
- `discovery/`: `DiscoveryProtocol` (probe bytes, UDP answer parsing with the answer's **source address
  first**, since inside Docker the listed `urls` are container addresses; mDNS TXT parsing, IPv4 only),
  `Sightings.merge` (by server id; a UDP source address stays first), `UdpProbeSource` (3 probes 300 ms
  apart to 255.255.255.255, every interface's subnet broadcast and the last server's address when it is
  a private IPv4 literal, 2 s of answers, repeated every 10 s while collected), `ServerDiscovery` /
  `ServerFinder` (merges sources, confirms each server with `/api/health` on its candidates in order and
  lists only confirmed ones; `searching` for the first 4 s).
- `pairing/`: `PairingFlow` (TV state machine: Starting → Pending(code, url, deadline) → Approved /
  Denied; expired codes and the end of the countdown start a new code by themselves, one last poll
  runs at the deadline so a late approval is not lost; network errors keep polling; 429 waits
  `Retry-After`; a failing `start` is retried every 5 s). The countdown is on the device clock: the
  server's `expiresAt` is trusted only within 6 min of now (TV clocks are often wrong), else 5 min.
  `PairCode` / `PairLink` (QR URL `…/pair?code=&sid=`, or a bare typed code; the host is ignored),
  `QrCodes` (ZXing core encode/decode). `AntresolClient.pairStart/pairPoll/pairLookup/pairApprove/
  pairDeny` (`pairPoll` maps 410 to denied/expired), `SessionManager.deviceInfo()` and
  `signInWithPairing(token, user, serverId)` (stores the token as a normal sign-in).
- Tests: `DiscoveryTest` (parsing, merge, broadcast math, a real UDP round trip on loopback, health
  confirmation and impostors), `PairingTest` (flow with virtual time, request shapes via MockWebServer,
  codes/links, QR round trip, sign-in storage). `PairingIntegrationTest` runs against a real server
  with `ANTRESOL_PAIRING_E2E=<base URL>` (+ `ANTRESOL_PAIRING_E2E_UDP`, `ANTRESOL_PAIRING_E2E_PASSWORD`):
  unicast UDP probe → health → TV pairing flow → phone lookup/approve → TV token works for `/api/me`
  and shows in the devices list. Passed 2026-11-14 against the server branch built locally.

### `:ui-common`
- `discovery/LanDiscovery`: the Android `ServerFinder`: UDP probe + `NsdManager` (resolves one service
  at a time; any NSD failure only ends that source) and a Wi-Fi `MulticastLock` while collected
  (`CHANGE_WIFI_MULTICAST_STATE`, declared here). No location permission.
- `components/QrCodeImage` (black modules on a white rounded tile with a quiet zone, pixel-snapped),
  icons `Phone` and `QrCode`, shared strings for the server list.

### TV
- `ServerScreen(session, finder)`: found servers above the field (glass rows, white when focused; at
  most two rows and a peek, the rest scroll), "Looking…" then a Docker hint when none. The logo folds
  away while servers are listed. Focus moves to the first server found **only if no key was pressed
  yet**. Choosing one fills the field and runs the same `connect()`.
- Profiles: «Sign In with Your Phone» next to «Change Server» opens `PhoneSignInScreen`: a 300 dp QR of
  the contract's `url` verbatim, the code as `ABC 234`, "open host:port/pair and type the code", a
  countdown, New Code after a decline, «Sign In with the Remote» / Back return to the picker. The flow
  is collected with the lifecycle (it stops in the background; on return a new code replaces it).
- The TV's device name is now the system device name (`Settings.Global.DEVICE_NAME`, e.g. «Гостиная»)
  when set, else "Android TV (model)" as before; the approving phone shows it.
- Tests: `LanPairingUiTest` (list states, focus on the first server, D-pad to the field, connect through
  MockWebServer, focus not stolen after a key; QR screen countdown, **the rendered QR decodes back to
  the URL**, renewal after 5 min, approval → signed in; decline → New Code focused → new code; Back).
  `ServerScreenKeyboardTest` waits for the field's focus (it was racing the DataStore read).

### Phone
- `ServerScreen(session, finder)`: a grouped block of found servers above the field.
- Settings → «Sign In a TV» (`PairTvRoute`): CameraX preview + ZXing decoding of the Y plane
  (`QrScanner`), CAMERA asked with a rationale on the screen (Open Settings when permanently denied;
  `camera.any` not required), a "type the code" field, then the device card (name, model, version,
  orange warning when `remote`), the profile (admins: every profile from `/api/profiles`, others: their
  own), Approve / Decline, Done. A QR of another server (`sid` ≠ own) is refused with a message; the
  phone always calls its own server. The approve call sends `userId: 0` for the own profile.
- No app link for `/pair`: the contract defines no scheme and https links per user server cannot be
  verified; the phone camera opens the server's web page instead, which does the same.
- Tests: `LanPairingPhoneUiTest` (server list → connect; admin approves another profile; other-server
  QR refused; typed code; non-admin sends 0; permission rationale; invalid code; decline).

### Libraries
- `com.google.zxing:core` 3.5.3 (Apache-2.0; pure Java, no network) in `:core`.
- `androidx.camera:camera-camera2/-lifecycle/-view` 1.4.1 (Apache-2.0) in `:mobile` only.

### Not verified (needs a real TV/phone)
- Broadcast/multicast reception on real Wi-Fi (some routers and TV boxes drop them), NsdManager on TV
  boxes, the multicast lock's effect, real camera scanning distance/angle of the TV QR, Android 16+
  local-network permission behaviour (not enforced for target SDK 36 yet).

## TV setup by phone (one QR for the server and the sign-in)

2026-11-14: the TV is set up from the phone: one QR carries the server address and the sign-in, the
remote is the fallback. Builds on the server's pairing contract; no server change. The Apple apps
implement the same wire format.

### `:core` (`tvsetup/`)
- `TvSetupLink` (`http://<private IPv4>:<port>/setup?n=<nonce>&v=1`; plain http, private/link-local IPv4
  literal only; `v` absent or `1`), `ScannedTvCode` (setup link or the server's `/pair` link / bare code).
- `SetupNonces`: 128-bit base64url (22 chars), 10 min, one at a time; a POST claims it, a failed POST
  gives it back (the person can fix the address on the same page), a successful one consumes it.
- `TvSetupListener`: hand-written HTTP/1.1 on a `ServerSocket` (one request per connection, Connection:
  close, a request must arrive whole within 10 s, ≤ 8 concurrent, ≤ 3 from one address).
  Clients not on private/link-local/loopback get the socket closed without an answer. Requests to `/setup` per minute: ≤ 10 with the current nonce, without it ≤ 10 from one
  address and ≤ 40 in all (429 `rate_limited`), so one device without the QR cannot keep the phone out. Body
  ≤ 4 KB, no chunked bodies. `GET /setup?n=` → HTML form (ru/en by `Accept-Language`, inline CSS, no
  scripts, CSP, `Referrer-Policy: no-referrer`), wrong nonce → 404 «Код устарел…». `POST /setup`: JSON
  (`n, server, serverId?`) → `200 {code, sid, server, device}` or `{"error": "<code>"}` with the spec's
  statuses; form → `303` to `<server>/pair?code=&sid=` or the form again with the message. After a
  successful answer it runs the handler's commit and closes itself.
- `TvSetupCoordinator` (the TV's handler): `SessionManager.check` (health + setup, same as a typed
  address), `serverId` comparison (409), `pairStart`, answer; commit = `PairingTicket.offer` then
  `SessionManager.use` (state → ChooseProfile). A server that still needs setup answers `422
  not_antresol` (not in the spec's list); the TV's HTML page says "not set up yet".
- `PairingFlow(initial = StartedPairing)`: shows and polls the handed-over code first, no second `start`
  (that would cancel the code the phone is approving). Used once per flow instance.
- `TvSetupSender` (phone POST, 40 s read timeout since the TV checks the server first), `sendTvSetup` (send + sid check) /
  `approveTvCode` (lookup, approve).
- Tests: `TvSetupTest` (links, nonces, validation, JSON contract, listener on loopback incl. rate limit,
  form redirect, error pages; coordinator vs MockWebServer; sender; flow with a handed-over code).
  `TvSetupIntegrationTest` with `ANTRESOL_TVSETUP_E2E=<base URL>` (+ `ANTRESOL_PAIRING_E2E_PASSWORD`):
  TV listener on loopback ← phone POST → real server pair start → phone lookup/approve → TV flow gets the
  token → `/api/me`, devices list, nonce single use. Passed 2026-11-14 against `feat/lan-pairing` built
  locally (fresh data dir, admin created with `POST /api/setup`).

### TV
- `AuthState.NoServer` → `TvSetupScreen` (QR right; title, hint, «Серверы в этой сети», «Ввести адрес
  пультом» left; focus on the button, or on the first server found before any key). «Ввести адрес
  пультом» → the old `ServerScreen`, Back returns. No LAN IPv4 → orange note, no QR.
- Listener lifecycle: `repeatOnLifecycle(STARTED)`; `LocalAddresses.lanIpv4()` (private before
  link-local, eth/wlan first); renewed at nonce expiry; stopped in `finally`.
- `ChooseProfile` → `PhoneSignInScreen` by default (Apple TV layout via `QrScreenLayout`), «Sign In with
  the Remote» → profile picker (Back → QR), «Change Server» on the QR screen. A declined code shows New
  Code under the status on the right. Session-expired notice shows on the QR screen.
- `AntresolTvApp.pairingTicket` carries the started code from the listener to the QR screen.
- Tests: `TvSetupUiTest` (screenshots to `$ANTRESOL_SHOTS_DIR`, default `tv/build/tv-setup-shots`),
  `LanPairingUiTest` / `TvLiveUiTest` adjusted to the new defaults.

### Phone
- The scanner recognises the setup QR → `PairStep.SetupConfirm` («Настроить телевизор»: server =
  the address the phone uses now, profile; admins pick) → POST → sid check → lookup + approve →
  «Готово». If the TV took the server but approve failed, «Повторить» only approves.
- Cleartext to a LAN IP: `android:usesCleartextTraffic="true"` and no network security config in
  `:mobile` (and `:tv`), so plain http to the TV's listener is allowed. Android 16+ local-network
  permission is not enforced for target SDK 36 yet (same open item as discovery).
- Tests: `TvSetupPhoneUiTest`.

### Not verified (needs a real TV/phone)
- The TV's LAN address choice on real boxes (Ethernet + Wi-Fi, VPN interfaces), whether some TV
  firewalls/ROMs block inbound connections to an app port, phone camera scanning of the setup QR, the
  phone browser path (form → 303 → server `/pair` page with its sign-in gate), and the phone on a public
  https address (the TV then uses that address too).

## Owner list 2026-11-15 (TV + phone)

Codes against the server contract of the same date (A `Card.watched`, B `Card.thumb` +
`/api/images/frame/{id}`, C `GET /api/items/{id}/trailers`), built in parallel; verified with
fixtures (`TvShellUiTest` + `tv/src/test/.../fixtures/FakeServer.kt`), not against a live server.

### `:core` / `:ui-common`
- `CardFields.thumb` / `watched` (interface defaults; `Card`, `EpisodeCard` carry both, `ItemDetail`
  `watched`), `CardFields.wideImage` = thumb → backdrop → poster for every 16:9 tile.
  `CastMember.photo`. `TrailerList` / `Trailer` (`appUrl` = `vnd.youtube:<key>`, `webUrl`),
  `AntresolClient.trailers(id)`. Episodes the guide synthesizes get `thumb = /api/images/frame/<id>`.
- `Kind.isBook`, `HomeResponse.withoutBooks()` (the TV apps have no books, as on Apple TV).
- `components/Watched.kt` (`WatchedStyle` alphas, `WatchedMark` eye in a glass circle),
  `components/CastPhoto.kt` (photo over the initials avatar), `AntresolIcons.Eye` / `Trailer`,
  `trailers/Trailers.kt` (fetch, empty on any failure; open the YouTube app, else the https page).
  Strings `action_trailer`, `trailer_choose`, `trailer_teaser`, `trailer_no_app` (en + ru).

### TV
- Trailer pill last in the detail actions (no shift when trailers arrive after the page); one
  trailer opens directly, several open an `OptionsPanel` chooser; no app → a caption.
- Cast row (`detail/CastRow.kt`): focusable round photos with name and character; the cast text
  line in the header is gone.
- Episode tiles and Wide cards use `wideImage`; watched cards and episodes: dimmed artwork
  (`WatchedStyle`, less while focused) and the eye; progress only when not watched.
- Grids (`CardGridScreen`): the scrolling area starts under the nav (`TopNavHeight`, clipped), the
  nav stays up; `EvenColumns` shares the space a fixed column count leaves over between the gaps,
  so both gutters are 48 dp.
- No Books: tab, page, book grids, search scope/tiles/rows and book cards on Home are gone. The
  book detail and audiobook player code stays (an answered request opens it); the comic reader is removed since.
- Settings: the server section (address, version, library, change server), devices and
  `SettingsViewModel` are gone; profile, playback, language and app version remain.
- Tabs (`MainShell`): every tab sits on an empty `ShellRootRoute`, so each tab (Home too) is saved
  and restored the same way. Leaving a tab starts a 5 s timer (`TAB_RESET_MS`); coming back first
  cancels it (state kept), else `clearBackStack(tab)` drops its saved stack and it opens fresh.
  Selecting the current tab pops to its root. Back on a tab root: Home → `moveTaskToBack`, other
  tabs → Home.
- Long press (`HeldKeyGuard`): after a long press opened a page, the rest of the held OK (repeats
  and the release) is swallowed at the shell root once focus has left the long-pressed card, so
  the new page's Play is not clicked by the release.
- Hang (item 6), root cause: two focus faults that together leave the TV with nothing focused and
  the D-pad unable to bring focus back (it looks frozen).
  1. Pages took focus from `LaunchedEffect`s gated only by "the nav has no focus". During Back the
     leaving page stays composed for its fade-out; a detail page whose load finished then (or whose
     focus request was still retrying) pulled focus onto itself and dropped it when it was disposed.
  2. Each page was a `focusRestorer()` group. The restorer keeps the page's last focused child and
     redirects later focus requests inside the page to it, also when that child is gone, so Home
     coming back from a detail page (or a page opening a side panel, e.g. the trailer chooser)
     ended up with no element focused.
  `TvShellUiTest.enteringAndLeavingTheSameSeriesNeverLosesFocus` (OK, then Back at 16…700 ms, item
  answers after 0/120/400 ms; 21 rounds) froze in 5 rounds and showed no focused element in 6 more
  on e9a3d7a; now every round returns to Details.
  Fix: each page gets a gate (`LocalPageCanTakeFocus`) that is true only for the current back stack
  entry, asked on every frame of a focus attempt (`tryRequestFocus(allowed)`,
  `FocusMemory.restore(key, allowed)`); the page is a plain focus group and the nav enters it
  through the page's `FocusMemory` (`LocalFocusMemories`, `PageFocus.enter`); the shell re-enters
  the current page if it has no focus after a transition or loses it later (`ensureFocus`),
  registering each page composition separately (an entry can be composed anew while its old
  composition is disposed). `OptionsPanel` repeats its focus request until focus has arrived.

### Phone
- Same data: `MediaCard` Wide tiles (Continue Watching) use `wideImage`; watched cards dimmed with
  the eye; episode rows show the episode's own still, dimmed when watched; cast photos
  (`CastPhoto`) with initials as the fallback; a trailer icon button beside Play (a pill in the
  actions row when there is nothing to play): one trailer opens YouTube, several open
  `TrailerSheet`; no app → snackbar.
- Already there, unchanged: long press on a Continue Watching card opens its page. Phone Settings
  keep the server and devices sections (the owner's item 8 is about the TVs; the phone is where a TV
  is signed in) and Books stay on the phone.
- Tests: `PhoneOwnerListUiTest` (fixture copy in `mobile/src/test/.../fixtures/FakeServer.kt`),
  screenshots `mobile/build/screenshots/owner-phone-*.png`. The trailer sheet is a separate window
  that the decor-view screenshot does not capture; the test selects its row and checks the intent.

### Follow-up: cast photos on TV, busy frames
- Cast photos on TV: the TV image loader sends the photo's absolute URL with the Bearer header
  (`TvShellUiTest` asserts the header on `/api/images/cast/…`) and the photo replaces the initials
  (`CastPhoto` now hides the initials once loaded). Earlier TV screenshots showed initials for two
  test-only reasons: Coil's process-wide loader came from an earlier test's application (no token),
  and Robolectric draws no animation frames, so a first load stayed at the crossfade's empty start.
  Both UI tests now install the app's own loader without crossfade.
- `/api/images/frame/{id}` may answer 503 + Retry-After while busy: `ArtworkImage(fallbackUrl)`
  shows the backdrop (else poster, `CardFields.wideFallback`) on any error, and a later visit asks
  for the frame again (Coil does not cache failures). `TvShellUiTest.busyFramesFallBackToTheBackdropAndAreRetried`.

## Trailers inside the app (owner, 2026-11-15)

Owner: a trailer plays inside Antresol, not in another app. Server contract (vault
`fix/trailers-inapp`): each trailer may carry `play` (`/api/trailers/<key>/play`); `POST` it and
the server answers `{"url","durationMs"}` (a cached MP4 signed with `mk`), `503` + Retry-After
while busy, `502` with a translated message when the fetch failed, `404` for an unknown key.

- core: `Trailer.play` / `playsInApp`, `TrailerPlay`, `AntresolClient.trailerPlay(play)` (90 s read
  timeout: the first fetch can take a minute), `playback/TrailerPlayback.open`: 503 asked again
  after Retry-After (default 2 s, 0.5–10 s) until 90 s have passed on the clock,
  the requests included, then `TrailerBusyException`;
  404 → `TrailerUnavailableException`; 502 thrown as is (the server's message is shown).
- ui-common `trailers/`: `Trailers.howToPlay` → `Player` (has `play`), `Embed` (no `play`: public
  servers, trailers off), `External` (no WebView on the device: the old YouTube app / browser
  intent, last resort). `TrailerPlayerViewModel` (the films' ExoPlayer via `buildVideoPlayer`, no
  progress, no Continue Watching, no next episode). `TrailerEmbed` + `TrailerEmbedView`: the
  official IFrame player in a WebView, page loaded with `loadDataWithBaseURL("https://www.youtube.com/")`
  so the embed gets a referrer (error 153 otherwise), player host `youtube-nocookie.com`,
  `origin` set, autoplay without a gesture, a JS bridge for playing/ended/errors, `antresolToggle()`
  for play/pause; the WebView is destroyed with the screen.
- TV: `TrailerRoute(play, key, name)` full screen (nav hidden) → `TrailerPlayerScreen` (the name
  and a spinner, then the film player's transport without menus; Back leaves at once) or
  `TrailerEmbedScreen` (OK toggles through the IFrame API). Errors: `ErrorView` with «Повторить».
- Phone: `TrailerPlayerActivity` (landscape, bars hidden, no picture-in-picture) with the same two
  screens in `player/TrailerPlayerScreen.kt`.
- Tests: both FakeServers answer `POST /api/trailers/{key}/play` (ready, busy once, 502) and serve
  `src/test/resources/trailer-sample.mp4` (30 s, 160x90, 9 KB); `TvShellUiTest` and
  `PhoneOwnerListUiTest` cover own player (loading after a 503, playing), error + retry, and the
  embedded page (HTML, base URL, settings, bridge, toggle, destroy). Not verified: the embedded
  player on a real device (Robolectric draws no WebView content), and real video frames.


## Review pass 2: bugs, duplicates between the apps, dead code (2026-11-16)

From the duplication review (`AS-n`). Nothing here was run on a device.

- Bugs: the TV live player's audio panel is as long as the rows it draws; the guide is asked for
  once on opening (`showView`), the phone asks for a failed guide page again while scrolling near
  the end, TV guide focus requesters are keyed by channel + programme; the TV comic reader's last
  save is a tracked pending write and `DetailViewModel` re-reads on `PendingWrites.completions`;
  `TrailerEmbedView` pauses the player and the WebView on stop (`LifecycleStartEffect`); phone
  audio reports a 401 from the stream (`PlaybackException.isUnauthorized`, checked in the service:
  the HTTP status does not cross the MediaSession); `attempt {}` (`core/api/Attempt.kt`) replaces
  `runCatching` around suspend calls; overlapping optimistic toggles on the phone go through
  `LoadViewModel.optimistic` (back to the value before the first, then a re-read); the TV's server
  screens no longer read an HTTP error as «Can't reach the server».
- Shared now: `LoadState` / `load` / `userMessage` / `LoadViewModel` (`ui-common`, package
  `app.antresol.ui`; one 429 rule: a bare «HTTP 429» is «Too many attempts», a server sentence gets
  «Try again in N s» when the server sent Retry-After); `ServerConnectState` (`ui/onboarding/`) for
  the phone's and the TV's two connect screens; `buildAudioPlayer`; `playerMenu()` + `MenuOption` +
  `PlayerMenu` + `qualityLabel` (`ui/playback/PlayerMenus.kt`); `PageProgressSaver`
  (`core/reading/`) for the three readers; `HomeContent` (`core/model/`, the TV passes
  `home.withoutBooks()`); `kindLabel`; `Kind.VIDEO`; `MediaUrls.hostPort`; the guide's
  `LocalMinuteWidth` / `minutesToDp` / `stickyLabel` (`ui/channels/GuideScale.kt`); 13 strings both
  apps spelled the same.
- Tests: one `FakeServer` and `trailer-sample.mp4` in `test-fixtures/`, added to both apps' unit
  tests by the root `build.gradle.kts` as a **java** source dir (the Kotlin plugin overwrites an
  Android source set's `kotlin` dirs with its own, so `kotlin.srcDir` is silently dropped).
- `HeldKeyGuard`: a first key-down (repeat 0) is a new press: it ends the guard and is never
  swallowed. The release of the held OK is lost when it arrives while the opened page has nothing
  focused (no key handler sees it); the guard then stayed armed and ate the next OK. That is also
  why `TvShellUiTest`'s trailer-chooser tests failed on a busy machine (also on 7484bda, before
  this pass). `HeldKeyGuardTest`.
- Verified: `./gradlew :core:test :ui-common:testDebugUnitTest :tv:testDebugUnitTest
  :mobile:testDebugUnitTest assembleDebug` green: core 224 (9 skipped), ui-common 28, tv 41,
  mobile 45.
- Left alone on purpose: the other TV focus timers (AS-26), paged sources and grid sources (the two
  apps' sort labels, playlist cards and paging differ), the detail models, profile sign-in,
  rulers/timelines/blocks of the guide (each app's own `Text`, sizes and focus or touch).


## Review pass 3: first run on an emulator, leftovers (2026-11-17)

There are no instrumented tests in this repo (no `androidTest` source set): every UI test is
Robolectric, in the unit-test tasks. «On a device» here means the release APKs driven by hand.

- How it was run: `:mobile:assembleRelease :tv:assembleRelease` (R8, unsigned without the keystore;
  `verifyReleaseSerialization` OK), signed with the debug key (`apksigner`), installed in headless
  emulators (phone: API 36 google_apis arm64, Pixel 6; TV: API 34 android-tv arm64, 1080p; both
  `-gpu swiftshader_indirect -memory 2048`), against a throwaway Python port of `FakeServer` on
  `10.0.2.2` with channels, an EPG and the 30 s test clip as every file (`/api/play` → direct).
  Driven with `adb shell input`, read with `uiautomator dump` and `screencap`. The server screen
  finds the real servers of the LAN through the emulator's NAT: type the fake address.
- An emulator quirk, not the app: after the landscape player the launcher/Home stay landscape,
  because the system rewrites `user_rotation` when rotation is locked.
- What ran (release builds): phone — server screen, profiles, password, Home, grids, film page,
  channels, guide, film player to the end with the Up Next panel and its Cancel, system Back out of
  the players, trailer chooser, landscape, font scale 1.3; TV — setup and typed address, sign-in
  with the remote, Home, grid, film page, player (Previous and Stop keys), channels, guide. No
  crash in either app. The embedded YouTube trailer loaded its frame and then reported a player
  error on the emulator (software GPU), so the embed itself is still not seen playing anywhere.
- Found there, fixed: a `PrimaryPillButton` that became enabled lost its white fill («Sign In» after
  the first letter of the password; debug and release alike). `Modifier.alpha(1f)` is no modifier,
  so the chain changed; the pill now has a `graphicsLayer` that is always present. Robolectric
  never showed it: keep such a state change in mind for anything that swaps `alpha()` in and out.
- PDF reader (AP-14): `pdfRenderSize` caps a page at 4 MP (the shape kept), `PdfDocument` keeps the
  last three rendered pages (not recycled on eviction: a page on screen may draw one). Page sizes
  are still read on opening.
- `compose_stability.conf` (AP-21): `app.antresol.core.model.*` is stable for the three Compose
  modules. A promise: the package holds immutable values only. Checked once with the compiler
  report (`reportsDestination`): `stable card: Card`.
- TV `FocusRequesters` (AP-23): requesters counted by the elements using them
  (`Modifier.focusRequester(requesters, key)`), dropped with the last one; `FocusMemory` and the
  guide use it. The channel list's `rowFocus` is one per channel and stays a map.
- Tile artwork (`FITS_BOX`) asks for the larger side of a cropped tile
  (`MediaUrls.neededTileWidth`): exact for a square cover in a poster tile, one step more than
  needed for a poster.
- Phone: `GlassTextField` is named by its placeholder for TalkBack, `FormError` is a polite live
  region (AU-12; autofill needs Compose 1.8's `ContentType`, the BOM here is 1.7); the seek slider
  says «12:34 of 1:02:00» (AU-10); Back handlers that repeated the system's Back are gone, the
  live player's is on only with something open (AU-15); detail pages pull to refresh (AU-13).
- TV film player: Stop leaves, Previous starts again (`mediaKeyAction`, AU-23). The embedded
  trailer's WebView refuses main-frame navigations (AS-6).
- Looked at and left: AP-22 (nothing left: `ShelvesViewModel` is a `LoadViewModel`, whose `reload`
  cancels the running job; `VideoSession.open`'s catch only matters for a cancelled caller and its
  callers already stop the detached session); Coil's memory cache on `onTrimMemory` (Coil 2 does it
  itself: its `SystemCallbacks` trims the cache); AU-10's height and AU-9 (the Slider's own touch
  node is 16 dp whatever height is set outside, and Compose stretches a small clickable to 48 dp
  when hit-testing: the 44 dp player buttons report 48 dp bounds on the emulator; making the boxes
  48 dp would move every header); AP-25 (the keyboard poll: the replacement cannot be tried on the
  TV keyboards that report no insets); AU-22 (moves every page's top padding); the remote's Search
  key (needs the shell's focus logic); AU-27 (no count strings to pluralise yet).
- Verified on the final tree: `./gradlew :core:test :ui-common:testDebugUnitTest
  :tv:testDebugUnitTest :mobile:testDebugUnitTest assembleDebug :mobile:assembleRelease
  :tv:assembleRelease` green: core 225 (9 skipped), ui-common 28, tv 48, mobile 52; R8 keeps the
  serializers (109 and 107 classes); unsigned release APKs 4.72 MB (phone) and 3.71 MB (TV).
- Not verified: a real phone or TV; TalkBack itself (the semantics were read with `uiautomator`
  and in tests); the PDF reader and the comic readers (the fake library has no books); music;
  a live channel playing; predictive-back previews; the TV keyboard.

## Review pass 4: the guide's page seams, landscape, the trailer embed, the branch review (2026-11-17)

- `scripts/fake-server.py` (README, «Building») replaces the throwaway port of pass 3: the tests'
  `FakeServer` answers plus eight channels and a guide. One schedule per channel for the day, cut
  into pages by a copy of the server's `epgGrid` (`Store.Range` + `programs()`: the entries that
  overlap the window, the files of one title joined, the id of the first entry IN THE WINDOW).
  Channel 1 shows only films in two files; channels 2 and 5 have a transparent logo; the series has
  a transparent `logo`; an image asked for with `?w=` comes on black, as the server's JPEG copies do.
- The guide's overlap (pass 3, t12): not the placement. With that fixture, base 65d144d and the
  branch draw every ordinary row right over three pages, down and back (one origin, one minute
  width; the composed window only filters). Pass 3's fixture made the picture. But the server does
  send overlapping programmes at a page seam for a title in several files: page 1 `1-40`
  9:20–11:00, page 2 `1-41` 10:10–11:00 (drawn over it), and where the seam is in the first file,
  the same id twice with two ends (the short one was kept: a hole). Both on base and branch, TV and
  phone. `Epg.joined`: one programme per start (the longer), a title's overlapping parts joined, a
  repeat (starts where the first showing ends) left alone; `Epg.key` for merge, blocks and focus.
  A seam exactly between two files still gives two blocks of one title (nothing tells it from a
  repeat). The server could send whole programmes instead; not touched here.
- Phone landscape (AU-2): the side insets moved from the NavHost to the pages (`padded<Route>`);
  Home and the detail pages pad their list (`pageListPadding`) and their header spans it again
  (`fullBleed(insets)`) with its own content padded. The short hero ends above the navigation area,
  so Play/Details end clear of the tab bar instead of touching it. On a detail page the bar
  lies over the buttons at the top of the scroll, as it lies over any content; the list has the
  bar's height as bottom padding. The embedded trailer's WebView keeps its safe-drawing padding.
- Embedded trailer: never played because the page was loaded under `https://www.youtube.com`:
  the embed answers «Error code: 152 - 4», `PLAYABILITY_ERROR_CODE_EMBEDDER_IDENTITY_DENIED` (seen
  with the same Referer from the host; the app showed «This video can't be played right now»).
  Under `https://<application id>` (YouTube API Services, Required Minimum Functionality: API
  Client Identity; the Apple apps do the same) it plays in the phone emulator (`-gpu host`). The
  console still logs the IFrame API's `postMessage` origin warnings while the frame loads; harmless.
- Images with transparency: the apps draw neither title logos nor picture avatars (`Card.logo` is
  parsed and unused); the channel logo was never sized, but only by the shape of its URL. It now
  says so (`AntresolImageLoader.TRANSPARENT`). Any logo added later must do the same.
- From the branch review (`RV-n`): optimistic writes keep the accepted change without the re-read
  (RV-3); the small video buffer only at ≤ 2 GB or `isLowRamDevice`, a third of the heap, 32–64 MB
  (RV-5); a failed guide page waits 3 s (RV-8); 429 with the wait time (RV-10; the test is in `:tv`,
  `:ui-common`'s unit tests have no resources); PDF pages capped by an eighth of the heap, at
  least 4 MP, those of a zoomed screen drawn again for its zoom (RV-7); `FocusRequesters.tryRequestFocus(key)` looks
  the requester up on every frame and drops one nobody used (RV-4); a trailer left while loading
  is dropped and loaded again on return, since `autoplay` starts it whatever the page's scripts do
  (RV-2); the trailer keeps the screen on while playing or buffering only (RV-9); an episode's
  poster may be its 16:9 still, so in a tall tile it is asked for at its cut width
  (`MediaUrls.artworkFitsTile`, RV-6).
- Not verified: RV-2, RV-4, RV-5, RV-7, RV-9 on a device (tests only); the trailer on the TV
  emulator and on a real device; a real server's guide with a film in several files; RTL.
- Verified on the final tree: `./gradlew :core:test :ui-common:testDebugUnitTest
  :tv:testDebugUnitTest :mobile:testDebugUnitTest assembleDebug :mobile:assembleRelease
  :tv:assembleRelease` green: core 228 (9 skipped), ui-common 34, tv 51, mobile 53; R8 keeps the
  serializers (109 and 107 classes). The guide, landscape, logos and the trailer were driven in the
  emulators with debug builds (TV API 34, phone API 36).

## Review pass 5: the delta review's findings (2026-11-17)

- Video buffer (D-1): a third of `memoryClass` on every device (the buffer is `byte[]` in the Java
  heap whatever RAM the device has), at least 16 MB, ExoPlayer's default from a 414 MB heap on, at
  most 64 MB on a low-RAM device. 48 → 16 MB, 64 → 21, 128 → 42, 192 → 64, 256 → 85, 512 → default
  138; at 80 Mbit/s that is 1.7 / 2.2 / 4.4 / 6.7 / 8.9 / 14 s.
- Guide merge (D-2): the server numbers a rebuilt schedule on from the last entry kept, so ids
  come again (`builder.go`, `extras.go`: `DELETE … WHERE seq >= ?`). The newer page wins: for one
  key or one start its copy stays, what the rows had inside its window is dropped, a library title
  across the seam ends where the newer page's begins. One block per key by construction. What the
  older page showed before the seam stays as it was (stale after a rebuild; where an id was used
  again, a hole): only reloading the guide would correct it.
- A film in several files shown back to back (D-9): the page that starts inside showing 2 gets its
  last files joined with the first of showing 3. A continuation exactly as long as the programme
  it continues is taken for that (the same files, rotated): showing 2 keeps its end, showing 3 is
  two blocks. It cannot be told from a single-file film moved by a rebuild to an overlapping time,
  or from a film in three files whose first and last are equally long: the server would have to
  send whole programmes (or the showing's first entry, seq or start, with each programme).
- A guide page that failed (D-3) is asked for again by its own job (3 s, 6 s, … 30 s) while a page
  shows the channels, and by `startRefreshing` after that.
- Optimistic changes must be absolute (D-4): `LoadViewModel.optimistic` replays the accepted ones
  on the value before all of them.
- PDF (D-7): a page may take an eighth of the heap (A4 at 2400 px, 32.6 MB, from 256 MB), the
  rendered pages kept are what fits a quarter of it (1–3).
- `scripts/fake-server.py`: port 8421 (8420 is the live tests'), the schedule's day fixed for the
  run, `--rebuild-after N` rebuilds the schedule after the Nth guide page.
- Embedded trailer on the phone: nothing of ours over the player (YouTube's embed rules). The back
  button has a 56 dp strip inside the safe area: beside the player when the window is wider than
  tall, above it otherwise (a tablet; the activity is `sensorLandscape` on a phone). The player is
  16:9 in what is left: in a wider WebView the embed lays its controls out over the whole frame and
  cuts them at the picture's edge (the link and full-screen buttons came out halved); the WebView
  itself never cut anything. The TV's screen is 16:9 and draws nothing over the player.
- Found on the way: `NoticeSnackbar` / `PlaylistNoticeSnackbar` never showed anything. They showed
  the snackbar inside a `LaunchedEffect` keyed by the notice and cleared the notice first, which
  restarted the effect. A refused toggle was undone silently, since the first phone commits; no
  test looked for the text. Now shown from the page's scope.
- Driven in the emulators (fake server): TV debug build, the guide with `--rebuild-after 1`: Right
  and Left pass through a row across the rebuilt seam, no overlaps, a hole where an id came again;
  the embedded trailer plays on the TV emulator (`-gpu host`). Phone RELEASE build (R8): server
  screen, profile, Home, a film's page, the server-played trailer in the app's player, the embedded
  trailer, the guide with a second page. Phone debug build: the embedded trailer in both landscape
  orientations and upright in a tablet-sized window, the detail snackbar on a 600 dp wide landscape
  window. The fake server answers 404 to `/api/play`, so the film player itself was not driven.
- Not verified: D-1 and D-7 on a device with a small heap (tests only); D-3 on a phone with the
  network cut; a real server's rebuild; a real TV or phone.

## Review pass 6: the second delta review's findings (2026-11-17)

- The guide merge (E-1, E-4, E-5) was patched three times and each review found another wrong
  case: `Epg.joined` rebuilt the schedule from the programmes' lengths. It is gone. `Epg.mergedRow`
  goes by how the app pages (forward only, each window starts where the one before ended; a reload
  starts from nothing) and how the server answers (`Store.Range` is `end > from AND start < to`;
  `programs()` joins a title's files only inside the window and ends a programme where its first
  file comes again):
  1. The page is the truth from `cut` on (the earlier of its `from` and its first programme's
     start): every known programme that starts at or after `cut` goes, and one whose key the page
     gives. No page programme is dropped or joined with another of the page.
  2. A library row's programme still on when the page's first one starts: the same title, the
     page's starting before `from` → one programme cut by the seam, extended to the page copy's end
     under its own key; any other → it ends at `cut`. The same title starting AT `from` is not a
     continuation (the entry the rows had across the seam is not in the page: a rebuild).
  3. External rows: replaced by start from `cut` on, never joined or cut.
  4. An empty row says nothing. 5. One programme per key (`check` in the function).
  Known limits, all shown as two blocks of one title side by side rather than an invented one:
  a seam exactly between two files; a film repeated back to back with the seam in a later file
  (the page then starts with «end of this showing + beginning of the next»: the known showing keeps
  its end, the page's programme starts there); a page that ends inside the film (never with 6 h
  pages). A title moved by a rebuild to a start before the seam and still overlapping its old
  place gives the same answers as a film cut in its second file: one block (stale start). What an
  older page showed before `cut` stays (stale after a rebuild; a hole where its id was used again).
  The server could end all of this by sending whole programmes or each programme's first entry.
- The guide's retry (E-2, E-3): five requests for a page (0, 3, 9, 21, 45 s), then it waits for
  the next call (a scroll position, a key) or `startRefreshing`. `loadMoreGuide(explicit = true)`
  (Right at the guide's end on the TV) ends the pause: asked for 1 s after the failure at the
  earliest (a held key), pauses and count start over. Scroll positions are still ignored in a pause.
- `ItemDetailViewModelTest` (E-6): three taps (on, off, on), both «on» refused: the page ends on
  «off», not what it showed after the last tap; the waits fail when they give up; the page's
  coroutines run on one thread and no write is answered before all three arrived (no race on the
  counter, no sleeps for the order).
- Embedded trailer (E-7): the page's reports carry the number of their load and the page says
  that it runs (`onPage`) before anything else; a failed load before that, or a report of an
  earlier load, is the dropped page's. Chromium's timing itself was not seen (unit test only).
- Snackbars (E-8): `NoticeSnackbars` shows a sentence that is showing or waiting anew in its place.
- Video buffer (E-9), from the Media3 1.5.1 sources: the stall is real (`DefaultLoadControl`
  `shouldContinueLoading`: target allocated and `prioritizeTimeOverSizeThresholds` off → no
  loading whatever is buffered; `ExoPlayerImplInternal`: not loading, under 0.5 s buffered,
  renderers not ready for 4 s → «Playback stuck buffering and not loading»). It needs a track
  without a sample in the first `target` bytes. MP4 cannot: `Mp4Extractor` reads no track more than
  10 MB ahead (`MAXIMUM_READ_AHEAD_BYTES_STREAM`), under the 16 MB floor. Matroska has no such
  bound, so no floor is «enough»: 16 MB is 1.6 s of skew at 80 Mbit/s (32 MB was 3.2 s, the default
  138 MB is 13.8 s). The floor stays; the comment and a test say it must stay above 10 MB.
- The guides' ruler: a time that begins left of the visible edge was cut by the channel column
  («AM» of «4:30 AM»; the phone's ruler did the same). It is not drawn until it fits.
- Checked: the required Gradle line (core 241 tests, 9 skipped; ui-common 42; tv 54; mobile 61).
  TV emulator (API 34) with `scripts/fake-server.py`: Right across three seams and Left back, the
  blocks read from the accessibility tree: per channel ordered, no overlap, no hole, and every
  programme of one 24 h window of the server present as one block (the seam inside a film's first
  and second file included). With `--rebuild-after 1` the same from the second page's first
  programme on, the stale stretch before it ending where the page's programme begins. The ruler's
  first time is not drawn while cut. Not verified: E-7 with Chromium's real timing, E-8 on a phone,
  the phone guide, a real server's rebuild, a real TV.

## TV home screen: Watch Next and the «Antresol» channel (tester item 28, 2026-11-19)

Nothing of Antresol showed on the Google TV / Android TV home screen (tvOS has Top Shelf). Built in
`tv/src/main/kotlin/app/antresol/tv/homechannels/`, androidx.tvprovider 1.1.0 + WorkManager 2.10.5.

- What: Watch Next gets the `continue` shelf of `GET /api/home` (started videos → `WATCH_NEXT_TYPE_CONTINUE` with
  position and length from `GET /api/progress/{id}`; next-up episodes, which have no progress → `..._NEXT`; at most
  10). One preview channel «Antresol» (`PreviewChannelHelper`) gets recent movies and new series interleaved, minus
  watched titles, titles with no poster and what is already continuing (at most 20). The server's lists are used as
  they come (kid limits, «Отдельная история» are resolved by it).
- Why the pictures go through our own provider: the launcher has no login and the server's images need the Bearer
  header (`?mk=` is refused for images). The app fetches each picture, shrinks it (≤ 960 px, JPEG), keeps it in
  `filesDir/tv-home` for 7 days (not `cacheDir`: the system may empty that while the launcher still holds the addresses; `retain` keeps only what a program shows) and `HomeArtworkProvider` (`{package}.homeart`, read only) serves exactly those
  files; a file's name is SHA-256(install secret + server path), so only someone who read it from the TV provider
  can ask for it. A Watch Next tile whose picture cannot be had shows `tv_banner`; a channel tile is skipped.
- Diff: each program's internal provider id is `{wn|ch}:{serverId}:{userId}:{kind}:{id}` and its first internal flag a
  64-bit FNV digest of everything shown ([ProgramSpec.fingerprint]); a run adds, updates (by digest) and removes. A
  changed Watch Next row is rewritten whole, because that row is ordered by last-engagement time (`now - rank` min). A
  tile the user dismissed stays in the provider (hidden) and is only updated, so it does not come back.
- When: app start (≤ every 5 min), after a player's final progress write (`PendingWrites.completions`), profile
  change / sign-out, and a 30-minute periodic WorkManager job (network required). Nobody signed in: the one run that
  notices removes the programs and cancels the periodic job; no request is made. The channel is created by the first
  run; the activity then asks once (`TvContractCompat.requestChannelBrowsable`, from the foreground) and never again.
- Deep links (`MainActivity`, exported VIEW filter, not BROWSABLE): `antresol://play/{id}?u={userId}` →
  `PlayerRoute(id, Resume)` (the player continues from the server's saved position), `antresol://title/{kind}/{id}?u=`
  → the detail page. `u` is the profile that published the tile; a link of another profile is ignored, and so is a
  link older than 60 s. An open player/trailer/channel/reader is closed first. Every program's address also carries
  `&n={nonce}`, a random 128-bit string of the install (`HomeChannelPrefs.linkNonce`, in the app's prefs, part of the
  program fingerprint); `HomeLinks.parse` ignores a link without it (constant-time compare), because the activity is
  exported and any app could start `antresol://play/{id}?u=1` (`u` is a guessable small number). The 60 s check stays,
  but only for staleness (a link that arrived while nobody was signed in must not fire at the next sign-in): its time
  is taken when the activity receives the link, so it is not a defence against forged links; the nonce is.
- No TV provider (some boxes, e.g. certain Fire OS builds): `HomeSync` asks `TvProviderStore.available()` (the
  `android.media` TV authority, resolved once) first and returns `Unsupported`: no request to the server, no pictures,
  no periodic job (an existing one is cancelled). A picture that cannot be written (full disk) is skipped like one that
  cannot be fetched (Watch Next shows `tv_banner`, the channel leaves it out); it does not fail the run.
- Permissions: nothing declared by us. The library's manifest merges in `WRITE_EPG_DATA` (normal, install time, no Play
  Console declaration; the provider enforces it on writes, so it is needed despite the brief) and WorkManager's
  `ACCESS_NETWORK_STATE`; `READ_EPG_DATA` (also the library's) is kept: the app queries its own rows, and removing it
  gained nothing and could break the syncs. No new foreground-service permission.
- Not verified on a device (no TV or emulator was available to this run): the provider writes (`PreviewChannelHelper`
  against the real TvProvider), the launcher drawing the content:// pictures, the one-time browsable dialog, a tile
  opening the app. Unit tests cover the mapping, the diff and the whole run against an in-memory provider, the
  deep links against the manifest, the picture cache and provider. Checked by hand: see the README's adb line.

## Addon ways (`x/app`)

The apps show what the server's addons offer, by the protocol in docs/API.md section 13; no addon id is in the code.

- `:core`: models (`model/Ways.kt`), the calls on `AntresolClient`, `ways/AddonWays` (discovery: `GET /api/addons/web`,
  then `x/app` of each, sorted by id; `WaysCatalog` keeps it per (server, token) and `invalidate()` resets it, as Home's
  pull to refresh does; `refresh()` asks again and tells the open pages; an answer with an addon that is not up is asked
  again by the next `get()`), `ways/WaysController` (the offer for one title, the state poll every 5 s while a keep way is
  active, a quick run, the choice as a `WayPicker` of steps with back, the outcome `Play`/`Done`/`Failed`),
  `ways/WayPlayback` (the input player's `VideoApi`/`PlaybackApi`, the 202 wait, the addon's own progress API, and
  `WayTicket`, a short token that hands a playback to the player screen; `WayCallText`, a run as text for its saved state).
- `:ui-common`: `VideoPlayerViewModel(way = ...)` plays a way. An input is a `VideoSession` over
  `/api/play/input/{id}` (caps, tracks, quality, recovery as for a file); a direct stream is a plain URL with `?mk=`
  that reports to `x/app/progress` and closes its session; a 410 runs the way again with `refresh`.
- Phone and TV: the ways on the detail page (`VideoDetailScreen`, `DetailScreen`), the episode menus, the step sheet /
  panel, the title page (`TitleRoute`, the detail screens with item id 0), the addons' sections of Search.
- Decisions: on a watch way a tap is `quick` (a `pick` answer opens the choice); a keep
  way always opens the choice (`WaysController.start`), as the web's «Скачать» does; an episode in the library counts as `inside` and one not in it as `outside` for the `scope`; the
  state text shows also once a keep way is done; TV has no pull to refresh, so its ways are asked again on a new sign-in or app start.
- TV page (`DetailScreen`): the main button of a title nothing of the library plays is «Play» (not the first way's
  label) and runs the way remembered for the title (`WayDefaults`, `DeviceWayDefaults` on the device, key
  `kind/tmdbId`; the first way while none) with a quick run; a chevron button beside it (`ways-more`; hold OK on
  Play too) opens the menu: a row per watch way with its short line (`AddonWay.hint`, else a neutral one by the
  icon), the default ticked; a row makes that way the title's default and runs it; under a line «Audio & quality…»
  opens the step choice of the ticked way. A library title has the chevron beside its own Play. An episode's tile
  is its «Play»: OK on one not in the library runs the title's way for it (as `forEpisode` allows), hold OK opens the
  same menu (with «Open Episode Page» first). An episode not in the library that has ways is not dimmed (`EpisodeLabels.alpha(state, playable)`,
  phone rows and TV tiles alike); one still to air stays greyed. The old «More ways to watch» pill and the hold-to-choose hint are gone.
- Busy is keyed by way and subject (`WayRun`: way key, title, season, episode): only the button of the run shows
  «Opening…» (a tile for an episode); the other buttons wait (one run at a time) but do not spin.
- Player: a stream the addon serves (`play`) lists qualities in the quality menu when its answer has two or more and
  a `ref`; a pick runs the way again with the `ref`, the `quality` and the position (`VideoPlayerViewModel.reopenDirect`,
  mirrors the iPhone app). A stream whose answer lists no audio or subtitles shows the stream's own tracks
  (`OwnTracks`, ExoPlayer's groups). A stream made by a way carries its run (`WayPlayback.call`): the audio menu then
  ends with «Audio & source…», which opens the way's step choice over the player (the picker of the player's own
  `WaysController`) and replaces the stream where the video is (`switchWay`). Phone: the same rows through the shared
  `playerMenu`, the picker in a `WayStepSheet`.
- Tests: `PhoneWaysUiTest`, `TvWaysUiTest` (the fake server speaks the protocol with `FakeServer.addons`; `secondWay`,
  `searchSeries`, `runDelayMs` and `wayQualities` shape it), `core/.../ways/*`, `OwnTracksTest`, `DeviceWayDefaultsTest`. `scripts/fake-server.py --addons` is the same for a device.
- Trailers: the web lists at most three per item and plays one without `play` in the embedded player; the apps did the
  latter already and now cap the list at three too (`Trailers.MAX_TRAILERS`).
- Search (phone and TV): the addons' title searches run beside `/api/search` and add one section each after the library's
  (a title that is not in the library opens its page, `TitleRoute`; one that is, its own page). `ui-common/.../ways/AddonTitleSearch`
  is the part both apps share (debounce, the sections as the addons answer, `searching`); while it is true and nothing is found
  yet the page shows its spinner instead of «No results». A kid's profile has no addon search (the server answers it 403); it has the server's own catalogue search instead (see
  «Kid requests»).
  A title off the library has no trailers: the server lists them per library item (`/api/items/{id}/trailers`), as on the web.

## TV density and the channels page

- **Density**: the TV app draws for a 960×540 dp canvas (type in `Type.kt`, cards in `Cards.kt`), but a TV reports a
  density of its own: a 1080p one is often tvdpi (213 dpi), 1442×811 dp, where everything came out small in one
  corner (the Channels page, with its fixed 430 dp list and 960 dp preview, had a narrow list at the top left, the
  preview at the far right and the lower half empty). `AntresolTvTheme` now wraps its content in `DesignCanvas`
  (`ui/components/DesignCanvas.kt`): `LocalDensity` is `min(width / 960, height / 540)` of the window, so the canvas is
  never smaller than the design (a taller screen has more height, a wider one more width), the system's font scale
  is kept, and `canvasHeight()` gives the window's height in canvas dp (Home's hero and the detail header used the
  configuration's `screenHeightDp`, which counts in the density the TV reports). At 960 dp xhdpi nothing changes.
- **Channels page** (`ChannelsScreen.kt`): the header (title, `Channels | Guide`, the category button next to it, the
  guide has the same header) never scrolls; under it the list is on a panel (46% of the width less the gap) beside the
  card of the focused programme (the rest), both the full height. Row height = the panel's room / channels, between
  62 and 104 dp; from 84 dp up a row has the programme's still. Down/Up walk the list (scrolling the panel), Left from
  a row opens the categories, Down from the header enters the list on the channel the card shows.
- Tests: `DesignCanvasTest` (the maths, and the window is 960 canvas dp wide at xhdpi and tvdpi), `ChannelsLayoutTest`
  (the page's geometry in canvas dp at both densities, focus and the card, the guide's header; screenshots to
  `$CHANNEL_SHOTS_DIR`), `TvDensityUiTest` (Home, Movies and a series page laid out the same at both densities;
  screenshots to `$DENSITY_SHOTS_DIR`).
- Not verified on a real TV: the density a given box reports, and the page on a real remote (the tests drive D-pad
  key events in Robolectric).

## Owner list 2026-11-23: badges, action rows, icons, poster zoom

The owner found these on the iPhone app; the Android phone and TV apps were checked for the same defects.

- **Badges** (`ui-common/.../Badge.kt`): every badge has the height of one line of its text plus the padding, with or without an
  icon (an icon-only chip was a little shorter). A subtitles or audio badge with no languages ("Subtitles", «Субтитры») shows the
  icon and the word; with languages the icon stands for the word as before (`BadgeLabel.shown`). Applies to the phone and the TV
  (cards, detail pages) and to the badges of the choice step by step (phone); the TV lists a way's badges as one line of text.
- **Action rows** (phone, `ActionFlow`): the buttons of a title page's play row and of its watchlist/watched row keep their whole
  label on one line. `ActionFlow` measures each child's natural width and moves a child that does not fit to the next line; the
  children marked `grow()` share what is left of their line, and in the play row (`firstAlone`) the main button («Продолжить
  S1 E2») takes a line to itself when the buttons beside it do not fit at 360 dp. Before, the label had about 84 dp between
  the 50 dp icon buttons and was cut to an ellipsis. TV (`VideoActions`): the same row is a `FlowRow`: in Russian «Трейлер» ran off the right edge
  of the screen, now it goes to a second line.
- **Optical centring** (`IconOptics`, `opticalOffset`): a glyph centred in its 24-unit grid can still look off when its ink is
  lopsided. The shifts (grid units) are measured by `IconOpticsTest`, which draws the icons of the round buttons and compares
  them with 0.6 of the distance from the centre of their ink to the middle; an axis moves only where the icon's frame is centred
  (the play triangle and the chevrons are drawn toward their tip by hand). Moved: picture-in-picture (up and left), the audio
  bubble, subtitles, skip ahead, next, the channel list, the favourite star. Used by every round button of the phone
  (`GlassIconButton`, `RoundIconButton`, `KeepWayButton`) and the TV (`RoundIconButton`, `PlayerIconButton`). There is no
  cast/AirPlay button on Android.
- **Poster zoom** (phone, `PosterTransition.kt`): a tapped poster grows from its tile into the detail page's artwork and shrinks
  back on Back (Apple TV's open and close). Compose shared bounds (`SharedTransitionLayout` around the navigation host,
  `sharedBounds` on the tile's artwork and on the page's: the video page's backdrop, the cover of an album, book or playlist).
  The key is `poster/<shelf title>/<kind>:<id>:<tmdb id>`, so the same card in two shelves of a page has two keys; the tapped tile
  tells the page which one (`PosterTransitions.opened` / `take`, valid for a second). While a video page loads it draws the
  tile's picture in the artwork's place, so the zoom has something to land on. A detail page's fade is as long as the zoom
  (`POSTER_ZOOM_MS`). The artwork is drawn through a hardware layer: a test that draws the view on a software canvas turns the
  zoom off with `LocalPosterZoom provides false`. TV: a detail page zooms in from 0.9 with a fade and out again (no shared
  element: the TV's focus scaling and focus memory do not mix with it).
- **Not changed, checked**: Settings is already one screen on both apps with About last (phone: profile, server, playback,
  language, devices, About; TV: the same, About at the foot of the profile column); the choice of a way's quality is a wrap-height
  sheet with its note under the title (phone) and a side panel (TV); no page title stays on screen over scrolling content (the
  phone's tab headers, titles and back bars scroll away with their page and a scrim keeps the status bar clear; the TV's grid
  scrolls below the navigation and never under it).
- Tests: `BadgeLabelTest`, `IconOpticsTest`, `PhoneOwnerNov23UiTest` (labels on one line at 360 dp in English and Russian, badges of
  one size, the zoom's shared key and the artwork growing and shrinking; screenshots, the zoom's frames drawn through a hardware
  renderer (`RenderNode` + `HardwareRenderer`, which Robolectric's native graphics supports), to `mobile/build/screenshots/nov23-*.png`), `TvOwnerNov23UiTest` (the Russian row,
  the zoom frames; `tv/build/screenshots/nov23-tv-*.png`).

## Performance round (24 November): «even switching tabs lags»

Measured, not guessed. Tools (kept for the next round):
- `PhoneTabSwitchCostUiTest`, `TvTabSwitchCostUiTest` (Robolectric, `FakeServer`): the API requests each tab switch sends,
  printed as `TAB-COST` lines; they fail when a tab that was already loaded loads again.
- On an emulator against `scripts/fake-server.py` (release APK signed with the debug key, `ANTRESOL_KEYSTORE_FILE=~/.android/debug.keystore`,
  password `android`, alias `androiddebugkey`): `dumpsys gfxinfo app.antresol.mobile framestats` around each tab switch,
  the slowest frame and the main-thread time of all frames of the switch (from `HandleInputStart`/`AnimationStart` to
  `SyncQueued`). Emulators on the Mac are several times faster than a phone or a TV box: compare before and after, never the
  absolute numbers.
- `:mobile-baselineprofile`, `:tv-baselineprofile`: the Baseline Profile generators and `TabSwitchBenchmark` (Macrobenchmark:
  frame timing of two rounds of tab switches, cold start; without compilation and with the profile).

Found and fixed:
- **TV: every tab reloaded from scratch** (the biggest one). A tab left for more than `TAB_RESET_MS` (5 s, the owner's rule of
  15 November) is cleared back to its root with `clearBackStack`, and that cleared the page's ViewModels too: every tab came
  back empty, behind the spinner, its first page of 120 cards asked for again and every tile drawn anew. Going round Home,
  Movies, Shows, TV and Music twice, resting on each, the second round sent 9 requests that reloaded whole pages
  (`TvTabSwitchCostUiTest`). Now the tab roots' data (Home, Movies, Shows, TV, Music) lives in the shell's per-profile store
  (`tabData` in `MainShell`): the reset still starts the tab over (scroll, focus, pages opened in it), but the cards show at
  once and are refreshed in place: Home on every return (as before), a grid (`CardGridViewModel.refreshIfStale`) or Music
  when older than 30 s, also on Back from a page. The second round now sends only those deliberate refreshes.
- **Phone: the poster zoom on every tile.** Yesterday's zoom gave every tile of every shelf and grid its own `sharedBounds`,
  and the shared transition around the navigation host tracked all of them through every page change, a tab switch too.
  Main-thread time per tab switch (emulator, release, 24 switches, measured twice): 31.0 / 25.9 ms with the zoom, 17.5 /
  17.8 ms with it off. A tile now becomes a shared element only when it is tapped (`rememberSaveable`, so Back still finds it);
  the zoom test still sees the artwork grow and shrink. `IconOptics` (a map lookup, a layer only for the seven shifted icons)
  and `ActionFlow` (intrinsic widths of a few buttons on detail pages) cost nothing measurable.
- **TV: the paused now-playing chip** ran its equalizer's infinite animation while paused (the bars are drawn still then), so
  frames were asked for 60 times a second for as long as paused music stayed loaded. Now only while playing.
- `scripts/fake-server.py` sends the server's `Cache-Control: private, max-age=604800` for artwork (the server's
  `internal/api/images.go` does, the Kotlin `FakeServer` did); without it the image loader asked for every picture again.
- **No Baseline Profile for the apps' own code.** R8 was on and the libraries ship their profiles, but the apps' code ran
  interpreted / JIT the first times after every install. Now `androidx.baselineprofile` + `profileinstaller` on both apps, the
  profiles checked in (`<app>/src/release/generated/baselineProfiles/`), generated by `:<app>-baselineprofile`.
- Checked and fine: the phone's tabs already kept their state and data (`saveState`/`restoreState`, ViewModels in the saved
  entries; the second round of tabs sends only the channel list, refreshed in place on purpose after 3 s); JSON is decoded off
  the main thread (`decodeOffMain`); Coil sizes requests to the view (`?w=`), has a 20 % memory and 256 MB disk cache and
  honours the server's cache header; lazy lists have keys (and content types where items differ); Kotlin 2.1's Compose
  compiler skips strongly by default and `compose_stability.conf` makes `:core`'s models stable; no `blur`; the TV's focus
  glow is drawn only on the focused card.

Numbers (emulators on the Mac, release builds signed with the debug key, compiled as Play would: `speed-profile` from the APK's
profile; medians over 24 tab switches; main-thread time = all frames of one switch):

| | main thread per switch | slowest main-thread frame | requests per round of tabs, 2nd round |
| --- | --- | --- | --- |
| phone before | 27.9 ms (25.9–31.0 over three runs) | 12.5 ms | channel list only |
| phone, zoom on tapped tiles only | 16.6 ms | 6.7 ms | same |
| phone, + Baseline Profile | 12.7 ms | 4.9 ms | same |
| TV before | 30.1 ms | 9.1 ms; the slowest frame of all 266.6 ms (a page arriving behind its spinner) | 28 API requests over 24 switches: Movies/Shows grids 10, Home 6, Music 6, channels 6 |
| TV, tabs keep their data | 29.7 ms | 12.1 ms; the slowest frame 34.4 ms | 17: grids 4 (two first loads, two in-place refreshes after 30 s), Home 3, Music 4, channels 6 |
| TV, + Baseline Profile | 25.5 ms | 9.8 ms; the slowest frame 34.2 ms | same |

The cold start (`am start -W`, to the first frame) did not move (phone ≈ 90–115 ms, TV ≈ 130–145 ms on these emulators): the
first frame is the splash; what the profile speeds up comes after it. Raw lines: the work folder's `results.txt` of the round
(not in the repo).

How to make the profiles again (after big UI changes):
1. `scripts/fake-server.py` (port 8421) on the Mac; an emulator: a phone (API 33+) for `:mobile`, an Android TV image for `:tv`.
   The two apps share the package, so one at a time.
2. A release signing config: `ANTRESOL_KEYSTORE_FILE=~/.android/debug.keystore ANTRESOL_KEYSTORE_PASSWORD=android
   ANTRESOL_KEY_ALIAS=androiddebugkey` (the generators install the `nonMinifiedRelease` build, which takes the release's).
3. `./gradlew :mobile:generateBaselineProfile` or `:tv:generateBaselineProfile`; commit `src/release/generated/baselineProfiles`.
4. Benchmarks: `./gradlew :mobile-baselineprofile:connectedBenchmarkReleaseAndroidTest` (results in the module's `build/outputs`).
   Not run this round: the gfxinfo numbers above were taken with the same builds instead.

Profiles: lines naming kotlinx CoroutineScheduler idle-worker stack methods (their names hold a word) are dropped after generation, as the public gate refuses that word; they only cover a coroutine idle path.

## Held lists on a slow TV (29 December)

A real 32-bit TV box, compiled with the profile (`speed` was no faster): a held Down made 5-7 fps in the poster grid, 14-26 in
the channel list. Its trace: 82 % of the grid's main-thread time lies between frames, in `compose:lazy:prefetch` (the next row's
cards, 70-86 ms a row); the channel list's «Record View#draw» is mostly the new row, composed and measured inside it.

What a card spent, by leaving its parts out on an emulator: `AsyncImage` about 40 % of the preparation (its request also starts
on the main thread), tv-material's `Surface` and the badges about 15 % each, the caption less. So tiles have their own:
- `Modifier.tileImage` (ui-common): the picture drawn by one modifier; found in the memory cache at once, else looked up and loaded
  off the main thread. `ChannelLogo` uses it too.
- `TileSurface` (tv): focus, OK, held OK, scale, edge and glow of tv-material's surface in four modifiers. Focus only draws.
- `BadgeStrip`: the badges drawn from texts laid out once.
- The placeholder's title is composed only when the picture is missing or 300 ms late.

Main-thread time of 33 held steps, emulator, same profile, 3 runs each: grid 258-269 → 192-203 ms (`prefetch` 85-89 → 45-47), channel
list 180-191 → 115-121 ms.

To measure again: the release build is `profileable`, so `atrace -a app.antresol.mobile view input sched gfx` names Compose's sections;
`scripts/fake-server.py --movies 400 --channels 300`; a held key on an emulator is a virtual keyboard made with `adb shell hid`.
Do not use `uiautomator dump` on a real box while measuring: it left that one under load until a reboot.

### With an accessibility service on (31 December)

A button remapper is an accessibility service. With one on, the same box fell from 42-60 fps to 8-12 in the grid and from 60 to 16-19
in the channel list: `checkForSemanticsChanges` took about 30 % of the main thread.

Cause, in compose-ui 1.7.6 (`AndroidComposeViewAccessibilityDelegateCompat`): any service that is on makes `isEnabled` true, whatever
it wants. Every change of semantics then posts a check, and the first thing a check reads, `currentSemanticsNodes`, finds all nodes on
the screen anew and sorts them for the reading order (hence the time inside `sendAccessibilitySemanticsStructureChangeEvents`). A step
of a held key makes two or three checks: focus moved, a new row came, and the batch of moved nodes every 100 ms. The cost is nodes
times checks.

- A card and a channel row are one node: `TileSurface(label = ...)` says it all, picture and caption say nothing (a caption is still
  one empty node). Accessibility nodes on screen: grid 95 → 53, channels 94 → 56. `TileSpokenTest` reads what a screen reader gets. A test looks for
  a card's title on the focused tile, not in its descendants.
- `ScreenEvents`: the batch comes every 500 ms when every service that is on has visual feedback only (public
  `setAccessibilityEventBatchIntervalMillis`). The tree a service reads is current at any time.

Main-thread time of a key held for 2 s (emulator, same profile, medians of 4 runs, builds taken in turn):

| | grid | of it, checks | events sent | channels | of it, checks |
| --- | --- | --- | --- | --- | --- |
| service off, before / after | 205 / 184 ms | 0 | 0 | 195 / 204 ms | 0 |
| service on, before | 354 ms | 97 ms | 1050 | 332 ms | 91 ms |
| one node per tile | 310 ms | 61 ms | 1092 | 323 ms | 89 ms |
| + events twice a second | 281 ms | 52 ms | 429 | 267 ms | 66 ms |

Runs of one build differ by 10-20 %, the channel list's more; another round gave 379 → 286 ms and 313 → 247 ms for one node per tile alone.

Tried and left out: the channel card at the right as one node (checks 71 → 61 ms, the whole within the noise, and its lines would be
read as one). There is no public way to tell Compose that a service needs nothing.

A newer Compose does the same walk, cheaper. Measured on top of one node per tile with ui 1.11.4 (BOM 2026.06.01), the checks took 35
instead of 53 ms in the grid, 32 instead of 66 in the channel list. It is the newest line that builds with this Gradle plugin (1.12
wants AGP 9.1 and compileSdk 37). Not taken here, an upgrade is a round of its own: AGP 8.7.3's lint crashes on it (the test build
skipped lint), and two tests of `FocusRequestersTest` fail (an abandoned focus request leaves something behind).

## Kid requests («Попросить», TV and phone)

A kid profile asks a parent for a title the library does not have, as the web does (docs/API.md section 14).

- `:core`: models (`model/Requests.kt`: `KidRequest`, `KidCandidate`, `KidRequestState`, `RequestStatus`), the calls on `AntresolClient`
  (`requestSearch`, `askRequest`, `myRequests`, `allRequests`, `requestCount`, `approveRequest`, `declineRequest`), `requests/RequestsApi`
  (what the screens call; a fake in tests) and `requests/AskCards` (a search result as a `Card`; an album or book, which has no page, gets a
  negative id so its card is unique, and `candidateOf` finds it back). `Me.canRequest` (a kid with requests open) and `Me.requests` (an
  administrator) decide what the apps show; `TitleInfo.kidRequest` is the kid's request of the title page.
- `:ui-common` (`ui/requests`): `KidAskSearch` (one call per kind a page shows: video, music, the books' three; the page's filter asks for a
  kind the first time it shows it; `refresh` reads again in place when the page comes back), `TitleRequest` (the page's «Ask a Parent»: the
  state as the server sent it, busy, a refused age limit with the server's words), `MyRequests`, `RequestsToAnswer`, `PendingRequests`,
  `RequestStatusPill` and the words (strings `request_*`, `requests_*`, ru and en).
- Search (phone and TV): after the library's rows a «Find and Ask» row (kid only) of the catalogue's titles; the card's badge is the state of
  its request. Movies and shows open the title page (`TitleRoute`): «Ask a Parent» (white), then the state («Waiting for an answer»,
  «Approved — coming soon», «Already in the library», «A parent said no» and the reason); a title above the profile's age limit has the
  button greyed and the server's reason under it; a kid's page has no ways, trailers or watched state. Albums and books open a sheet
  (phone) or side panel (TV) with the same button. TV Music and phone Music/Books filters ask the music and books catalogues.
- «My Requests» (kid) and «Requests» (administrator): the TV puts them in Settings, the phone in the avatar's sheet (with the number waiting).
  The administrator's rows offer Approve and Decline (phone: a reason field; TV: no reason, a remote cannot type one) and open the title page of
  a video, where a keep way brings the title onto the server (which approves the request on the server too). Plain Approve confirms without a
  download, as the web does when no addon sheet wants the request.
- The server pushes `request.changed`; the apps have no event stream, so each screen reads again when it comes back (search results, title page,
  both lists) and the badge count when the sheet opens.
- Tests: `RequestsClientTest`, `AskCardsTest`, `SampleDecodingTest` (core); `KidAskSearchTest`, `TitleRequestTest`, `RequestListsTest`
  (ui-common); `TvRequestsUiTest`, `PhoneRequestsUiTest` (`FakeServer.requestsOpen`, `addRequest`; `scripts/fake-server.py --kid --requests` for a
  kid, `--requests` alone for an administrator).

## Family («Семья», TV and phone)
The web's `FamilyProgress` on the title pages (docs/API.md section 15): who else of the household is where in a title, and a jump to their place.

- `:core`: `model/Family.kt` (`FamilyMember`), `AntresolClient.family` and `adoptProgress`, `family/FamilyApi` (what the screens call; a fake in tests),
  `FamilyKind` (movie, episode, series, book, audiobook, comic: the words and the way to continue depend on it) and `Family` (the ring, `adopts`: whether
  continuing copies a position, `canContinue`: the web's `jumpLabel() !== ''`).
- `:ui-common` (`ui/family`): `FamilyModel` (a page's view model owns one: `load`, `refresh`, `jump` = adopt, then the page's `open`; one jump at a time, a
  failure says so and reads the family again), `FamilyTexts` (`placeOf`, `jumpLabel`, `summary`: the web's strings «С2 Э5 · 34 мин», «стр. 120 из 300»,
  «Глава 7 · 42 %» in ru and en), `RingAvatar`, `FamilyFaces`, `FamilyLineContent` (the line's content; the app draws its own button around it) and
  `familyMenuOptions` (the list's rows as `MenuOption`s, which now may carry a `leading` picture and an `action` line).
- TV (`ui/detail/FamilyLine.kt`): the line is a white-on-focus pill under the buttons (and under Listen of an audiobook; e-books and comics have none on the TV); OK opens `FamilyPanel`, an
  `OptionsPanel` on the right whose rows are the family (focus on the first row there is somewhere to continue from; Back closes it, and on a real TV focus then lands on the first action, as after the trailer chooser: the page's Back handling, not this panel).
  A row without somewhere to continue (everything done) only closes the panel. `DetailViewModel.family` reads when the page (re)loads, so it is current after the player.
  The player's control row has a «Family» button (`PlayerMenu.Family`) when `VideoPlayerViewModel.familyHere` is not empty: the profiles somewhere in the item that plays;
  a jump there copies their position and seeks (the same item) or starts the item (an episode).
- Phone (`ui/detail/FamilyUi.kt`): the line under the Watchlist/Watched pills (video) or under Listen/Read (audiobook, comic, PDF); a tap opens `FamilySheet` (a bottom sheet
  with a button per row). The page reads the family on every resume (the player moves the places). The phone's player has no «Family» button (the web's timeline faces
  are not ported).
- Not shown: for a kid (the server lists nobody), a title off the library, music, an EPUB (no reader in the apps), when nobody else has progress, and when the call fails.
- Not ported: the faces on the episode tiles and the faces on the player's timeline with «Back to 12:40».
- Tests: `FamilyClientTest`, `FamilyRulesTest`, `SampleDecodingTest.family` (core); `FamilyModelTest`, `FamilyTextsTest` (ui-common; needs `isIncludeAndroidResources`);
  `TvFamilyUiTest`, `PlayerFamilyMenuTest`, `PhoneFamilyUiTest` (`FakeServer.family`, `adopted`, `progress`; `scripts/fake-server.py --family` for an emulator).

## Family in the start prompt (TV player only)
Owner: when a film or episode starts and another profile has a place in it that this profile's own is not near, the resume prompt gets a row for each.
- Rule (`:core` `Family.resumeCandidates`, pure): not finished, not `next`, `positionMs` above 0, and (the same item) more than 2 minutes from this
  profile's own place, or (another episode) always; most recent `updatedAt` first, at most 3 (`Family.RESUME_GAP_MS`, `RESUME_ROWS`).
- `VideoPlayerViewModel` (shared) does it only with `VideoPlayerOptions.familyResume`, which the TV's `PlayerViewModel` sets and the phone's
  `VideoPlayerActivity` does not: the phone's player, its prompt and its `AskResume` are exactly as before. Only the first start asks (`start(askFamily)` is
  passed by the init only: not a retry, the next episode / autoplay, the player's own family jump or a family row of the prompt); `Ask` and `Resume` both
  ask (a «Resume» with nobody to offer starts at once, as before). Never when the place was chosen already: `ResumeMode.FromStart`, the new
  `ResumeMode.Chosen` (the title page's family jump: their place was copied into this profile's own, it continues from it and asks nothing, whoever is
  elsewhere; the phone keeps `Resume` there, it never asks) and `startAtMs`. Android TV has no launch with a start position (no `?t`).
  Which episodes the family may be in: when the app chose the episode (a series or season id, which the player resolves, or `ResumeMode.Resume`: the
  series page's Play/Continue, Continue Watching, the home links) `start` reads the family of the SERIES, so a member in another episode is offered with
  its number; an episode the person picked by hand (`ResumeMode.Ask`: the episode list, `ResumeMode.Picked`: an episode's own page) reads the family of that very episode, so only those who are in it
  are offered (an episode's own answer lists only whoever has progress in it). A call that fails or takes over 2.5 s offers nobody.
- `PlayerPhase.AskResume(positionMs, family)` (`hasOwnPlace`: 10 s or more). `chooseFamily(member)`: `POST /api/progress/{theirItemId}/adopt`, then the
  member's item plays from `positionMs` (`start(..., startAtMs)`: another episode loads its file, no second prompt); a refused adopt is ignored and
  their place is used anyway, no error. `chooseResume(Boolean)` is unchanged.
- TV `ResumePrompt` (`PlayerScreen.kt`), laid out like the Apple TV's, with and without family rows: the kind (or the item's `subtitle`, «Test Show · Season 1,
  Episode 1») in small capitals, the title, and with an own place (`hasOwnPlace`) one line exactly as wide as the rows: the shared `ProgressBar` from the
  rows' left edge, stretching, and `Durations.remaining` («Осталось 76 мин») ending on their right edge; no question line, nothing between title and
  line. Below, one column of `ChoiceRow`s (`Buttons.kt`: 380 dp x 38 dp = 760 x 76 px at 1080p, 10 dp apart, the pill shape, the pill colours: the
  first row `PillStyle.Primary`, the others dark with `GlassBorder`; the icon or avatar in a 26 dp slot so the texts line up; focus 1.05 from the centre),
  focus on the first row: «Продолжить с 34:10» / "Resume from 34:10" (`player_resume_from`; a first time: «Смотреть» / "Play" and no bar), a row with the avatar
  per member («Дарья · 1:12:40», another episode «Дарья · С1 Э5 · 12:40»: `FamilyTexts.resumeRow`), «Сначала» / "From Beginning" (a first time has none).
  The in-player «Family» menu is untouched.
- An episode's own page Play button is the person's pick: `primaryPlayMode(kind)` (`DetailScreen.kt`) gives `ResumeMode.Picked` for an episode page
  (resumes silently like `Resume`, but only those in that very episode are offered) and `Resume` for a series, season or film page.
- Tests: `FamilyRulesTest` (core), `FamilyTextsTest.aRowOfTheStartPrompt...` (ui-common), `FamilyResumePromptTest` (tv: the phase of the view model and
  the prompt's rows, focus order and requests against `FakeServer`, which now also records `POST /api/play/{fileId}` in `plays`, can refuse the adopt:
  `adoptRefused`, and with `playable` plays the 30 s clip, so the next-episode test reaches «Playing» and calls `playNext()`), and
  `TvFamilyUiTest.aJumpFromTheTitlePageStartsAtTheirPlaceWithoutAskingAgain`. `scripts/fake-server.py --resume-family` gives an emulator the places of the three scenes (a first time with one member, a resume with
  two, a series member in another episode); `--lang ru` for the Russian ones.

## A new surface, a new decoder (video players, TV and phone)
Owner's projector: pause a film, the system screensaver starts, resume: sound and subtitles play, the picture stays black.
- The picture's `SurfaceView` surface goes with the window (screensaver, Home) and a new one comes back. ExoPlayer keeps the paused decoder and moves it
  onto a placeholder surface and then the new surface (`MediaCodec.setOutputSurface`); the film player's reopen on return even reuses that decoder
  (renderers are disabled, not reset, by `setMediaItem`). Some TV chips take the new surface without an error and show nothing; ExoPlayer starts a new
  decoder instead only on the devices it lists (`codecNeedsSetOutputSurfaceWorkaround`).
- `VideoRenderersFactory` / `FreshCodecVideoRenderer` (`ui/playback/VideoRenderers.kt`, used by `buildVideoPlayer`: film, episode, way, trailer, live) say
  yes for every decoder, and no detached (decoder-without-surface) mode either: a surface change always releases the decoder and starts a new one on the new
  surface; without a surface no decoder runs (audio plays on, as it did with the placeholder).
- Diagnostics: the players log their lifecycle and ExoPlayer's `EventLogger` under the tag `AntresolPlayer` (`adb logcat -s AntresolPlayer`): a return shows
  `videoDisabled`/`videoDecoderInitialized`, `surfaceSize`, `renderedFirstFrame`.
- The screen-on flag is off while paused (`rememberKeepScreenOn`), so the screensaver may start then; it never starts while a video plays.
- Tests: `VideoRenderersTest` (Robolectric with Media3's `ShadowMediaCodecConfig`: a paused video whose surface changes gets a second decoder; ExoPlayer's own
  renderers keep one).
- A file played as it is (no transcode) has no stream to reopen on return, and the new decoder would start at the next key frame of what the player has
  not read yet: the picture seconds ahead of the place, sound at the place. `Player.seekToWhereItStands` (film and trailer players, on return) seeks a
  millisecond back: ExoPlayer ignores a seek to the very millisecond it stands at (`ExoPlayerImplInternal.seekToInternal`), so seeking to
  `currentPosition` does nothing (seen on an emulator, 29.12: picture at 60 s, place at 52 s). A stream without a seek index
  (`isCurrentMediaItemSeekable` is false: a Matroska file without cues, fragmented MP4 without `sidx`) takes any seek as a seek to 0, which would
  also be saved as the resume point, so it is left alone (its picture may run ahead). `BackgroundReturnTest` asks for both.

## TV Now Playing: layout, lyrics, focus (round 25.11)

- Layout (music and audiobooks): the cover and the title block span the column; the title block takes the width the cover leaves and rests its
  last line (the byline) on the cover's bottom edge, however long the title. The seek bar spans the column; the transport row and the pills
  row are centred under it on the column's axis (Play/Pause on the axis, one 18 dp gap in the transport, one 12 dp gap between the pills), the
  times stand at the bar's ends. A running sleep timer shows its state beside the moon («End of Song», the clock), not after «Sleep Timer»
  (the long label made the music row wider than the column and cut the last pill); a screen reader still hears both.
- Lyrics: `core/playback/LyricsSync.kt` turns the server's lines into the rows a screen draws (`Lyrics.rows()`, shared with the phone). A line
  with no word in it (empty, «♪», «...») is an instrumental stretch; consecutive ones are one row (one «♪»); the intro before the first sung
  line and the outro after the last are not rows. Plain lyrics keep their stanzas as extra space above a line (`startsStanza`), never as an
  empty row. `Lyrics.rowIndexAt(rows, positionMs)` is the current row (-1 in the intro, the last row stays in the outro). The TV list
  (`LyricsList`) puts the current row a third of the way down the panel (the top padding is a third of the panel, the bottom two thirds, so any
  row can get there; the lines already sung rise into the padding and fade out at the top edge); it jumps there when the panel opens in the
  middle of a song, then follows smoothly, and goes back to the top when the position goes back before the first line. The old list scrolled to
  `current - 2` under a 12 dp top padding, so the line above showed as a stray sliver under the heading.
- Focus: the shell tells a page that has focus from one that has none by the focus state of the group below the page's own (`page()` in
  `MainShell`: `hasFocus && !isFocused`). A page whose first focusable elements are bare (a seek bar and buttons directly under the page) reads as
  «no focus», and the shell's safety net (`ensureFocus`) then re-entered the page every 120 ms, putting focus on its first element, the seek
  bar: Play/Pause never kept the initial focus and D-pad Up/Down could not leave the seek bar. The screen's root is now its own
  `focusGroup()`. Any new page with bare focusables directly under it needs the same.
- Tests: `LyricsRowsTest` (core); `TvNowPlayingUiTest` (axis, gaps and times under the seek bar, long title, sleep pill not cut, the D-pad walk on
  the screen alone and inside `MainShell`, no empty lyric line and one note, plain lyrics, the current row at the third and back to the top).
  `FakeServer.lyricsJson` answers every track's lyrics; `scripts/fake-server.py --lyrics --long-titles` gives the emulator two tracks with lyrics
  (synced with an empty first line and two instrumental lines in a row; plain with blank lines between stanzas) and a long title.
- Known gap: plain (unsynced) lyrics longer than the panel cannot be scrolled with the remote (the list is not focusable).

## Settings screens: texts, languages, sizes (round 25.11)

- `StringCatalogTest` (in `test-fixtures`, runs in `:tv` and `:mobile` for the module and `:ui-common`): every translatable string is in `values/` and
  `values-ru/` with the same placeholders, nothing is empty, no Cyrillic in English, no English copy in Russian, and no screen writes a literal
  (`Text("…")`, `contentDescription = "…"`, `placeholder`, `note`, `detail`). A new text goes into both catalogs or the build's tests fail.
- `TvSettingsAuditTest` / `PhoneSettingsAuditTest` draw every settings page, panel, sheet and dialog (TV 1920×1080; phone 360 dp, 412 dp and a tablet) in English and
  Russian at font scales 1.0 and 1.3 (Robolectric, one window per scene, language and size from `@Config(qualifiers)`, text scale from `AuditActivity`).
  Shots: `<module>/build/screenshots/settings-audit/<tv|phone>/<lang>[-width]-fs<scale>/<Scene>.png`; findings (a text cut with «…» or by its line limit, texts over
  each other, outside the window, a key shown as text, Cyrillic in English, a Russian line without Cyrillic) in `findings-*.tsv`. A finding fails the test;
  `SETTINGS_AUDIT_REPORT=1` only writes them. The TV test runs on a manual clock (a focus glow never ends); the phone test on the normal one (a scroll waits for frames).
- The rule for these screens: no sentence that repeats the row it sits under; a note only for a consequence or a privacy fact; when a control is unclear the control is changed
  (a device signs out with a «Sign Out» word, not a cross; Change Server no longer asks, since saved sign-ins stay).

## CI flakes (round 26.11)

CI was red on and off since 21.11, a different test each run. Five causes, all found by reproducing, none by retrying (the fifth, the app's language restart, is the one behind most "only on CI" flakes of the UI tests):
- **Robolectric's runtime download.** Robolectric fetched `android-all-instrumented` from Maven Central while the first test ran, with no retry;
  a failed fetch (`MavenArtifactFetcher`, `Failed to fetch maven artifact`) failed that test and the next few. The jar is now a Gradle dependency
  (`robolectric-runtime-*` in `libs.versions.toml`, resolved and copied by `prepareRobolectricRuntimes` in the root build file) and the test tasks run
  with `robolectric.offline=true`. A Robolectric upgrade moves those versions with it; a run on a runtime that is not listed fails naming the jar.
- **`waitUntil` helpers that only idled the main looper** (`TvWaysUiTest` timing out at its last `waitUntil`). Compose draws and navigates only on
  test-clock frames; the rule's `waitUntil` moves the clock, a loop of `idleMainLooper` does not. A server answer that came after the last key press
  had settled left the app on the old screen. Every UI test's `waitUntil` now wraps `compose.waitUntil`. Repro: delay the fake server's run answer by 600 ms.
- **`TvSetupListener` answering after `stop()`** (`TvSetupTest.jsonPostAnswersTheCodeCommitsAndCloses`, "the port is closed"). On Linux `ServerSocket.close()`
  returns while the accept thread still sleeps in `accept()`, and a connection made in that gap is handed to it (37 % of rounds in a JDK 17 loop on the
  Linux box; macOS never does). `acceptLoop` now closes a connection accepted after `stop()`. `aConnectionMadeRightAfterStopIsNotAnswered` fails on Linux without it.
- **A tap on a card that moves** (`PhoneRequestsUiTest.aTitleAboveTheAgeLimit…`, found by the full CI-like run on the Mac; it was masked on CI because TV failed first).
  The library's shelf lands above the kid's «Find and Ask» row; a tap made before it arrived hit a card that was moving. The test now waits for the library's
  results and settles first. Hunt it with 8 `yes` processes running beside a loop of `--rerun` of the class: failed in about one run in two before, 0 of 10 after.
- **The app restarting itself in the middle of a UI test** (`PhoneFamilyUiTest.aFilmContinuesFromTheirMinute`, `theButtonOnARow…`; CI run 45829853657). `FakeServer` answered
  `/api/me/ui-language` with `effective: "en"`; a fresh app has no language cached, so the shell's first sync cached "en" and restarted the app
  (`MainActivity.restart` / `restartInNewLanguage`: a new activity started, on the phone the old one finished) when the answer arrived, a different moment each run.
  Tests that read the started activities saw that restart instead of the player (`peekNextStartedActivity() != null` was true before the player had started).
  `FakeServer.uiLanguage` is now empty, as a fresh app's cache is, so the app never restarts in a test. With 8 `yes` processes beside the loop the class failed in 6 of 8 runs
  before, 0 of 8 after; the whole tv and mobile suites pass under the same load.

## CI hang of `:tv:testDebugUnitTest` (7-11 December)

Runs on 4af20c8 and 685cb62 sat on `:tv:testDebugUnitTest` for the six hours of the job's limit with no line of output, while the same tree had passed in the run before. Cause:
a Robolectric test body runs on the app's main thread, so `runBlocking { app.session.cancelSwitch() }` in `LaunchProfileActivityTest` stops the main looper until it returns.
`MainActivity.onStart` has `refreshUser()` running on `lifecycleScope` (`Dispatchers.Main.immediate`); it holds the session's mutex across a DataStore access that resumes it through
the main looper. A test thread that reaches `runBlocking` while `refreshUser` is inside that section waits for the mutex, the holder waits for the looper: no timeout, no log.
Whether a run hung depended on when the launch's `/api/me` answered against the moment the picker's text appeared. Reproduced with `FakeServer` delaying `/api/me` by a random 0-700 ms
and the real start-ask-cancel flow looped: the plain `runBlocking` variant hung in its first test, the same flow through `runOnMainLooper` passed 300 rounds; the thread dump
of the hung worker has `SDK 34 Main Thread` in `BlockingCoroutine.joinBlocking`, every dispatcher worker idle.

- **Rule:** in a UI test, a call into a session (or anything an activity or the root composable uses at the same time) goes through `runOnMainLooper` (test-fixtures), which
  runs it on the main dispatcher and waits by running the looper, with a limit of 30 s. A `runBlocking` is for `@Before` (no UI yet) and for objects no main-thread coroutine uses.
- **Safety net:** a CI test job has 40 minutes, its unit-test step 30 (it still uploads the reports when it times out), each Android module's test task 25 (`-Pantresol.testTimeoutMinutes=N`
  changes it), and the log has a `STARTED` line per test, so the last one names a hung test.

## UI tests that never get idle (22 December)

A CI run of `:tv:testDebugUnitTest` had 14 UI tests in a row fail after 60 s each with `AppNotIdleException`, others between them passing; the same commit passed when run again. Cause: Compose has
one main-thread dispatcher per process and posts to the looper only when nothing is posted yet. Robolectric empties the looper between tests; a message dropped there (a state write made as a test
ended, such as a server's late answer) leaves the dispatcher's «posted» flags set, and no state write reaches the UI for the rest of the JVM. The same thing was seen on 10 December and mended in one
test (`DataSaverSettingTest`). An app's looper is never emptied, so users are not affected.

- **Guard:** `TestAntresolTvApp` and `TestAntresolMobileApp` (Robolectric takes `Test<Application>` by its name, which is why the two application classes are `open`) call `restartComposeDelivery`
  (test-fixtures) before every test. `ComposeDeliveryTest` makes such a write in its first test; without the guard its second one fails after 60 s with that exception.
- `QrCodes.decode` does not read about 0.6 % of perfectly drawn setup codes (234 of 40 000). A camera's frames differ from each other, so the phone gets there; a test has one picture, so the
  TV tests read it with `readDrawnQr`, which falls back to reading the code as a drawing.

## UI tests wait for the server, not for the clock (29 December)

The UI tests' `settle()` slept 20 × 50 ms and `key()` 150 ms per press, whatever the screen was doing: more than half of the time of the TV's UI tests, which are what a CI run waits for. The helpers
were also copied into every test file. `UiDriver` (test-fixtures) now has `settle`, `key`, `press`, `runFor` and `shot`; a test keeps one-line helpers over it.

- A step ends when the fake server has answered nothing for 20 ms (`FakeServer.quietForMs`) and no coroutine worker runs, and after the old time at the latest: a busy machine, or an answer a test
  holds back on purpose, waits as long as before. The looper and the frame clock move as far as before.
- The helpers that differ on purpose (`waitFor` with its own failure picture, `hold`'s 50 ms key repeat, the pairing tests' `settle`) stay in their files.
- Times of the 18 changed TV classes: 658 s before, 289 s after (308 s with 4 `yes` processes beside it); of the 10 phone classes: 192 s and 93 s.

## The avatar opens «Who's watching?»; a gear opens Settings (TV)

`TopNav` has two controls at its right end: the gear (`AntresolIcons.Settings`, `nav_settings`) opens `SettingsRoute`, and the avatar
(`nav_switch_profile`, the profile's name as its state description) calls `session.switchProfile()`: the picker over the live session, whose
Back returns to the shell where it was (`AntresolTvRoot` keeps the shell's saved state under it) and signs nobody in or out. From Home the gear
is the 5th key Right (Movies, Shows, TV, Music, gear), the avatar the 6th. `TvShellUiTest` now runs inside `AntresolTvRoot` (it shows the picker),
and `FakeServer.passwordProfile` adds a second, password-protected profile to the picker for `passwordCancelKeepsProfile`.

## «Спрашивать профиль при запуске» (TV)

Settings → «Launch» has «Ask who’s watching at launch» (`TvPreferences.askProfileAtLaunch`, the key `ask_profile_at_launch`; this TV's, not the
profile's; off by default). `LaunchProfilePolicy.asks(setting, coldStart, autostart, hasProfile)` is the rule: the setting is on, the start is a
cold start (`savedInstanceState == null` in `MainActivity.onCreate`: a re-creation for a new language or by the system is not) or the autostart's
intent (`AutostartLauncher.isAutostart`), and a profile was restored. With the setting on, `onCreate` shows the splash and `restoreAndAsk` first
restores the session (waiting for its `/api/me` for at most `RESTORE_WAIT_MS`, so Cancel returns to a profile whose name and kid flag are known),
then calls `session.switchProfile()`; only then `AntresolTvRoot` is composed, so the shell never shows, and nothing in it starts, before the
question. A cold autostart keeps its target: `autostartRequested` stays pending, the shell that collects it is not composed until a profile is signed in, and
`AutostartRequest.fresh` (60 s) drops a stale one; it then applies to the profile that was picked (`ChannelAutostart.recordFor` is the picked profile's own last channel,
and the channel list is asked with the picked profile's own token, so the same gates as any autostart of that profile apply). The autostart of an app that is already running arrives in
`onNewIntent`: the picker opens over it and the request is not set, because the composed shell would take it (a channel that plays by itself) under the question. A
tile's deep link stays pending and applies only if the profile that is signed in after the question is the tile's (`MainShell` checks `link.userId`).
`SessionManager.refreshUser` also writes a late `/api/me` answer into the session the picker is over (`ChooseProfile.switchingFrom`), so Cancel returns to a profile with its
user and a switch to another profile revokes a password profile's token (`retire` needs `hasPassword`).
Tests: `LaunchProfileTest` (the sixteen combinations; the session over a MockWebServer), `LaunchProfileUiTest` (the picker first, Back returns to
the shell), `LaunchProfileActivityTest` (the real `MainActivity`: start, start with the setting off, re-creation, cold autostart keeps its target and applies it after the pick, autostart on `onNewIntent` drops it),
`TvShellUiTest.askAtLaunchRowTurnsTheSettingOnAndOff`.

## `platform` in the session (Family & TV)

The server offers a device as a TV («Continue on TV») only when its token says it is one. `DeviceInfo.platform` (`DeviceInfo.ANDROID_TV` =
`androidtv`, set in `AntresolTvApp`; the phone's `DeviceInfo.ANDROID` = `android`, set in `AntresolMobileApp`; `""` means «not said» and sends nothing
more) goes in the `device` of `POST /api/auth/token` and `POST /api/auth/pair/start` (the TV's QR sign-in). A token signed in before the app said it is told
once: `SessionManager.reportPlatformIfNeeded(session)` calls `AntresolClient.reportPlatform` (`PATCH /api/me/device {"platform"}`, with the session's own token on
its own client) after `restore()` and every `activate()` (a sign-in, a QR sign-in, a saved token reused by «Switch Profile»). The flag is `SessionState.platformSent`
(`<serverId>.<userId>`, in the sealed session state) and is set only when the server took it (2xx). A server without the call (`404`/`405`), any other failure, a `401` or
no network are silent and leave it unset, so the next start asks again and a server updated later learns it; a fresh sign-in does not set it for the same reason (the
server may have been an older one), so it costs one extra `PATCH` when the flag is not set yet. One call at a time runs per profile. Tests: `AntresolClientTest`
(bodies of sign-in and pairing, the request, 404/405 are answers, the rest throws), `SessionManagerTest` (restore tells once and not again, 404/405 asked again and then
taken, failures keep the flag unset and the session, no platform sends nothing, a saved token of another profile uses its own token, calls at once send one),
`DataStoreSessionStoreTest` (the flag survives; an older state reads as not sent).

## The event stream (Family & TV)

`GET /api/events?lang=` (core, Bearer only; `MediaUrls.events(language)`) is the server's server-sent events. A TV hears two events there, both only on the sessions of
the TV they name (`auth.IsTV` and the device's key): `sendto.offered` and `sendto.cleared` (`ServerEvent.SENDTO_OFFERED` / `SENDTO_CLEARED`), with `{"deviceKey","id"}`
(`SendtoEventData`; the offer itself is `GET /api/sendto/pending`). The stream opens with `retry: 5000` and `: connected` and carries a `: ping` every 25 s.

- `:core` `events/`: `EventStreamParser.feed(line)` gives a `ServerEvent(type, data)` at the blank line (multi-line `data:` joined with `\n`, `:` comments skipped,
  `retry:` kept in `retryMs` when it is digits only, an event without `event:` is `message`, other fields ignored). `Reconnect.delay(attempt, retryMs)`: the stream's `retry:`
  or 1 s, doubled per attempt, at most 60 s (1, 2, 4, 8, 16, 32, 60, 60). `EventStream.start(client, onConnected, sleep): Flow<ServerEvent>` is the whole life: a blocking
  `call.execute()` on `Dispatchers.IO` (not `enqueue`: a stream that never ends would hold one of OkHttp's five slots per host that images need), `body.source().readUtf8Line()`
  line by line, the read timeout 75 s (three beats of the server), no call timeout. A watcher coroutine closes the call when the collector is cancelled (a blocking read does not
  see the cancellation); it starts `UNDISPATCHED`, so a cancel that comes before an IO thread would have run it is not missed, and the read loop checks for a cancel at every line (a
  missed one would be bounded by the server's next ping). No wait follows a cancel. After an end or a failure it waits `Reconnect.delay` and connects again; a connection that was made starts the count
  again, the `retry:` is kept across connections (also when a connection breaks half way). `onConnected` runs after every connection (ask for the pending offer there: one sent
  while the stream was down is missed). A `401` goes to the client's own `onUnauthorized` with the token that was sent (`AntresolClient.reportUnauthorized`, internal) and the
  flow then **completes**: a token the server refused is never sent again; its owner (the session manager decides whether the profile is gone) starts a new stream when it has a session. A `200` that is not `text/event-stream` (a captive portal) is a failure, not a connection;
  no token sends nothing. Each connection reads the client's token and language at that moment. The owner collects it only while the app is on screen (`onStart` to `onStop`).
- Tests: `EventStreamParserTest` (the two samples in `api-samples`, joins, retry, the waits 1, 2, 4, 8, 16, 32, 60, 60), `EventStreamTest` (MockWebServer, `runTest` virtual time for
  the waits: events with token and language, a cut stream connects again after the stream's `retry:`, a ten-minute outage waits at most a minute and starts over after a connection,
  `401` (reported once, the stream ends, a new one can be started), a cancel right after start at several distances (every connection the server saw is closed by the client), a `200` of another type, a half event lost with the connection, no token, the token of each connection, a collector that leaves closes the call: a raw socket server
  sees the client go), `MediaUrlsTest.theEventStreamAsksForTheAppsLanguage`.

## «Продолжить на TV» offers (Family & TV)

A profile sends the place it watches to this TV (`sendto`); the TV shows «Continue Arrival from 0:43? · from Anna» with «Watch» and «Not now». Core
v0.8.44: `GET /api/sendto/pending` → `{offer}` or 204, `POST /api/sendto/{id}/accept` → `{item {id} | online {addon, way, kind, tmdbId, season, episode,
ref}, positionMs}`, 403 with the reason, 409 the addon's refusal, 404 gone, 503 the title service down; `…/decline` 204. Both send `sendto.cleared`; an
expired offer sends nothing.

- `:core`: `model/SendTo.kt` (`Offer`, `OfferOnline.runRequest(startSec)` — the ref as it is, no `quick`; a movie's season/episode 0 is none),
  `AntresolClient.pendingOffer/acceptOffer/declineOffer` (404/405 of an older core is no offer), `sendto/SendToApi.kt`.
- `:ui-common`: `sendto/OfferCoordinator.kt` (as the tvOS kit's): one `pending` at a time (a check asked meanwhile makes the running one ask once
  more), an id shown once, nothing while `picking` («Кто смотрит?»), its own timer hides it at `expiresAt` (`OfferClock`), `sendto.cleared` hides it,
  `watch(player)` accepts and hands the answer to an `OfferPlayer`; a server refusal (`ApiException` ≥ 400) closes the banner and goes to `onFailure`
  with the server's text, an unreachable server keeps it. A 401 needs nothing here: the client reports it to the session. It lives in `AntresolTvApp.offers`.
- `MainActivity`: while STARTED, `followOffers` follows the session (token, picker): the picker hides the offer and asks nothing; a signed-in token asks
  (`LAUNCH`, `AUTOSTART` for `AutostartLauncher`'s start — `AutostartLauncher.offerCheckReason`, `RESUME` on a return, `PROFILE_CHOSEN` after the picker)
  and opens `EventStream` with that client: a profile switch, a sign-out or onStop cancel it (`collectLatest` / `repeatOnLifecycle`); `onConnected`
  (the stream's thread) launches `check(EVENT)` on the main one; a stream that ended by itself (401) is opened again after
  the stream's usual backoff (1, 2, 4 … 60 s, reset by a connection) if the token stays.
  An autostart that brings the running app forward asks as `AUTOSTART` too (`onNewIntent`).
- Shell: `OfferOverlay` (`ui/shell/OfferOverlay.kt`) around the shell's content draws `OfferBanner` (`ui/components`, palette: glass card,
  `ProfileAvatar`, `PillButton` Primary/Glass) at the top (under the nav, or at the top of the video). The banner never takes the focus by itself
  (owner's ruling after review): it says «▲ Watch» and the focus stays where it was, so an OK meant for the page never lands on «Watch». Over the
  video player DPAD_UP (taken in preview, with the rest of that press, before the player) brings the buttons with «Watch» focused; the player takes
  no focus meanwhile and takes it back when they go (`LocalFocusHeldOverPlayer` in `PlayerScreen.kt`). Elsewhere an Up with nowhere to go (from
  the nav, or from the top of a page without it: `focusManager.moveFocus(Up)` fails) brings them. Back on the buttons is «Not now» (declined,
  never swallowed); the focus leaving the banner (Down) puts it back to its hint. Live and trailer screens: the offer waits.
  «Watch»: a library item → `PlayerRoute(id, Chosen, startAtMs)` (no prompt, no family question), an addon's → `wayRun(addon, way/kind/tmdbId/season/
  episode/ref/startSec + maxHeight)` → the way player; open media closes first.
- Accept outcomes: a 4xx (403 the profile may not, 409 the addon refused, 404 gone) closes the banner with the server's text; a 5xx (502 the addon
  did not answer, 503 the title service) and an unreachable server show the text and keep the banner, to be pressed again. While «Watch»
  waits for its answer it shows a spinner in place of its play icon (`OfferBanner(busy)`, from `OfferCoordinator.answering`) and keeps its buttons;
  «Not now» does nothing then (a double OK never declines), and Back, wherever the focus is, gives the wait up (`OfferCoordinator.abandonWatch`: the
  accept call is cancelled, the banner closes as «Not now», nothing plays even if the answer was on its way; it never reaches the page or the player).
- The addon run failing after a successful accept (`wayRun` throws, or answers neither `input` nor `play`): the offer is already taken over (the
  server handed the place to the addon's `family.adopt` and dropped the offer), so the banner is gone and only the notice says why; nothing is
  offered again. The title plays from its own page with the addon's way as usual (the addon now has the place).
- Tests: `OfferCoordinatorTest` (shown once with an event during the launch's check, cleared, watch item at 43 s, watch online with ref and 61.5 s, 403 and
  409 close with the server's text, offline keeps it, nothing while picking, an answer for the last profile dropped, autostart, hides at `expiresAt`),
  `OfferBannerUiTest` (Robolectric over `PlayingOverlayContent` with a ticking clock: the film plays on, Up brings «Watch» focused and the player's
  controls stay hidden, OK watches without pausing; «Not now» gives the player the remote; Back too; en/ru shots `tv/build/screenshots/offer-tv-*.png`).

## «Продолжить на TV»: sending (Family & TV)

The phone's side of the same `sendto` calls (core v0.8.44): `GET /api/sendto/targets` → `{targets [{deviceKey, name, model, platform, profile {id, name, avatar, photo?},
lastSeen, lastUsed?}]}` (the TVs this profile may send to; the last used first, then the one on most recently; a kid is given only the TVs on its own or its Family's
profile) and `POST /api/sendto {deviceKey, item {id} | online {addon, way, kind, tmdbId, season, episode, ref, title, poster}, positionMs}` → `{id, deviceName, expiresAt}`
(403 «На «Проектор» нельзя: …» when the TV's profile may not play it, 404 the TV is gone, 503 the title service is down). The phone is `android`, so it is never
a target itself.

- `:core`: `SendToApi.targets()` / `send(body)` beside the TV's `pending/accept/decline` (`AntresolClient.sendTargets/sendOffer`); a server without the list (404/405) has no
  targets; every refusal is an `ApiException` with the server's text (shown as is). `SendTarget.profile` is an `OfferSender` (the same shape), the order is the server's.
  `SendBody(deviceKey, item | online, positionMs)` refuses at construction a body with both or neither (and a negative position). An online title is an `OfferOnline` with its
  `title` and `poster` set (the server passes both on to the TV inside the offer's `online` as well as on the `Offer` itself; a movie's season/episode are 0).
- Tests: `SendToApiTest` (MockWebServer: order, 404/405, the two bodies, exactly one of item/online, 403/404/503 text), `PhonePlatformTest` (Robolectric over the real
  `AntresolMobileApp`: `android` in the sign-in, one report, an older server asked again; it clears the session's DataStore first, which outlives the app between tests).

## The Family's «Продолжить» and the member's own mark (Family & TV)

- Core v0.8.44: a «Продолжить» card of the Family profile that is a member's own place carries `viewer`
  `{userId, name, avatar, photo, positionMs}` (`Card.viewer`); the TV card's line is then «Anna · 0:43» (`Card.viewerLine`, the
  name alone at 0), else as before. `GET /api/progress/{id}` gives a member `own` `{itemId, season?, episode?, positionMs,
  played}` (a series': the episode it was left at) and `viaFamily` `{id, name}`; `POST /api/progress/{id}/own`
  (`AntresolClient.restoreOwnMark`) puts the rows a Family wrote back (a series: the whole series), 404 without a mark.
- An addon that keeps its own history (its place): `GET x/app/own?kind=&tmdbId=` → `{own, viaFamily, current}` (`addonOwn`; 404/405 → null: it keeps
  no marks); `POST x/app/own {kind, tmdbId}` → 204 (`restoreAddonOwn`), 409 «Своего места здесь нет» when there is nothing to go
  back to: the server's words are shown (it is not "the way is gone"). `viaFamily` null does not make the place the profile's
  own: a mark is offered by `own`.
- `:core` `family/OwnMarks.kt`: `OwnPlace` (what the words are made of), `OwnMarkReturn` (`library(progress, itemId,
  seriesId)`, `addon(answer, addonId, target)`), `OwnMarkStart`, `AntresolClient.returnToOwnMark`: the library's POST first, then
  `x/app/own` of each addon that plays the title too (refusals ignored); off the library the addon's POST alone (its refusal is
  the error). After it: the mark's item from its place, a finished episode plays the series on, a finished movie from 0, an
  addon's mark runs its way at once (`quick`).
- Player (`VideoPlayerViewModel`, TV only: `familyResume`): the first start (not from the start, not `Chosen`, not a fixed
  place, `asksOwnMark`) with an `own` mark shows `AskResume(own = …)`: «Продолжить с 12:00 · Семья» (or «Смотреть · Семья»),
  «Моя отметка · С1 Э2 0:43» (`resume-own-mark`), the family rows, «С начала». When the app chose the episode and it has no mark
  of its own, the series' progress is asked (at most `FAMILY_ASK_MS`). `chooseOwnMark` restores (with the addons that play the
  title, by the movie's or series' TMDB id) and starts the item `Chosen` at the mark.
- Pages (`DetailScreen`): «Вернуться к своей отметке С1 Э2 0:43» (`action-own-mark`) after Play and the ways' chevron; Play
  names the Family («Продолжить с 12:00 · Семья», «Продолжить С1 Э2 · Семья»). Series and seasons now ask their own progress
  too (for `own`/`viaFamily`). A play from a page goes `PlayerRoute(askOwn = false)` only when the page shows the mark itself (`DetailScreen`'s `ownMarkShown`); else the player asks for the mark of what it plays. A
  title off the library asks each addon that plays it for `x/app/own`; the first with a mark gets the button (restore, then that
  addon's way: the remembered one if it is that addon's).
- Tests: `core` `FamilyContinueTest` (MockWebServer), `tv` `OwnMarkPromptTest` (FakeServer `ownMarks` / `restoredOwn`; shots
  `own-mark-prompt.png`, `own-mark-series-page.png`).
- Not done: a library title whose only mark is the addon's shows no button on its library page.

## Titles watched outside the library (Family & TV)

- The TV's Home asks `GET /api/home?addons=1&family=1` (`AntresolClient.home(online = true)`; mobile, the Home channels and
  the grids keep the library's `home()`): the addons' «Продолжить» (cards with id 0, `tmdbId`, `addonId`, `key`), on the
  Family profile also its members' online places (each with a `viewer`), and a followed title of «New Releases». `Card.opensTitlePage`
  cards are kept (`Shelf.openable(online = true)`), keyed by `Card.rowKey` (the addon's `key`, else kind/id/TMDB id: the same title
  from two addons is two cards; `cardFocusKey` follows). The hero and the fallback hero stay in the library.
- Select on an online card of Continue Watching: `HomeViewModel.playOnline` runs the way of the card's addon at once
  (`WaysController.start`, `quick`; the way remembered for the title if that addon has it), for the title, not an episode.
  A Family member's card (`viewer.positionMs > 0`, `Card.onlineStart.adoptFrom`) first takes their place
  (`AntresolClient.takePlace` → `POST /api/title/{kind}/{tmdbId}/adopt {userId, addonId}`; 404 is no error, a refusal stops with the
  addon's words in the notice). When no way can start it here (no addon way yet, a card no addon owns, or the addon answers
  `pick`: `WaysController.start(onPick)`) the title's page opens, as the long press and every other shelf do.
- Owner decision 07.12 (the same on every platform): a start that fails opens the title's page too, so another source can be
  picked there, and the failure's words show over it. `core` `OnlineStarter` (one starter for the phone and the TV) does it: a
  place that cannot be taken (`takePlace`) or a run that fails (`WaysController.start(onFailed)`, called after the
  `WayOutcome.Failed` and after `busy` is released) calls `fallback`; `pick` still does, a start that plays or is `done` does not.
  Not for an error the whole app answers (`Throwable.isAppWide`: 401, 403 with `code: "remote-passwordless"`, a transport failure
  such as an unreachable server): it says why and stays on Home (a 401 also goes through the session's own check). The phone's
  Home no longer has its own snackbar: its notices go to the shell's host (`MainShell` `shellSnackbar`), which outlives Home
  when the page opens over it. Tests: `core` `OnlineStarterTest` (run 409/500/404, take refusal, run after the take, pick,
  done, 401, remote-passwordless, unreachable, one page for two taps), `mobile` `PhoneOnlineCardsTest`, `tv`
  `TvOnlineHomeUiTest` (`FakeServer.runFailure`).
- The page of a title off the library (`DetailViewModel.familyKind` now allows it) reads `GET /api/title/{kind}/{tmdbId}/family`
  (`FamilyModel.loadTitle`; empty for a kid, a library title and an older core): the same line and panel, rows with `itemId` 0 and
  an `addonId`. `FamilyModel.jump` adopts through `adoptTitle`, then the page runs that addon's way (`quick`; a next episode, or
  one not started, runs that episode). The addon's 409 words show under the line (`FamilyModel.refusal`).
- Tests: `core` `OnlineHomeTest`, `ui-common` `FamilyModelTest` (title), `tv` `TvOnlineHomeUiTest` (FakeServer `onlineHome`,
  `titleFamily`, `adoptedTitles`, `titleAdoptRefusal`), `TvShellUiTest.scrollingDownThroughEveryHomeShelf`.

## Search cards of the addons (29.11)

The phone's search shows the `cards` an addon answers a text with (protocol: docs/API.md §13, «Search cards»); the TV
does not (`AddonTitleSearch(withCards = false)`). `SearchCardsController` (core) holds the choice sheet and asks
`state` only between `resume` and `pause`; `SearchCardView` is in the phone's design system.

- The slow HTTP client was built from the client's constructor argument, so slow calls (a way's step and run, an input's
  play, a trailer's first fetch) went without `Accept-Language` and the capability header. It is now built from
  `AntresolClient.httpClient`; the search moved to it too.
- Card items of the search list are keyed by place: a card's `ref` may be 16 KB, and a lazy list saves its keys.
- UI tests: the list runs on under the floating bottom bar, so `performScrollToNode` alone may leave a button under it
  and the tap goes to the bar; `PhoneCardsUiTest.tap` scrolls it clear first.
- `scripts/fake-server.py --addons --cards` serves the cards for a run by hand.

## Anime season view, «Вид» on series pages (12.12)

Mirror of the web's (core v0.8.55): `GET /api/tracking/series/{tmdbId}/episodes` may carry `animeSeasons`, the anime's own
seasons over TMDB's one long season (docs/API.md §4.6).

- `:core`: `AnimeSeason` (model; `keys` = TMDB `(season, number)` per place, a malformed pair is a hole, not a shift) and
  `EpisodeGuideResponse.animeSeasons`. `library/AnimeSeasonView.kt` is the one place of the grouping:
  `AnimeSeasonView.released(tmdbSeasons, anime)` returns the anime's seasons (`SeasonKind.Anime`, `GuideSeason.id` `a<N>`,
  rows = the same `GuideEpisode`s copied with `animeNumber` = the place in the season; `shownNumber` / `tmdbNumber` read
  from it) followed by what no season holds under their TMDB season (`SeasonKind.Rest`, id `t<N>`, specials last), or
  null when no season holds an episode of the list. `EpisodeGuide.build` stores it in `EpisodeGuide.released`
  (`seasons` stay TMDB's, so a page without the map is exactly as before). `seasonsIn(view)`, `seasonShown(view, selectedId,
  nextEpisodeId)` (released: the first season with something unwatched and aired, the page's own next episode is a TMDB
  number and is ignored; TMDB: as before) and `seasonKeeping(from, view)` (switching keeps the season holding the episode the
  old one started with) are shared by both apps. `GuideView` + `EpisodeViewMemory` (kept per kind + TMDB id).
- `:ui-common`: `DeviceEpisodeViewMemory` (SharedPreferences `episode_views`, only the non-default `tmdb` is stored),
  `EpisodeLabels.season` ("Season N on TMDB" for `Rest` seasons above 0) and `view`, strings `episode_view*`.
- Phone: `SegmentedPills` of «Вид» above the season pills (only when `guide.hasReleasedView`); the eyebrow of a row reads
  «С3 · Э5» (the anime's season and the place in it) with TMDB's number after it, small and tertiary («· 53»), only when it
  differs. The watched toggle of a season is only for a library season (an anime season has none).
- TV: `SeasonsSection` has `SegmentedPills` of «Вид» above the season pills, chosen with OK (not on focus, unlike seasons, so
  passing over it with the D-pad never regroups the page); the tile's line reads «5 · 53. Title» with TMDB's number small and
  secondary. Everything else on the page that says S1E53 (Play, next episode, ways) stays TMDB's: `GuideEpisode.season` /
  `number` are TMDB's in both views.
- Tests: `AnimeSeasonViewTest` (grouping, numbering, leftovers, no map, selection, view memory), `SampleDecodingTest`
  (`tracking-episodes-anime.json`, absent / present / malformed), `DeviceEpisodeViewMemoryTest`, `EpisodeLabelsTest` (phone
  module), `VideoDetailGuideTest` (phone), `VideoInfoTest` (TV), `SeasonsSectionViewTest` (TV: «Вид» reached and chosen with
  D-pad key events), `PhoneAnimeSeasonsUiTest` and `TvAnimeSeasonsUiTest` (whole pages against `FakeServer.animeSeasons`).
- Not verified on a device or against a live server.

## Language audit, English profiles (17.12)

Owner: «I saw Russian words in the English interface». Source audit of both apps (no device run): no Cyrillic literal
reaches a screen from Kotlin (the only Cyrillic outside comments is matched data: `Badge` words, the adult-category regex,
`LiveTracks.ORIGINAL`, and the TV setup page's own Russian text, which follows the phone browser's `Accept-Language`), every
catalog string is in `values` and `values-ru` (`StringCatalogTest`), dates and numbers go through `Locale.getDefault()` /
the activity's resources, which are the profile's language. What did leak, fixed:

- TV `AutostartService` and `playback.PlaybackService` resolved text through their own context, which follows the TV's
  language (the autostart notification, the media notification's channel and action labels): both now wrap their base
  context with `TvSettings.wrap` like the activity and the application (`ServiceLanguageTest`).
- TV home tiles (Watch Next, the channel) keep the titles of the language they were synced in; the start after a language
  change was held back by `MIN_START_INTERVAL_MS`. `HomeChannels.onAppStart` forces the run when the server language
  differs from the last run's (`HomeLanguageTest`).
- The embedded trailer player (YouTube IFrame) now gets `hl` = the app's language (`TrailerEmbed.html(language)`).
- A subtitle track whose file title is only its language («Русский») is named in the interface language, as audio tracks
  already were (`TrackLabels.isJustLanguage`, `TrackLabelsTest`).
- Not changed: neither app draws a card's `logo` anywhere (hero, rows, detail show `card.title`, which the server
  translates), so an addon card is shown exactly as a library card; a logo would be a new feature.

## «Смотреть вместе» on the phone (17.12)

Mirror of the web's (`docs/together.md` of the server, `web/src/together/*`); the phone only, the TV app has
none of it and carries no WebRTC. Not verified on a device, with a real voice service or with a second client.

- `:core` (`app.antresol.core.together`): the API (`TogetherApi`, `sampleClock`), the data channel's messages
  (`TogetherProtocol`), the sync rules (`SyncRules`: `expectedPosition`, `correction`, `estimateOffset`) and the `Ducker`.
- `:ui-common` (`app.antresol.ui.together`): `TogetherModel` is the port of the web's `engine.ts` and knows the player only
  through `TogetherPlayer` and the voice room only through `RoomClient`, so it is tested without either (`TogetherModelTest`).
  `VideoTogetherPlayer` adapts `VideoPlayerViewModel`; the view model got a `watcher` (`PlayerWatcher`: the viewer's play,
  pause, seek and next episode, not the player's own pauses, starts and switches, nor the session's commands, which go through
  `silently { }`), `positionNowMs()` (a seek or a restart of the stream in flight counts as done), `isSeeking`,
  `isInBackground` and `playItemTogether`. `TogetherController` is one player's «together» (the button, the sheet, the
  session), `TogetherInvites` the banner's source, `TogetherInviteModel` the sheet's.
- `:mobile`: `LiveKitRoomClient` is the only file that knows the voice library (`io.livekit:livekit-android` 2.32.0, from
  Maven Central plus JitPack for its `audioswitch`, restricted to `com.github.davidliu` in `settings.gradle.kts`; about 12 MB of
  native code per ABI). `player/{TogetherCapsule,InviteRow,InviteBanner,TogetherOverlay,TogetherHost}.kt` are the screens;
  `TogetherFollower` keeps `TogetherInvites` up to date while any activity is visible (an event stream of its own, only on a
  server whose `/api/me/together/config` says `available`, the TV's way of following offers).
- Audio (`AudioRoute`, `LiveKitRoomClient`): the library's `NoAudioHandler` (no audio focus, no mode, no route of its own) and no
  communication-mode workaround; `AudioRoute` sets the system side for as long as the room is up and the app in front (given back while it is away) and on leaving.
  Without a headset (wired, USB, Bluetooth, hearing aid) the session runs in `MODE_IN_COMMUNICATION` with the communication device
  set to the built-in speaker (`setCommunicationDevice` from Android 12, `setSpeakerphoneOn` below), the voices are
  `USAGE_VOICE_COMMUNICATION` (so not the earpiece) and the platform's echo canceller and noise suppressor are asked for on every
  version, so the canceller's reference is the whole output, the film included. With a headset the mode is left alone and the voices
  are media audio (no echo path; a Bluetooth headset keeps its media profile). The headset can come and go: the route follows,
  the voices' attributes are the join's. The film's ExoPlayer stays `USAGE_MEDIA` with its own focus (`buildVideoPlayer`); the
  earpiece is no device of the media strategy, and nothing here takes focus; `VideoPlayerActivity.volumeControlStream` is
  `STREAM_MUSIC`, so the volume keys are the film's whatever the mode. The ducking multiplies the player's volume (`setGain`); the
  speed nudges of `correction` use `setPlaybackSpeed`. «Лучше в наушниках» is shown once at the join when there is no headset.
- The levels the ducking needs: each remote track's RMS (decoded 16-bit samples, `AudioTrackSink`, every 50 ms; the server's
  active-speaker news lags by ~300 ms), and this device's own from the sender's statistics (`media-source` `audioLevel` every
  100 ms: after the echo cancelling and noise suppression, never the raw microphone that carries the film). Another member's voice
  ducks the film only after 200 ms at the threshold (`Ducker(remoteSustainMs = DUCK_REMOTE_SUSTAIN_MS)`; the iPhone's Ducker has
  the same wait, the web's has none yet).
- The feature is off unless the server answers `GET /api/me/together/config` with `available: true` (the voice service is set
  and answers). Then there is no button (an administrator too: the setup block is in the web's server settings, not in the
  player), no event stream, no invitation check and no banner; `TogetherFollower` asks once per start of the app's first
  screen (again every 30 s only while the call itself fails).
- The manifest: `RECORD_AUDIO` and `android.hardware.microphone` (not required), `MODIFY_AUDIO_SETTINGS` (the audio mode and
  the speaker route; neither the library's nor WebRTC's manifest declares it); the library's `CAMERA`,
  `FOREGROUND_SERVICE_MEDIA_PROJECTION` and `ScreenCaptureService` are removed (`tools:node="remove"`). The microphone is asked
  for when a session is started or joined, asynchronously: the room and its data channel come up first and the microphone after
  (a refusal goes on without it, the capsule shows the crossed microphone and the hint with a way to the app's settings).
- Invitations: the banner (`InviteBanner`) is over every page and over the player; «Смотреть» opens the player with the
  session's id and the place the others are at (`VideoPlayerActivity.startTogether`, `firstStartAtMs`), which joins it (a join is
  repeatable); «Позже» only hides the banner (nothing is declined; it comes again after a restart of the app). A link
  `antresol://together/<id>` (VIEW, not BROWSABLE; any app can send it) only shows the banner for that session
  (`TogetherInvites.offerLink`): joining, and so the microphone, takes a tap on «Смотреть».
- Where the capsule sits: just under the player's top bar, in the middle (the bar holds the title and the tools, a title can be
  as wide as the picture); it hides with the controls. The reactions open as a pill of their own under the capsule (the faces
  and the speaking ring stay), and what is sent stands in a column at the left edge above the bar of controls, the newest at the
  bottom, the older ones fainter, four at most, fading over two seconds (the web's own). While the controls are shown the notes
  (a caption, a refusal, «Лучше в наушниках») sit under the capsule and its row; hidden, at the top. The speaker's name shows
  over the picture only while the controls are hidden. Colours are the palette's (`Hairline`, `Label`).
- Leaving: the capsule's red button, closing the player and a profile switch leave the session (`POST /leave`); the server
  closing it shows «Совместный просмотр завершён». The session lives with the player, not with the activity: the controller is in
  the view-model store (`PlayerTogether`), so a change of configuration (language, rotation) finds the same room and microphone,
  and the store's clearing (closed, removed from the recents, destroyed by the system) leaves the session and closes the room.
  Nothing survives the process: a restored player starts alone. The room is joined again for as long as the session lives (2, 5, 10, 20, then
  every 30 s; it stops on 403/404/410), asking the server for a fresh pass; meanwhile the capsule says «Нет связи» and the
  server's snapshot is read every 5 s, the film following it.
- Rules the model keeps (a port of the web's `engine.ts`; the server's `docs/together.md` has the data-channel table): the first
  load of a title is not buffering and a newcomer puts nothing of its own (it follows the snapshot, and seeks, once it has a
  picture); a film not started yet is waited for by the arrival `wait`s (the host starts it when everyone joined has a picture);
  of two places with one seq the server's wins (a peer's own at the same seq is not taken; the loser of a 409 tells the room the
  server's, marked `server: true`); an action the server did not hear uses up no seq and is put again after the next sync; the
  next episode is put to the server first and moved to once it took it (403: nobody goes, the room stops at the end, this device
  says why once); the speed is asked of the player on every beat; a title that has ended stays at its end; speakers and waiters
  are matched by the room's identity (never by name); a play or pause from a headset, the notification or picture-in-picture is
  the viewer's and is put.
- Away: with the app in the background (another app, the lock screen) the microphone is muted (Android silences it without a
  foreground service of type microphone, and the face would look live), stays muted on the way back and shows crossed out, and the
  others' voices are held (the room goes on: data, the film's place, the picture); in a picture-in-picture window the voices are
  heard while the film plays, and held while it does not (`TogetherPlayer.away`). While the voices are held `AudioRoute` is given
  back as well (`AudioRoute.forVoices`: the mode as it was, the speaker no longer forced; the volume keys, the other apps' audio
  and the "in a call" state of some phones are then the system's); on the way back it is taken again and the outputs looked at anew.
  A microphone that comes on as the app goes away (the system's question was open) is muted again at once.
- Known gaps: Bluetooth microphones are not routed (the headset's mic is not used; the phone's is); the voices' attributes are
  decided at the join (a headset that comes later changes the route, not the voices' usage); the server does not say each member's
  room identity, so a speaker is matched by what it has sent or by a name that only one profile has (`TogetherMember.uid` is
  read when the server adds it); the release APK carries the voice library's WebRTC (about 25-30 MB on the universal APK; the
  per-ABI and the Play bundle are smaller).
- Tests: `TogetherModelTest`, `TogetherInvitesTest` (ui-common), `DuckerTest` (core), `AudioRouteTest`, `SenderLevelTest` and
  `TogetherUiTest` (phone: the capsule, the sheet, the banner, the overlay; screenshots in
  `mobile/build/screenshots/together-*.png`).
- Still to be seen on phones (not verified): the film on the speaker, not the earpiece, and not ducked by the system, with the
  session in communication mode; the voices on the speaker, the volume keys moving the film; that the platform's canceller
  takes the film out of the microphone on a Pixel and a Samsung (the capsule's own glow and the film's ducking stay quiet while
  only the film plays); that the sender's `audioLevel` is the post-processing one; the mode and route back after leaving.

## Title logos (18.12)

- The server's `logo` (a card's and an item's; `""` unless its text is in the profile's language or it has none) is drawn in place
  of the title's words on the Home hero (phone and TV) and the header of a title page (phone and TV). `TitleLogoBox` + `TitleArt`
  live in `:ui-common` (`components/TitleArt.kt`); each app's sizes are `TitleLogoSizes` (`mobile/ui/components`, `tv/ui/components`).
  `TitleInfo` (`/api/title`, a title off the library) gained `logo` and `asItem()` passes it on.
- `TitleArt(title, logoUrl, box) { fallback }`: no logo URL → `fallback()` alone, exactly as before (the screens' own `Text`, with
  their tags `hero-title` / `detail-title`). With one, the fallback stays up while the logo loads and if it fails (no empty gap), and
  the words fade into the logo once it is loaded, the place easing to the logo's size (`AnimatedContent`). The logo fits its box on
  its own shape (`ContentScale.Fit`, scaled up or down: `sizeIn` + `aspectRatio` of the loaded picture), no background, and is
  asked for as the original (`AntresolImageLoader.TRANSPARENT`: the server's `?w=` copies are JPEG, a black box behind the
  letters). The shape of a logo shown lately is kept by URL, so a hero page that comes back into view is laid out at the logo's
  size from its first frame. `contentDescription` is the title; the logo's test tag is `title-logo`.
- Sizes (dp), the iPhone app's `Tokens.Card.logoWidth / logoHeight / logoHeightPage` on the phone: Home hero 360 × 96 (a phone on
  its side, where the title is one line: 280 × 56), title page 360 × 110. TV (960 × 540 canvas, 46 sp title, 620 dp text column):
  hero 420 × 110, title page 420 × 120. A box is a limit: a 4 : 1 logo is as wide as the page lets it be, a squarer one as tall.
- Not done: the Continue Watching cards. On Android they are a 16:9 picture with the title as text *under* it (iOS puts the title
  over the art, where its logo goes); there is nothing over the art to replace. A redesign to the iOS card is a separate decision.
  The web also trims a logo's transparent margins and turns black type white (`data-dark`); neither is done here (nor on iOS).
- Tests: `SampleDecodingTest` (logo on the item, card and title samples), `PhoneTitleLogoUiTest` and `TvTitleLogoUiTest` (hero and
  page draw the logo; text without one, while it loads, when it fails; the original is asked for; the box is not passed), against
  `FakeServer(logos = true)` (the series has a 4 : 1 wordmark; `logosBroken`, `logoHold`). `scripts/fake-server.py` serves a
  wordmark logo for the same (series) cards. Screenshots: `{mobile,tv}/build/screenshots/logo-*.png`.

## In-app updates (18.12)

- «Доступно обновление» [Обновить] [Позже] on Home: the phone shows a glass banner under the header (`UpdateBannerCard`,
  `mobile/ui/home/UpdateBanner.kt`, the palette's `AccentPillButton` / `GlassPillButton` / `ProgressBar`); the TV a glass card
  under the hero, in the style of the «Продолжить на TV» banner (`UpdateCard`, `tv/ui/home/UpdateCard.kt`), its pills reached
  with Down from the hero. A focused TV pill that goes away («Позже») gives the focus back to the hero.
- Two sources. **The server** (`:ui-common` `update/ServerUpdateModel`, phone and TV): `/api/about`'s `androidApp`, the latest
  GitHub release of this repository as the server read it (the device never asks GitHub; the release carries its version
  code, docs/RELEASE.md). Offered while its version code (`tvVersionCode` on the TV) is above `BuildConfig.VERSION_CODE`;
  title «Доступно обновление (1.0.0 · 93)». «Обновить» opens the Play page (`market://details?id=…`, else https), or the
  GitHub release for an install not from Play. Asked on each resume, at most every 30 min (again on the next resume while no
  server answered). **Google Play** (`:mobile` `update/`, phone only: `AppUpdateModel`, `AppUpdateSource`,
  `PlayAppUpdateSource`, `AppUpdateHost`): Play's in-app FLEXIBLE / IMMEDIATE flows as before (4-hour throttle, priority ≥ 4
  required, download bar, «Перезапустить»), only for an app Play installed. `PhoneUpdates` shows Play's offer while Play has
  one, the server's otherwise; «Обновить» goes where the offer came from.
- The TV has no Play library (`com.google.android.play:app-update` is a `:mobile` dependency only): Play's in-app updates do
  not exist on Android TV.
- «Позже» keeps the version code in prefs (`antresol_app_update`, shared by both sources); the offer comes back for a newer one.
- Tests: `ServerUpdateModelTest` (ui-common), `AppUpdateModelTest`, `PlayAppUpdateSourceTest`, `PhoneUpdatesTest`,
  `UpdateBannerTest` (mobile), `UpdateCardTest` (TV, D-pad).
- Not seen on a device: Play's real dialogs (only an internal-testing release with a higher version code shows them).

## «Обновите Antresol»: the client protocol (18.12)

- Every call to the server says `X-Antresol-Client: android/1.0.0 proto=1` (`androidtv/…` on the TV;
  `core/api/ClientProtocol`, set in each `Application.onCreate`, added by `AntresolHeadersInterceptor`). `ClientProtocol.LEVEL`
  is the level this app speaks.
- The server refuses an app below its platform's `minClientProto` with `426 {"error":"client_too_old"}` on any `/api/` call
  and lists the levels in `/api/about`. Either one sets `ClientProtocol.tooOld`, and each `MainActivity` shows a full-screen
  «Обновите Antresol» (`TooOldScreen`, phone and TV) in place of everything: logo tile, title, one line, one pill «Открыть
  Google Play» (focused on the TV), or «Открыть GitHub» for an install not from Play. Back on the TV leaves the app.
- When to raise `LEVEL`: with the server's `minClientProto` (its docs/apps.md), when the server drops something the older
  apps need.

## Palette

Colours, type sizes, corner radii and focus scales are named in `ui-common/.../ui/theme`; both apps take them from there.
`PaletteTest` (in `:ui-common:testDebugUnitTest`) reads every module's main sources and fails on a raw colour, `.sp` size
or radius outside that package; what stays raw (icon outlines, alpha masks, the QR code, the setup web page, launcher and
notification XML) is in its allow list with the reason. White, filled or outlined, is focus on the TV: a main button is a
lighter fill at rest.

Paddings and gaps have a scale too (`AntresolSpacing`: 4, 8, 12, 16, 20, 24, 32). Only some phone screens use it yet, so
`SpacingTest` counts the numbers left in paddings and gaps, and the colours that make their own alpha, and lets the counts
only go down: lower its limits when you move a screen to the tokens.

## No reader on the TV (29 December)

The TV has no comic reader any more (`ui/comics`, `ComicReaderRoute`, `ComicTarget` are gone): nothing on the TV leads to
books, and comics are read on the phone or the web. The phone's reader and what it uses in `:core` stay.

A comic's page can still open from an answered request («My Requests», «Requests»). As an e-book's page does, it says where the
comic is read (`comic_unavailable`) and has no «Семья» line, as nobody's place can be continued there. A series keeps «Want to
Read» and its volumes; a volume, which cannot be wanted, has «All Volumes» (`action/series`), so the focus has somewhere to be.
Test: `TvComicPageUiTest`. The store's TV posters lost «Books»; the other TV captures still show the old «Books» tab in the
navigation and want taking again.

## Pull to refresh takes only a finger's scroll (29 December)

Compose reports the scroll that brings a focused control into view as `NestedScrollSource.UserInput` (`ContentInViewNode`). At the top of a page the
list cannot take it, material3's pull-to-refresh counts the rest as a pull that nobody lets go of, and the sign stays on the page: seen on Home after a
sign-in submitted with a keyboard's Enter (and reported after the player). `RefreshBox` keeps the leftover unless a pointer is down. It also puts the
sign away after every pull, as material3 only does when `refreshing` changes. `RefreshBoxTest`.

## A reader never writes over a newer place (30 December)

Every reader's place goes through `ServerPlace` (`:core`, `reading`): it keeps the server's place as last known (locator and `updatedAt`), asks
`GET /api/progress/{id}` before each write and writes only while the server has not moved from it; else the reader goes to the server's place. A
move is kept on the device (`UnsentPlaces`) until the server has it, and goes at the next start, sign-in or opening if nobody has read on since.
The server's clock is never compared with the phone's. The comic and PDF screens do not save their scroll with the screen's state: a restored
page would pass for a turn. A player back from the background does not write the place it stood on again (`PlaybackReporter.standing`).

## Drawn covers and a one-line «Play»

- A book or an album without a picture (none given, or its address fails) is a drawn cover: the title and, smaller, the
  author on the gradient (`ArtworkImage(author = …)`, `ui-common/.../PosterImage.kt`). The title takes the largest size at
  which it stands whole in four lines with no word cut; a square box gives the author one line, a tall one two. Used by the
  phone's search cards (author: the card's `detail` without its year) and by the phone and TV tiles of books, audiobooks
  and albums (author: `Card.subtitle`). Boxes narrower than 96 dp keep the initial. A card's `poster` may be a server path
  or an absolute address; the loader adds the Bearer header for the server only.
- «Play» of a title off the library has no second line with the offer's details; the list beside it tells them.
  Tests: `CoverTitleTest` (`mobile/build/screenshots/covers*.png`), `PhoneCardsUiTest`, `PhoneWaysUiTest`, `TvWaysUiTest`.
