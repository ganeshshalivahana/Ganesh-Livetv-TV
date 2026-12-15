# Ganesh Live TV — End-to-End Audit Report

Date: 2026-12-15 · Scope: full codebase (18 Kotlin files, ~7,100 lines), build config,
manifest, network config, plus live device testing on 2 TVs + 1 phone connected over ADB.
Method: three parallel read-only deep reviews (UI/navigation, playback/system,
data/network/security), every load-bearing claim re-verified in source by the coordinator,
fixes applied, unit tests added, full build/lint/test/device verification.
No secrets are printed in this report (a previously committed signed stream URL is
referenced generically).

> Note: this audit round also includes the earlier same-day fullscreen-fill fix
> (Fill/Fit/Stretch video size) that was already in the working tree.

---

## 1. Overall application health

**Assessment: healthy local-first Android app with no backend, auth, or server database**
(SharedPreferences + private files only). The architecture is coherent: one shared
`LivePlayerHolder` (single ExoPlayer), one `Store`, state hoisted in `MainActivity`.
The audit found **no Critical issues** and no defects that lose existing user data.
Risk concentrates in (a) untrusted-input handling (playlists/EPG/logos/backups come
from third parties), (b) a few silent-failure paths (recorder, reminders, backup
success signalling), and (c) TV/phone navigation-state edge cases.

**Production readiness: CONDITIONALLY READY** — no blocking (Critical/High) issues
remain unfixed in the tested scope; specific unverified areas and accepted residual
risks are listed in §8.

## 2. Issues discovered and fixed

Severity uses the audit's Critical/High/Medium/Low scale. "Verified" = claim re-read
in source before fixing.

### High

| # | Issue | Root cause | Fix | Verification |
|---|-------|-----------|-----|--------------|
| H1 | Shared ExoPlayer surface race preview↔fullscreen could leave black/frozen video | Two `PlayerView`s bound the same player with bare assignments; Compose disposal order unspecified; Media3 requires `switchTargetView` transitions | `LivePlayerHolder.bindPlayerView/unbindPlayerView` using `PlayerView.switchTargetView`; both views bind in factory+update and unbind on release | Live on TV .5: home preview → fullscreen → controls → back, picture clean throughout (screenshots) |
| H2 | Kids profile bypass via Settings channel lists and PIN reset | Settings received the unfiltered playlist; "Set PIN" needed no old PIN | Settings gets profile-filtered list in Kids; setting a new PIN when one exists requires verifying the current PIN first ("verify" mode) | Code-traced; PIN dialog flow compiled + tests below |
| H3 | Returning home destroyed browse state and auto-zapped mini-player to channel 1 | Home subtree disposed under overlays; `previewId`/list state were local `remember` | `homePreviewId` (rememberSaveable) + `LazyListState` hoisted to MainActivity, forwarded via TvHomeScreen; preview auto-play suspended while a mini session is active | Live TV home shows restored focus/row after player round-trip |
| H4 | Preview audio kept playing inside Settings/Guide/MultiView with no stop control | Navigating away unmounted the preview surface but never silenced the holder | `holder.setMuted(true)` on entering Guide/Settings/MultiView; unmute on return | Code-traced all entry/exit sites |
| H5 | TV home had no loading/error states (empty home forever on failure) | Loading/error UI existed only in the phone branch | TV branch renders the same spinner + error/Retry UI; also receives the group-filtered list like phones | Code-traced; launch verified on TV |
| H6 | Selected-group filter was a trap on phones (set by shortcut/profile switch, no UI to clear) | No validation of `selectedGroup` against visible groups; profile switch didn't reset it | Effective-group validation in `displayed`; `applyProfile` resets group+query | Code-traced |

### Medium

| # | Issue | Fix |
|---|-------|-----|
| M1 | Auto-repair race: stale repair job could hijack a same-channel replay | Playback-generation counter captured at repair launch, checked on completion; `stop()` cancels repair children and clears index cache |
| M2 | Behind-live-window errors permanently disabled HD enhance (effects branch ran before its retry path) | Removed `BEHIND_LIVE_WINDOW` from `isEnhanceFailure` (kept its seek-retry); synchronous `setVideoEffects` failures now sync holder/store/UI |
| M3 | Recorder decoupled from playback (kept recording old channel after zap; storage failures silent; disk-full looped) | Auto-stop on channel change/`holder.stop()` (+toast on zap), `recordingError` state surfaced as toast, terminal `IOException` handling, `.tmp`+rename finalize, ms-stamped collision-proof names, `.ts`-only listing |
| M4 | MultiView tiles ignored per-channel Referer/UA (403 → silent black), no error state, no touch workflow, CH± inverted | Per-channel player rebuild with headers, per-tile error label, tap=sound/long-press=open, prev/next tile buttons, CH direction swapped (also fixed in Player) |
| M5 | Reminders lost on reboot while bells stayed "on"; <5-min programmes silently never fired | `BootReminderReceiver` (+permission) re-schedules future manual reminders, forgets future keyword-alert keys for next-launch rescheduling; `schedule()` returns Boolean, fires ASAP inside lead window, callers only persist bell on success |
| M6 | PlaybackService lifecycle: stale notification/service in foreground; FGS start failure swallowed | `stopService()` on resume when bg-audio on; start failures logged |
| M7 | External VIEW/BROWSABLE playlist intents silently overwrote the persisted playlist (any app/browser) | External loads are session-only (`persist=false`); in-app loads still persist; previous `custom_playlist.m3u` backed up to `.bak`, atomic temp+rename writes |
| M8 | EPG download had no decompressed-size/time budget (gzip-bomb/slow-drip DoS on TV boxes) | 256 MB counting-stream cap, 180 s parse deadline, display-name retention cap |
| M9 | Backup import read unbounded file into memory | Capped reader (5 MB) — this was also the first fix of the session |
| M10 | Player EPG-panel reminders never requested notification permission (bell ON, never alerts on Android 13+); Guide ignored denial | MainActivity permission launcher for player path; Guide only saves reminder when granted; keyword alerts skip (unmarked) without permission |
| M11 | Failed voice search auto-played last channel (resume effect re-armed) | `resumedDone` set before matching, regardless of outcome |
| M12 | URL dialog closed/discarded input on invalid entry | Validate-first, inline error, dialog stays open |
| M13 | Guide Back exited guide instead of clearing search first | Query-clear BackHandler stage + clear (×) button |
| M14 | Saved URL playlist marked active after failed download; corrupt saved FILE adopt threw uncaught | Active flag only on success; FILE adopt wrapped with error toast |
| M15 | Deleting a recording didn't refresh the list/count | `recordingsTick` in the remember keys, bumped on delete |
| M16 | Keyword alerts added at runtime never scheduled until restart | Scheduling effect keyed on `alertKeywordsState` too |
| M17 | Player controls auto-hid behind open dialogs | Auto-hide suppressed while Quality/Tracks/Sleep dialogs open; closing restarts timer |
| M18 | Sleep timer silently cancelled by Back-to-mini; firing left stale mini state | Deadline hoisted to MainActivity (survives mini-player), fires centrally clearing mini+player, mini bar shows remaining setting |
| M19 | Browse-home NOW/progress frozen at first composition | 30 s tick hoisted in SplitBrowseHome, passed to panes |
| M20 | EPG cache freshness (any-overlap) served stale guide after playlist switch for up to 20 h | Freshness tied to exact channel-set tag stored in cache header |

### Low (fixed)

- Signed fallback stream URL with embedded token removed from source (see §6; history purge/rotation still owner's action). Auto-repair https→http downgrade removed (upgrade-only). Repair-index and recorder-playlist fetches capped (8 MB / 5 MB); recorder segments capped at 16 MB with post-download cancellation recheck.
- `play()` fast-return no longer strands an errored player (falls through to reload); per-channel track picks/overrides cleared on zap.
- Parser sanitizes `tvg-id` (`|`, tab, controls), strips non-printable header chars, caps UA/Referer/logo lengths.
- Logo decode samples by long edge (extreme-aspect images) and catches `OutOfMemoryError`; logo LruCache budget corrected from 192 **KiB total** to 8 MiB.
- Backup import: validate-first, accent/perf allowlists, string/array caps, single `commit()` flush, profile restore gated by the Kids PIN, all mirrored UI state + holder settings refreshed. Export/save-as toasts only after actual write/registration.
- PIN: salted PBKDF2-HMAC-SHA256 (310k iterations, `v3:` format) with legacy migration on first successful unlock; 5-failure/30 s lockout with synchronous commits; mode-specific dialog errors, field cleared on failure, TV focus request; verify-before-replace (in H2).
- Deep-link/search resolution restricted to the profile-visible list (Kids cannot be bypassed by naming an adult channel id).
- Player top controls clear the status bar/cutout (`statusBarsPadding` — the one screen missing it); `navigationBarsPadding` on home/guide/settings/multi-view roots and mini bar.
- Welcome overlay: Back completes welcome instead of exiting forever, card scrolls in landscape, search/deep-links deferred until dismissed.
- Theme accent now rebuilds the Material color scheme on change (was a one-time gold snapshot).
- TV font scale now scales the user's setting instead of discarding it.
- Glass drawBehind brushes remembered by size (was allocating per draw); pill buttons enforce 48 dp min height; assorted touch targets raised to 44–48 dp (header buttons, player circles, guide grid toggle + Watch, settings back/manager, browse favourite).
- "Channel health marks" row was a dead no-op styled as actionable — now actually clears marks (store + UI refresh + toast).
- Player queue scrolls to the NOW channel on open/zap; mini-bar reopen goes through `play()`; phone subtitle counts visible (profile-filtered) channels.
- Guide reminder icons have dynamic content descriptions ("Reminder on/off").
- Whole-screen 1 Hz recomposition while paused: ticker/readout moved into `PlaybackReadouts` leaf; AndroidView update still rebinds safely via holder.
- EPG dates: strict parsing (no lenient rollover) + offset-less fallbacks; cache writes atomic (tmp+rename).

### Investigated, claimed, but not confirmed (no change made)

- **Settings/Guide TV focus borders "dead"** (sub-agent claim): Compose `onFocusChanged`
  on a parent does receive descendant focus events, and the identical pattern visibly
  works on the live TV home rows (gold border in screenshots). Treated as likely false
  positive for the sub-lists; not churned. Guide list-mode chips did get explicit
  focus borders regardless.
- **Programme-guide time grid focus borders** (grid mode): not reworked; list mode
  chips now highlight. Remaining polish item.

## 3. Fixes completed — files changed

20 tracked files modified (+1 new test file, +this report). Highlights:
`LivePlayerHolder.kt` (surface binding, generation guard, enhance/track/error fixes,
token removal, downgrade removal, capped repair fetch), `MainActivity.kt` (navigation
mute, group validation, TV loading/error, sleep hoist, home-state hoist, URL/PIN/backup
dialogs, external-playlist session-only load, `.bak`+atomic writes), `PlayerScreen.kt`
(CH±, auto-hide vs dialogs, sleep params, PiP feature check, queue scroll, readouts leaf,
status-bar insets, 48dp targets), `BrowseHome.kt` (hoisted preview/list state, NOW ticker,
insets, targets), `MultiViewScreen.kt` (headers, errors, touch, CH±), `GuideScreen.kt`
(back stages, clear search, chip focus, labels, insets), `SettingsScreen.kt` (health
clear, insets, targets), `Recorder.kt` (errors, tmp finalize, caps), `Reminders.kt`
(Boolean schedule, boot receiver, name store), `PlaybackService.kt` (stopService, logging),
`Epg.kt` (budgets, strict dates, channel-tagged atomic cache), `Store.kt` (PBKDF2 PIN +
lockout, commits, health clear, forget-alerted), `M3uParser.kt` (sanitization),
`LogoLoader.kt` (cache size, sampling, OOM catch), `Glass.kt` (remembered brushes, pill
min-height), `Theme.kt` (dynamic scheme), `TvHomeScreen.kt` (state forwarding),
`AndroidManifest.xml` (boot permission + receiver), tests (`AuditFixesTest.kt` new,
`AuditRegressionTest.kt` extended), `README.md` (video-size feature note from earlier fix).

## 4. Performance report

| Metric | Before | After | Method |
|---|---|---|---|
| Release APK size | 4,335,406 B | 4,368,491 B (+0.8%) | `app-release.apk` (R8) |
| Cold start (TV .5, force-stop → launch) | not measured baseline (build was UP-TO-DATE cached) | **986 ms** TotalTime | `am start -W` on device |
| Unit tests | 12 tests, 0.14 s suite time | 19 tests, pass | Gradle test reports |
| Lint (debug) | 68 issues (0 errors) | 80 issues (0 errors; +12 style warnings from new code, mostly `UseKtx`/`ApplySharedPref` on non-critical prefs; PIN/boot paths use `commit()`) | lint XML report |
| Logo caching | 192 KiB total budget — effectively no hits | 8 MiB LRU | code + unit test on constant |
| Player recomposition while paused | whole screen @1 Hz | leaf readout only @1 Hz | code (tick moved to `PlaybackReadouts`) |
| Glass brushes | allocated per draw | remembered per size | code |

No benchmark harness exists in the project; no before/after frame-time measurement was
taken (device was in active use by the owner during parts of testing). Cold-start and
smoothness on the TV were observed live (preview→fullscreen clean, no black/frozen frame).

## 5. Testing report

Executed on this machine + connected devices, 2026-12-15:

- `testDebugUnitTest`: **19 tests passed, 0 failed** (M3uParser 8, AuditRegression 4,
  AuditFixes 7: capped readers ×2, enhance-failure codes, parser sanitization, XMLTV
  dates, PBKDF2 determinism/salt, logo cache budget). Four of these were added this session
  explicitly as regression tests (enhance codes, caps, cache size, PIN hash) plus parser/XMLTV.
- `lintDebug`: PASS (0 errors, 77 warnings/3 hints). `lintVitalRelease`: PASS.
- `assembleRelease`: PASS — signed `app-release.apk` (4,368,491 B), installed `-r` (in-place
  update, data preserved) on all three devices at 17:02.
- Device functional (TV 192.168.1.5, 720p panel): cold launch 986 ms; resume-channel enters
  fullscreen filling the panel; home preview plays; preview→fullscreen surface transfer
  clean; controls/EPG panel/stream-info render; Back staging works; no crashes in logcat.
  (The owner was simultaneously using the remote on this TV — a channel change between two
  captures came from the physical remote — so CH± direction could not be isolated by
  screenshot; the swap is code-verified.)
- Phone (Motorola Edge 50 Fusion, Android 14-class): release installed, launch verified
  (`topResumedActivity` = MainActivity, pid alive). Earlier same-day manual testing by the
  owner covered phone playback.
- Boot receiver: explicit `BOOT_COMPLETED` broadcast from shell is rejected by Android
  (protected broadcast) — **not** device-verified; needs a real reboot test. Receiver logic
  reuses the live-tested `ReminderScheduler.schedule` path.

Not tested: emulator matrix (none configured), old-Android API-level devices (only API 26+
devices present), process-death/restore of `rememberSaveable` preview id beyond rotation
(configChanges covers rotation), accessibility services (TalkBack pass by inspection only:
labels, targets, dynamic descriptions), destructive scenarios (disk-full exercised by code
path only, not by filling the owner's devices).

## 6. Security report

No Critical or High vulnerabilities. Mediums fixed: exported-intent playlist hijack
(session-only external loads + `.bak`), unbounded backup import (capped), EPG/recorder/
repair unbounded reads (capped), committed signed stream token (removed from source),
Kids deep-link bypass (profile-filtered resolution). Lows fixed: https→http downgrade,
parser separator/control injection into prefs/headers, PIN hardening (salted PBKDF2 +
lockout + verify-to-replace), backup import validation.

Verified good (no change): keystore/`local.properties` gitignored and untracked; no
trust-manager/hostname-verifier weakening anywhere; all fetchers have timeouts; receivers
(favourites widget aside, required exported) are `exported=false` with immutable
PendingIntents; `allowBackup="false"`; PIN excluded from backup export/import; MODE_PRIVATE
storage only; recordings sanitized filenames in app-specific dir; reminder receiver
non-exported.

Remaining risks (accepted/documented, not silently fixed):
1. **Cleartext HTTP permitted globally** (`network_security_config`) and cross-protocol
   redirects allowed for ExoPlayer — a functional necessity for arbitrary user IPTV
   playlists (many free streams are http-only; hosts are user-supplied). A hostile LAN can
   tamper with streams/logos/EPG. No app credentials are sent, which bounds the impact.
2. **Signed token remains in git history** (removed from HEAD only) and remains valid
   server-side until its expiry — rotate/revoke with the provider and consider rewriting
   history if the repo is public.
3. PIN still only gates a UI profile switch; anyone with the prefs file can flip `profile`
   directly (local threat model; acceptable for a kids filter, not a security boundary).
4. Shared backup files can carry tokenized subscription playlist URLs (by design — the
   backup's payload); warn users before sharing backups.

## 7. Compatibility report

- Build: compileSdk 37, targetSdk 36, **minSdk 26 (Android 8.0)** — unchanged this audit.
  Phones/TVs below Android 8 are not covered (see §8).
- Tested devices: 2× Android TV panels (`BC_313_2_16`, 720p output, ~32″ class) and
  Motorola Edge 50 Fusion phone (1080×2400). Both TVs + phone updated in place, data kept.
- Platform checks from code + lint: inexact alarms (no exact-alarm permission needed on
  API 31+), FGS `mediaPlayback` typed start guarded ≥29 with fallback, notification-channel
  and POST_NOTIFICATIONS flows guarded, PiP now feature-checked, edge-to-edge insets added
  where missing (player top, roots/mini-bar bottom), `configChanges` covers rotation
  without activity recreation, font-scale preference honored on TV.
- Not covered: Android <8 devices, Android Go low-RAM behavior (no such device attached;
  mitigations in place: 480p multi-view cap, sampled logo decode, semaphore-limited fetches),
  foldables/tablets (layouts are constraint-based; phone preview/list breakpoints exist but
  no tablet was tested).

## 8. Remaining issues (not fixed this round)

1. **Dependency upgrades available** (lint `GradleDependency` ×10): Media3 1.8.0 → 1.11.1,
   Compose BOM 2026.02.01 → 2026.12.00, core-ktx 1.17.0 → 1.19.1, lifecycle 2.9.4 → 2.11.1,
   test libs. Deliberately **not** bumped mid-audit (playback-core churn needs its own
   device soak). Recommended as the next step, one family at a time.
2. **minSdk 26** excludes pre-Android-8 phones (~small share). Lowering to 21/23 is possible
   in principle (Media3/Compose floors) but needs an API-level audit pass (several guarded
   calls become real guards) + old-device testing. Owner decision.
3. Git-history purge + provider rotation for the removed signed URL (§6.2).
4. Confirmation dialog for external playlists (currently session-only load — safe but a
   dialog would be friendlier than silent session replacement).
5. Guide grid-mode focus highlight; PiP-mode chrome suppression (controls mostly auto-hide;
   PiP button now hidden where unsupported, lint `PictureInPictureIssue` advice about
   `setAutoEnterEnabled`/source-rect hint not implemented).
6. Lint warnings: 77 (mostly `UseKtx` style, `ApplySharedPref` on non-critical prefs,
   `ConfigurationScreenWidthHeight` ×4, `InsecureBaseConfiguration` = the documented
   cleartext choice, `OldTargetApi`, widget hardcoded strings).
7. Untested-on-device: boot receiver (needs reboot), TV-sub-list focus borders (claim
   disputed, see §2 note), disk-full recorder path (code-only), TalkBack pass.
8. Backup export still includes the `profile` field; restore is now PIN-gated, but export
   could simply omit it. Minor.

## Addendum (same day, post-report): fullscreen zap regression found & fixed

Owner report after the audit build: fullscreen channel-to-channel changes buffered
for a long time and sometimes did not change properly. Root cause was a regression
in this audit's H1 fix: Media3 1.8 `PlayerView.switchTargetView` returns immediately
when old view == new view **without setting the player** (verified in bytecode).
`bindPlayerView` called it with the same view whenever the player was rebuilt
(entering/leaving Sun Gemini's slow-live profile, Referer/UA changes, perf-mode
changes), leaving the view attached to the old released player — black screen with
endless buffering until exiting to home. Fixes:

1. Same-view/new-player-instance now assigns `view.player` directly.
2. Avoids most rebuilds entirely: the player is built with a header-aware
   `DataSource.Factory` that snapshots the current channel's UA/Referer at
   data-source creation (Media3 1.8 has no runtime `setMediaSourceFactory`),
   so UA/Referer-only zaps reuse the player/decoders; rebuilds remain only for
   load-control profile changes (slow-live/perf).
3. Manual track-selection clearing on zap now runs only when the user actually
   made a manual pick (previously `setParameters` on every zap).
4. `keepContentOnPlayerReset=true` on preview + fullscreen views so the previous
   frame stays visible during zap buffering instead of cutting to black.

Verified on TV .5 with the fixed release build: ETV→Sun Gemini (digit jump),
Sun Gemini→Star Maa Movies (CH−), →Sun Gemini (CH+), and Sun Gemini→#9 (CH+)
all reach playing video within ~5–6 s including digit debounce. Normal HLS zap
latency (~2–5 s: playlist fetch + first segment) is inherent to the streams.

## Addendum 2: performance pass (measured, TV .5)

Owner request: "100x faster, 100% no lags". A literal 100×/zero-lag is not achievable
where playback waits on network + HLS segment downloads (2–6 s segments) and a weak
TV SoC decodes live video while the UI scrolls. Measured baselines and app-controlled
optimizations instead:

- Baselines (TV .5): cold start 737–986 ms; zap-to-first-frame ≤3.6 s (device-side
  screencap polling, upper bound incl. capture cost); scroll gfxinfo (process-lifetime):
  p50 frame 73 ms, p90 200 ms, 298 "slow issue draw commands" — draw cost dominated.
- Changes: TV/leanback glass drops the 16 dp shadows and bloom/bounce gradient
  overlays (fill+rim kept); logo decode target 720→360 px long edge; ExoPlayer starts
  zaps with a 1.5 Mbps bandwidth estimate (low first segment, fast ramp-up) instead of
  a high initial rendition pick; Media3 upgraded 1.8.0 → 1.11.1 (chunkless-HLS prep was
  checked for and does **not** exist in either version — dropped).
- After: cold start 859–1,311 ms (run variance dominates; no reliable delta claimed);
  zap polls 3.4 s (pre-upgrade build) / 4.2 s (1.11.1 build) — within measurement noise,
  still bounded by segment fetch; scroll p50 73→53 ms and slow-draw 298→223
  (process-lifetime gfxinfo, indicative only). 19/19 unit tests, lint, signed release
  (4,420,322 B) and live TV smoke (launch/zap/home preview, no crashes) all pass on
  Media3 1.11.1. Installed on both TVs + phone.

Remaining headroom is hardware/network-bound: simultaneous live decode + UI drawing on
the TV box, and per-channel server/segment latency. Further gains would need stream-side
selection (e.g. preferring lower-bitrate variants on TV) at visible quality cost — not
done silently.

## 9. Final status

**CONDITIONALLY READY** — all Critical/High issues found were fixed and verified within the
tested scope (unit tests, lint, signed release build, live TV/phone launches); the
limitations above (dependency upgrades pending, pre-Android-8 unsupported, cleartext IPTV
trade-off, git-history token, reboot-path device test outstanding) are specific, bounded,
and non-blocking for continued personal use. No data was lost on any device (all installs
were in-place updates).
