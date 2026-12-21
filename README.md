# AnyFilm iOS

Port of the AnyFilm Android client to iOS with **Compose Multiplatform**, styled with the
**Al Jazeera design system** (dark polarity). The UI is shared Kotlin/Compose; the Swift host
only embeds the Compose view controller.

## Status

Core streaming works end to end: browse, search, detail, playback with subtitles/dubbing,
season & episode navigation, downloads with resume, watch history, AirPlay and notifications.

**Providers**

| Provider | Home | Search | Detail | Play | Download |
|---|---|---|---|---|---|
| MovieBox (mobile BFF + web contract) | ✅ | ✅ | ✅ | ✅ | ✅ |
| AniFam | ✅ | ✅ | ✅ | ✅ (HLS) | ✅ (HLS) |
| Internet Archive | ✅ | ✅ | ✅ | ✅ | ✅ |

**Player**: AVPlayer, PiP, AirPlay route picker, landscape, double-tap seek, speed 0.5–2x,
screen lock, quality Auto/manual (HLS variants), subtitle picker with style settings
(size/bold/opacity/colour) and offset, audio/dub switching, next/prev episode + auto-next,
resume from history, skip intro when the provider supplies it.

**Downloads**: streaming transfer with HTTP Range resume, queue (2 parallel), pause/resume,
persisted jobs, progress/speed/ETA, subtitle sidecar, HLS (segment concat), delete dialog.

**Still missing vs Android**: Castle/MxPlayer/PikaShow providers, Live TV, music, OTT hub,
Watch Together, watchlist/account/login, a full Settings screen, and true background
`NSURLSession` transfers.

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
- Storage: JSON indexes in the app Documents folder + `NSUserDefaults` for tokens/settings.
- Design tokens: `theme/` (see `DESIGN.md`).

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
runs `.github/workflows/ios-build.yml` on `macos-15`, producing an unsigned IPA artifact
(`AnyFilm-unsigned-ipa`) plus a simulator launch smoke test. Install on iPhone by opening
the `.ipa` in **eSign**, signing with your Apple ID and installing (free IDs expire in 7 days).

## Codebase size (Dec 2026)

| Scope | Files | Lines |
|---|---|---|
| Kotlin | 86 | 9,328 |
| App code (Kotlin + Swift, no tests) | 69 | 8,407 |
| Everything tracked (source, tests, docs, config) | 100 | 10,004 |

## Repository

- Remote: `https://github.com/daffaajh/AnyFilm-IOS`
- CI: GitHub Actions (`macos-15` IPA + simulator smoke, `ubuntu-latest` offline JVM tests)
- Docs: `HANDOFF.md` (full context), `AGENTS.md` (agent instructions), `DESIGN.md` (design system)

## Contributors

- **daffaajh** ([@daffaajh](https://github.com/daffaajh)) — sole contributor

## Disclaimer

AnyFilm is an unofficial client for research and personal use. It is not affiliated with
MovieBox, AniFam or the Internet Archive.
