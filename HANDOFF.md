# HANDOFF — AnyFilm iOS (sesi lanjutan)

> Dokumen ini merangkum seluruh konteks project supaya sesi baru bisa langsung melanjutkan.
> Update file ini di akhir setiap sesi besar.

## Lokasi & repo

- Project iOS: `D:\coding\anyfilm\ios` (folder ini adalah root repo GitHub `daffaajh/AnyFilm-IOS`)
- Source Android asli (referensi porting): `D:\coding\anyfilm\app`
- Remote: `https://github.com/daffaajh/AnyFilm-IOS.git`
- Commit terakhir saat handoff: `6d82d25` (serial support)
- Git identity lokal dipakai via flag: `-c user.name="daffaajh" -c user.email="daffaajh@users.noreply.github.com"`

## Stack

| Komponen | Versi |
|---|---|
| Kotlin | 2.4.20 |
| Compose Multiplatform | 1.13.0 |
| Gradle wrapper | 8.14.2 (warning: Kotlin 2.5 butuh ≥ 8.14.4) |
| Ktor | 3.6.3 (CIO di desktop, Darwin di iOS) |
| kotlinx.serialization | 1.13.0 |
| JDK lokal | `D:\coding\anyfilm\.tools\jdk17\jdk-17.0.21.1+2` |
| Deployment target | iOS 15.0 |

## Cara kerja lokal (Windows)

```powershell
$env:JAVA_HOME = 'D:\coding\anyfilm\.tools\jdk17\jdk-17.0.21.1+2'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
cd D:\coding\anyfilm\ios
.\gradlew.bat :composeApp:compileKotlinDesktop          # compile cepat (common + desktop)
.\gradlew.bat :composeApp:desktopTest --tests "..."     # test JVM (bisa network)
```

Target iOS **hanya** dideklarasikan saat host macOS, jadi compile iOS terjadi di CI.

## CI / distribusi

- Workflow: `.github/workflows/ios-build.yml` (runner `macos-15`)
- Job 1 `Build unsigned IPA`: xcodegen → xcodebuild archive (unsigned) → verifikasi IPA (MinimumOSVersion=15.0, icon, executable) → artifact `AnyFilm-unsigned-ipa`
- Job 2 `Simulator smoke test`: build simulator → install → launch → gagal kalau app crash ≤20 detik
- Install ke iPhone: download artifact → buka di **eSign** → sign dengan Apple ID → install (expired 7 hari dengan akun gratis)

## Status fitur

### Selesai / berjalan
- Scaffold KMP (Compose Multiplatform), target iOS + desktop preview
- Design system **Al Jazeera (dark polarity)** di `theme/` (token exact dari `DESIGN.md`)
- Navigasi: back stack + bottom bar (Home / Search / Downloads / Profile), Detail, Player
- Player: AVPlayer (UIKit interop), PiP, landscape
- Provider **Internet Archive**: home/search/detail + stream MP4
- Provider **MovieBox**: signed request, visitor token, trending, search, detail, play-info, mirror fallback
- Serial: chip episode dari `seNum`, `playStreams(se, ep)`
- DoH resolver + CONNECT proxy (referensi JVM teruji; actual iOS POSIX) dan wiring ke Darwin `connectionProxyDictionary`
- Download & offline: streaming download dengan progress, library offline (Downloads tab), play file lokal

### Berikutnya (urutan)
1. **Subtitle & dubbing picker** (dubs punya `subjectId` sendiri; subtitle butuh endpoint caption)
- Download background (lanjut saat app di-minimize)
- Gesture player / quality switch
- Notifikasi iOS (best effort)
- Polish: icon final, error state, dokumen

## Pengetahuan penting (jangan hilang)

### MovieBox
- Semua request ditandatangani: `x-tr-signature = "<timestamp>|<2>|<base64(HMAC-MD5(key, canonical))>"`
- **Gotcha besar**: sign **Content-Type persis seperti yang dikirim** (Ktor menormalisasi `;charset=` → `; charset=`) — ini penyebab 407 yang lama.
- `htons`/`inet_addr` tidak ada di cinterop iOS → helper sendiri (`swap16`, `ipv4ToAddr`) di `LocalDohProxy.ios.kt`
- Endpoint yang terbukti jalan: trending `POST /wefeed-mobile-bff/subject-api/trending/v2 {}`, search `POST /subject-api/search {keyword,page,pageSize}`, detail `GET /subject-api/get?subjectId=`, stream `GET /subject-api/play-info/v2` (params subjectId, se, ep, quality, resourceId, tabId=2, categoryType=all), mirror `GET /subject-api/resource/v2` (isVip=true, se/epFrom/epTo)
- `play-info/v2` sering kosong untuk film → fallback `resource/v2` (sudah diimplementasikan)
- `resourceDetectors[].resourceId` bisa negatif — regex harus `(-?\d+)`
- Item trending dibungkus `{"subject": {...}}`; item search flat → parser menangani keduanya

### Internet Archive
- Search: `https://archive.org/advancedsearch.php?q=...&mediatype:movies&fl[]=identifier...&output=json`
- Poster: `https://archive.org/services/img/<identifier>`
- Detail: `https://archive.org/metadata/<identifier>` → pilih file `.mp4` (prioritas h264)
- Stream: `https://archive.org/download/<identifier>/<file>`

### iOS specifics
- `Info.plist` wajib punya `CADisableMinimumFrameDurationOnPhone = true` (kalau tidak, Compose crash saat launch)
- `connectionProxyDictionary` bertipe Kotlin `Map` (bridged cinterop)
- `Dispatchers.IO` di native perlu `import kotlinx.coroutines.IO`
- Banyak API Ktor/iOS hanya bisa diverifikasi via CI macOS

## Test yang ada (JVM)

- `Md5Test`: MD5 + HMAC-MD5 (RFC vectors)
- `DohResolverTest`: lookup DoH asli
- `LocalDohProxyTest`: CONNECT + TLS ke MovieBox via DoH
- `MovieBoxClientTest`: API live (trending, search, detail, play streams / mirror)
- `DownloadStoreTest`: unduh → file ada → hapus
