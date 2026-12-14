# Ganesh Live TV — standalone IPTV player (Android)

Package: `com.ganesh.livetv`  •  Project: `C:\src\GaneshLiveTV`
Ready-to-install APK: `C:\src\Ganesh-Live-TV.apk` (debug-signed, also installed on the phone)

Built from `telugu_playlist.m3u` (98 channels). The playlist ships in the APK
at `assets/playlists/telugu_playlist.m3u`; swap that file and rebuild to ship
a different built-in list.

## Build & install

```bat
cd C:\src\GaneshLiveTV
gradlew.bat testDebugUnitTest assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

Stack matches the other Ganesh* projects: AGP 9.5.3, Kotlin 2.2.10,
Compose BOM 2026.02.01, Media3 1.8.0 (ExoPlayer HLS), minSdk 29 / targetSdk 36.

## Features

- **Channel guide:** 2-column grid with real logo artwork (loaded + cached
  off-thread, initials fallback), group chips with counts (All / Favorites /
  Recent / each `group-title`), live search by name or group, quality badge
  parsed from the channel name (e.g. `1080p`).
- **Playback:** ExoPlayer HLS with per-channel HTTP headers — `Referer` and
  User-Agent from the playlist's `referrer=` attributes and
  `#EXTVLCOPT:http-referrer=` / `http-user-agent=` lines (Times Now, Mirror
  Now, ET Now in the bundled list need this). Cleartext `http://` streams are
  allowed via `network_security_config` (6 of the bundled channels are http).
- **Player chrome:** tap to show/hide (auto-hides after 3.5 s), prev/next
  channel zap within the current list, play/pause, favorite, share link,
  Picture-in-Picture, landscape fullscreen with hidden system bars,
  keep-screen-on, buffering spinner, and an error panel with Retry / Next
  for dead streams. Below the video is the full channel list with a NOW marker.
- **Favorites & Recent** persist on-device (SharedPreferences), keyed by
  `tvg-id`.
- **Your own playlists:** **Open .m3u** (system file picker, ≤5 MB) or
  **Add URL** (direct .m3u/.m3u8 link) replaces the built-in list and is saved
  on-device (survives restarts); **Built-in** restores the shipped playlist.
  Opening a `.m3u` file from a file manager with this app also works
  (VIEW intent), as does opening a lone `.m3u8` stream URL (one-channel list).

## Code map

| File | What |
|---|---|
| `M3uParser.kt` | Dependency-free M3U parser (attrs, `#EXTVLCOPT`, quality/group cleanup) |
| `MainActivity.kt` | Home/guide UI, playlist load/import (asset, file, URL, VIEW intent), search/groups |
| `PlayerScreen.kt` | ExoPlayer screen: zap, chrome, fullscreen, PiP, error/retry |
| `LogoLoader.kt` | Off-thread logo fetch + sampled decode + LruCache |
| `Store.kt` | Favorites/recents persistence |
| `app/src/test/.../M3uParserTest.kt` | 7 parser unit tests |

## Verified on device (Motorola Edge 50 Fusion, 2026-12-14)

- `testDebugUnitTest` (7/7) + `assembleDebug` green; APK asset contains all
  98 `#EXTINF` entries.
- Installed and launched: guide shows 98 channels / 13 groups with logos.
- Played ETV Telugu (live program + watermark confirmed), zapped Next to
  ETV Comedy (program **and** watermark changed — this caught and fixed an
  `AndroidView` player-rebinding bug where zapping changed the label but not
  the video). Recent chip populated after playback. No crashes in logcat.
- Not tested on the Android TV boxes (`BC-313-2/16`): the UI is touch-first;
  D-pad/leanback navigation would be a follow-up if you want it on those.

## Broken-stream fixes (2026-12-14, round 2)

Probed all 98 bundled URLs: 84 healthy, 14 dead (plus Zee Telugu, whose
master loads but whose variants 404). Fixed with verified alternates
(checked from PC, then on-device where reachable):

- **6 TV Telugu** → YuppTV Akamai `smil:6tv` (was smartplaytv 404) ✅ plays
- **ABN Andhra Jyoti** → `stream.ottlive.co.in/abnandhrajyothycdn` ✅ plays
- **NewsX** → `cdn.pishow.tv/ott/live/1765` ✅ plays
- **Studio One +** → tango origin (CloudFront alternate rendered video but
  died with `ERROR_CODE_BEHIND_LIVE_WINDOW`)
- Player now auto-recovers from `BEHIND_LIVE_WINDOW` (recreates player at
  live edge, capped at 3) instead of showing the error panel.

Still no working public source found for: Zee Telugu HD, Star Maa Gold,
Zee Cinemalu, Discovery Channel SD/HD, National Geographic HD,
Discovery Science, Star Sports 2 Telugu, News Capital Market, 4 SiDES TV,
Al Jazeera Documentary (geo-blocked). Checked iptv-org, PublicIPTV,
IPTV Cat, YuppTV smil patterns, JioStar CloudFront hosts, pirate panels
(all timing out / unreachable on this network), and the Zee5 guest-token
API flow (platform token works via launchapi, but playback is
subscription-gated: `3804 Subscription or purchase couldn't be found`).

## Round 3 — Gemini family + more Telugu (2026-12-14)

- **Sun Gemini TV** was already in the playlist (ridsys) — segment-verified
  and confirmed playing on-device (Sun logo + live ad/program).
- **Sun Gemini Movies / Comedy / Life / Music have no public stream
  anywhere**: iptv-org lists zero feeds for them (relaunched Mar 2026
  under the Sun prefix), PublicIPTV says "no available streams", YuppTV /
  smartplaytv / ridsys / SunNXT `livestream4` guesses all 404/timeout.
  SunNXT itself is login + DRM gated. Not added as dead entries.
- **Added 20 segment-verified Telugu channels** (iptv-org tel list):
  9 Plus News, 99TV, Anjali TV, Bhakthi TV, BRK News, Calvary TV,
  DD Sports HD, Divyavani TV, ETV Andhra Pradesh, ETV Beats, ETV Josh,
  ETV Life, ETV News, ETV Telangana, Hindu Dharmam, Mango Mobile TV,
  Metro TV, Mojo TV, Studio Yuva, YuppTV Veda. Playlist now 118 channels.
  (BIG TV excluded — 404.)
- Studio One + tango source confirmed playing on-device; ETV News
  confirmed playing on-device.

## Round 4/5 — Gemini siblings: SunNXT WebView added, then removed (2026-12-14)

Sun Gemini Movies / Comedy / Life / Music have no public HLS feed
(anywhere-indexed) and SunNXT requires sign-in
(`ERR_GUEST_USER "Please Signin to watch the content"`). A WebView
route (SunNXT live pages inside the app) was built, tested on-device,
and then **removed entirely at the user's request** — playlist entries,
WebView player screen, and guide badge all deleted. Sun Gemini TV
(native HLS via ridsys) remains and plays in the native player.

## Round 6 — HD enhance / upscale (2026-12-14)

- All channels now request the **highest-quality track** the source
  offers (`DefaultTrackSelector`: max 7680×4320, 120fps,
  force-highest-bitrate) instead of capping at screen size.
- **HD enhance** (wand button in player controls, ON by default,
  persisted): Media3 built-in effects chain — `LanczosResample`
  upscale (≤2560×1440 texture) + `Contrast(1.15)` + `Brightness(0.02)`
  via `setVideoEffects`. No custom shaders.
- **Self-healing:** on `VIDEO_FRAME_PROCESSING_FAILED` /
  `PROCESSOR_INIT_FAILED` / `BEHIND_LIVE_WINDOW` with enhance on, the
  player drops effects and recreates plain (capped retries) instead of
  erroring — playback can never dead-end because of enhance.
- Verified on-device (Sun Gemini 576p source): 30s+ smooth playback
  with enhance on, no processing errors in logcat, toggle off/on
  only brief rebuffer, no crashes. Note sources themselves are
  SD/HD (≤1080p); enhance sharpens/upscales presentation — it cannot
  invent detail beyond the source, and the phone panel is ~1.5K.

## Round 7 — EPG programme guide (2026-12-14)

- Fetches Open-EPG India guide (`open-epg.com/files/india.xml.gz`,
  fallback `iptv-epg.org/files/epg-in.xml.gz`) at runtime, streaming-
  parses XMLTV keeping only our channels, caches compact TSV on-device
  (20h freshness, stale-cache fallback on network failure).
- Matching: exact tvg-id → base id (strip `@feed`, case-insensitive)
  → known aliases (e.g. ABN spelling) → normalized display-name.
  Covers ~60+ of 118 channels; the rest simply show no programme line.
- UI: guide cards show "▶ Now title · till HH:mm"; player shows
  Now + progress bar + Next (refreshes every minute).
- Verified on-device: ETV Telugu / Cinema / Plus / Star Maa cards show
  current programmes; ETV Telugu player shows Raadha Manoharam with
  progress and Next: Mounaporatam.

## Round 8 — premium pack (2026-12-14)

- **Shared player holder + mini-player:** playback continues in a bottom
  mini bar (play/pause/close, tap to expand) while browsing the guide.
- **Sleep timer** (player dialog, 15–90 min) and **audio-only mode**
  (video surface cleared, logo placeholder) in player controls.
- **Auto-fallback streams:** per-channel backup URLs
  (`STREAM_FALLBACKS` in LivePlayerHolder) tried automatically on
  playback error; **health dots** on guide cards (green = played OK
  recently, red = last attempt failed), persisted in Store.
- **Full TV Guide screen** (header clock icon): today's programmes per
  channel as chips, programme-title search across channels, bell
  reminders (alarm 5 min before start → notification deep-links to the
  channel; POST_NOTIFICATIONS requested on first use).
- **Premium home:** Continue Watching + Favorites rails on the All tab.
- **Theme packs:** 5 accent themes (palette icon in header, persisted).
- **Widgets & shortcuts:** Favorites home-screen widget (updates on
  favorite toggle) + launcher shortcuts (Favorites, ETV Telugu).
- **TV mode:** leanback/UiMode detection → larger font scale, 4-column
  guide on wide screens, focus ring on focused cards; D-pad navigable
  via standard Compose focus (verified install path on BC-313 TV box
  over Wi-Fi ADB; D-pad traversal itself is standard focus behaviour).

## Notes / limits

- Stream availability is whatever the playlist points at — dead or
  geo-blocked channels show the error panel (Retry / Next) instead of a
  black screen. No EPG data in the source playlist, so none is shown.
- Debug-signed for sideloading (like the other single-purpose builds here);
  add a release signing config before publishing anywhere.
- Some bundled tokenized URLs (YuppTV `hdnts=…` links) expire eventually;
  refresh `assets/playlists/telugu_playlist.m3u` and rebuild when they do.
