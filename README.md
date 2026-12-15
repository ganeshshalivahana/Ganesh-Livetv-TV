# Ganesh Live TV

A standalone Android TV & phone IPTV player with a built-in 106-channel Telugu/general playlist, live EPG guide, HD enhance, and a full premium feature set — built for the remote (D-pad) first, touch second.

## Features

- **Split browse home** — all channels in a left list, live preview (with sound) of the focused channel on the right; no clutter, no ads
- **Remote-first controls** — arrows browse, OK opens full-screen, Up/Down or CH± zap while watching, digits (e.g. `9`, `105`) jump straight to a channel number, Guide/Menu keys open the guide/settings
- **Fullscreen player** — opens clean; OK shows glass controls with an EPG panel (Now/Next/upcoming + reminder bells), auto-hides after 4s, channel-number OSD on every zap
- **EPG** — values from Open-EPG / iptv-epg.org, streamed XMLTV parse with on-device cache, Now/Next progress, full programme guide with search + reminders, cable-style time grid, keyword alerts, and a “For You” rail
- **Premium playback** — HD enhance (Lanczos upscale on phones), quality selector (Auto–360p), live stream-info overlay (resolution/fps/bitrate/buffer/behind-live), audio & subtitle track picker, timeshift (pause live, −30s, back-to-live), audio-only mode, sleep timer, picture-in-picture
- **Video size** — fullscreen fills the whole screen on any TV/phone size: **Fill** (crop-to-fill, default, no black bars), **Fit** (whole frame, letterboxed) or **Stretch**; cycled from the player’s aspect button and remembered
- **Multi-view 2×2** — four muted tiles; arrows move focus, CH± changes a tile’s channel, OK toggles its sound
- **Record** — one-tap HLS recording from the player to local storage
- **Playlists** — built-in playlist, open any `.m3u` file or URL, saved-playlist library, channels-in-current-file browser, channel manager (hide channels everywhere, reorder favourites)
- **Profiles** — Main/Kids with separate favourites & recents, optional PIN gate for leaving Kids
- **Resume last channel**, background audio (foreground service), voice/TV search intents, favourites widget & launcher shortcuts, watch history, backup export/import, performance modes (Fast zap / Stable buffering)
- **Health dots** — green/red stream health per channel with automatic backup-stream fallback and iptv-org auto-repair

## Compatibility

- Android **8.0 (API 26)+**, phones, tablets and Android TV
- Remote-first TV UI with visible focus, digit/CH± zap, Guide/Menu keys
- Responsive layouts for portrait phones, landscape, tablets and TV panels

## Build

```bash
git clone https://github.com/ganeshshalivahana/Ganesh-Livetv-TV.git
cd Ganesh-Livetv-TV
gradlew assembleDebug      # debug APK: app/build/outputs/apk/debug/app-debug.apk
gradlew assembleRelease    # signed release (needs keystore.properties, see below)
gradlew lintDebug testDebugUnitTest
```

### Release signing

Release builds are signed with a private keystore that is intentionally **not** in this repo. To build a release locally, create `keystore.properties` in the project root:

```properties
storeFile=ganesh-livetv.keystore
storePassword=<your-store-password>
keyAlias=ganesh-livetv
keyPassword=<your-key-password>
```

## Download

Signed release APKs are published under [Releases](https://github.com/ganeshshalivahana/Ganesh-Livetv-TV/releases) (`Ganesh-Live-TV.apk`). Sideload on Android TV via ADB:

```bash
adb connect <tv-ip>:5555
adb install Ganesh-Live-TV.apk
```

## Tech

Kotlin + Jetpack Compose (Material 3), Media3 ExoPlayer (HLS) with built-in video effects, SharedPreferences storage, streaming XmlPullParser for EPG. Min SDK 26, target SDK 36.

## License

Personal open-source project. Channel streams are third-party public feeds; please use responsibly and respect stream providers’ terms.
