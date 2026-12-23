# AnyFilm iOS

Port of the AnyFilm Android client to iOS with **Compose Multiplatform**, styled with the
**Al Jazeera design system** (dark polarity). The UI is shared Kotlin/Compose; the Swift host
only embeds the Compose view controller.

- **Platforms:** iOS 15.0 through the latest iOS release (iPhone + iPad).
- **Languages:** Kotlin (shared UI + logic) and Swift (host).
- **Original Android source:** [solo12345689/AnyFilm](https://github.com/solo12345689/AnyFilm)

## Status

Core streaming works end to end: browse, search, detail, playback with subtitles/dubbing,
season & episode navigation, downloads with resume and background transfer, watch history,
AirPlay and notifications. The UI follows an editorial design system with semantic tokens.

**Providers**

| Provider | Home | Search | Detail | Play | Download |
|---|---|---|---|---|---|
| MovieBox (mobile BFF + web contract) | ✅ | ✅ | ✅ | ✅ | ✅ |
| AniFam | ✅ | ✅ | ✅ | ✅ (HLS) | ✅ (HLS) |
| Internet Archive | ✅ | ✅ | ✅ | ✅ | ✅ |

**Player**: AVPlayer, PiP, AirPlay route picker, landscape, double-tap seek, swipe
brightness/volume, long-press 2x, speed 0.5–2x, screen lock, quality Auto/manual (HLS
variants), subtitle picker with style settings (size/bold/opacity/colour), subtitle offset,
SRT/VTT/ASS parsing, audio/dub switching, episode playlist with next/prev + auto-next,
resume from history, skip intro when the provider supplies it, background audio.

**Downloads**: streaming transfer with HTTP Range resume, queue, pause/resume, persisted
jobs, progress/speed/ETA, subtitle sidecar, HLS (segment concat), background
`NSURLSession` transfers for direct MP4, delete dialog.

**Privacy & memory**: visitor tokens in the iOS Keychain, file protection for downloads,
image decoding bounded by bytes and display size.

**Still missing vs Android**: Castle/MxPlayer/PikaShow providers, music, OTT hub,
Watch Together, watchlist/account/login and full settings parity.

## Architecture

```
composeApp/src/
  commonMain/   shared Compose UI, providers, player contract, download engine
  iosMain/      AVPlayer, DoH CONNECT proxy, NSUserDefaults, POSIX file IO, AirPlay
  desktopMain/  desktop preview target used for fast local compile
  desktopTest/  JVM tests (offline + live network)
iosApp/         Swift host, Info.plist, assets (XcodeGen project.yml)
```

- Networking: Ktor (`Darwin` on iOS through an in-app DoH CONNECT proxy, `CIO` on desktop).
- Video: AVPlayer/AVPlayerViewController with native subtitle overlay and AirPlay.
- Storage: JSON indexes in the app Documents folder, `NSUserDefaults` for settings and the
  iOS Keychain for sensitive tokens.
- Transfers: in-process streaming (Range resume) plus a background `NSURLSession` for MP4.
- Design tokens: `theme/` (Al Jazeera editorial system, dark polarity).

## Build

### Desktop preview (Windows/macOS/Linux, JDK 17+)
```powershell
$env:JAVA_HOME = 'D:\coding\anyfilm\.tools\jdk17\jdk-17.0.21.1+2'
.\gradlew.bat :composeApp:run
```

### Tests (JVM)
```powershell
.\gradlew.bat :composeApp:compileKotlinDesktop
.\gradlew.bat :composeApp:desktopTest --tests "com.anyfilm.app.data.provider.MovieBoxModelsTest"
```
Offline tests are deterministic; several provider tests hit the live network and can be flaky.

### iOS (needs macOS)
iOS targets are only declared on a macOS host, so the build runs in CI: pushing to `main`
runs `.github/workflows/ios-build.yml` on `macos-15`, producing an unsigned IPA
(`AnyFilm-unsigned-ipa`, also attached to GitHub Releases) plus a simulator launch smoke test.

## Codebase (Dec 2026)

**Total: 100 files · ~14,386 lines** (source, tests, docs and config).

| Language / scope | Files | Lines |
|---|---|---|
| Kotlin | 89 | 13,887 |
| Swift | 1 | 49 |
| App code (Kotlin + Swift, no tests) | 72 | 12,720 |
| Everything tracked (source, tests, docs, config) | 100 | 14,386 |

## Repository

- Remote: `https://github.com/daffaajh/AnyFilm-IOS`
- Original Android source: `https://github.com/solo12345689/AnyFilm`
- CI: GitHub Actions (`macos-15` IPA + simulator smoke, `ubuntu-latest` offline JVM tests)


## Disclaimer

AnyFilm is an unofficial client for research and personal use. It is not affiliated with
MovieBox, AniFam or the Internet Archive.
