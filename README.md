# AnyFilm iOS

Port of the AnyFilm Android client to iOS with **Compose Multiplatform**, styled with the
**Al Jazeera design system** (dark polarity) from getdesign.md.

Status: **M0 complete** — CI green: unsigned `.ipa` built and the app passes the iOS
Simulator launch smoke test. Shared UI theme + Home screen, iOS entry point, XcodeGen
project, and a macOS CI workflow that produces the `.ipa` artifact.

## Structure

```
ios/
├── DESIGN.md                 design tokens & rules (Al Jazeera, dark)
├── AGENTS.md                 agent instructions (design system, layout)
├── composeApp/
│   └── src/
│       ├── commonMain/       shared Compose UI (theme, components, screens)
│       ├── iosMain/          MainViewController entry point
│       └── desktopMain/      desktop preview target (Windows/macOS)
└── iosApp/
    ├── project.yml            XcodeGen spec → AnyFilm.xcodeproj
    └── iosApp/                Swift host, Info.plist, assets
```

## Build

### Desktop preview (local, needs JDK 17+)
```powershell
cd D:\coding\anyfilm\ios
.\gradlew.bat :composeApp:run
```

### iOS (needs macOS)
The `.ipa` is built by CI: push to GitHub and run the **iOS IPA (unsigned)** workflow
(`.github/workflows/ios-build.yml` in this folder, `macos-15` runner). It uploads an
artifact named `AnyFilm-unsigned-ipa`.

This folder is the root of the `daffaajh/AnyFilm-IOS` repository — the Android
sources are intentionally not included there.

Then on iPhone: open the `.ipa` in **eSign** → sign with your Apple ID → install.
Free Apple IDs expire after 7 days; re-sign in eSign to keep it installed.

## Notes

- iOS Gradle targets are declared only when the build host is macOS.
- The IPA is unsigned on purpose; signing happens on-device (eSign) or on Windows
  (Sideloadly / zsign).
