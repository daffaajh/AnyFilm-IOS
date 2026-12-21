# HANDOFF — AnyFilm iOS (sesi lanjutan)

> Dokumen ini merangkum seluruh konteks project supaya sesi baru bisa langsung melanjutkan.
> Update file ini di akhir setiap sesi besar.

## Lokasi & repo

- Project iOS: `D:\coding\anyfilm\ios` (folder ini adalah root repo GitHub `daffaajh/AnyFilm-IOS`)
- Source Android asli (referensi porting): `D:\coding\anyfilm\app`
- Remote: `https://github.com/daffaajh/AnyFilm-IOS.git`
- Commit terakhir saat handoff: lihat `git log -1` (sesi ini: subtitle/dub picker, background download, gesture/quality, notifikasi, polish)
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
- Status CI bisa dicek tanpa `gh` lewat GitHub REST API (`/repos/daffaajh/AnyFilm-IOS/actions/runs`); log bisa diunduh via API memakai credential git yang tersimpan.

## Status fitur

### Selesai / berjalan
- Scaffold KMP (Compose Multiplatform), target iOS + desktop preview
- Design system **Al Jazeera (dark polarity)** di `theme/` (token warna/tipe/spacing/radius)
- Navigasi: back stack + bottom bar (Home / Search / Downloads / Profile), Detail, Player
- Player: AVPlayer (UIKit interop), PiP, landscape, HUD gesture (double-tap kiri/kanan = ±10s, tengah = play/pause), seek bar, play/pause/skip, speed 0.5–2x, lock layar, offset subtitle, lewati intro (data AniFam), pengaturan gaya subtitle (ukuran/bold/opacity/warna)
- Provider **Internet Archive**: home/search/detail + stream MP4
- Provider **MovieBox**: signed request, visitor token, trending, search, detail, play-info, mirror fallback, web contract
- Provider **AniFam**: home anime, search, detail, episode grid, track sub/dub, play HLS (header Referer/Origin diteruskan), subtitle dari respons play
- Serial: chip episode dari `seNum`/`totalEpisode`, `playStreams(se, ep)`
- DoH resolver + CONNECT proxy (referensi JVM teruji; actual iOS POSIX) dan wiring ke Darwin `connectionProxyDictionary`
- Download & offline: streaming download dengan progress, library offline (Downloads tab), play file lokal
- **Subtitle & dubbing picker**: chip Audio (dub) dan Server (resourceDetector) di Detail; picker subtitle + ganti dub + overlay subtitle di Player (overlay tampil di mode embedded; saat fullscreen AVKit yang menutupinya); caption dari play-info, `get-ext-captions`, `get-stream-captions`
- **Download background**: assertion `beginBackgroundTask` selama transfer + staging file `.part` (lihat batasan di bawah)
- **Quality switch + Auto**: chip kualitas dari stream list; Auto membatasi 480p di seluler / 720p di Wi-Fi dan memilih H.264; posisi playback dipertahankan saat ganti kualitas
- **Season & episode picker**: `season-info/v2` (S1 24 ep, S2 23 ep, S3 12 ep …), Play/Download selalu resolve untuk se/ep aktif
- **Filter stream tidak bisa diputar**: DASH `.mpd` dan URL placeholder dibuang, fallback ke `resource/v2`
- **Subtitle multi-sumber**: subtitle juga diambil dari stream caption subject dub (English/Indonesian/…), bukan cuma subject yang sedang diputar
- **Download manager**: sheet pilihan resolusi + ukuran + estimasi waktu, job global (lanjut saat pindah halaman), antrean 2 paralel, pause/resume/retry/cancel, resume HTTP Range + checkpoint, persist job (restore sebagai Paused), percent/MB/kecepatan/ETA di halaman Downloads, header cookie/Referer, dialog delete
- **Riwayat & resume**: posisi playback disimpan per judul/season/episode (JSON atomic di Documents), baris "Lanjutkan menonton" di Home, resume otomatis saat Player dibuka, hapus riwayat dari Profile
- **AirPlay / cast**: `AVRoutePickerView` native di player
- **Notifikasi iOS (best effort)**: permission + status izin di Profile + banner foreground (AppDelegate Swift) + notifikasi saat download selesai/gagal; tombol test di Profile
- **UI editorial**: hero 2:3 + skeleton di Home, bottom bar Amber + badge download, Search dengan state terpisah (no-results vs error), Player dengan video pinned, Detail dengan poster 2:3 + grid episode, Profile hub dengan storage & status notifikasi
- Polish: icon final (AF block), error state + retry di Home/Search/Detail/Player, dokumen ini

### Berikutnya (urutan)
- Background download penuh dengan `NSURLSession` background configuration (transfer tetap jalan saat app di-suspend/ditutup)
- Resume download (HTTP Range) dan queue multi-download
- Chromecast / AirPlay (AirPlay sudah gratis dari AVKit)
- Theme toggle (light polarity) kalau dibutuhkan

## Pengetahuan penting (jangan hilang)

### MovieBox
- Semua request ditandatangani: `x-tr-signature = "<timestamp>|<2>|<base64(HMAC-MD5(key, canonical))>"`
- **Gotcha besar**: sign **Content-Type persis seperti yang dikirim** (Ktor menormalisasi `;charset=` → `; charset=`) — ini penyebab 407 yang lama.
- Visitor token dipersist di `NSUserDefaults` (`AppStorage`), `exp` JWT dicek, bootstrap dilindungi `Mutex`, dan 401/441 memicu login ulang + retry sekali. `deviceId`/`gaid` juga persisten.
- Payload search/trending bisa `data.items`, `data.list`, `data.subjects`, atau `data` berupa array — `parseMovieBoxPage` menerima semuanya. `data.languages[type=resource]` ikut menjadi `resourceDetectors`.
- `htons`/`inet_addr` tidak ada di cinterop iOS → helper sendiri (`swap16`, `ipv4ToAddr`) di `LocalDohProxy.ios.kt`
- Endpoint yang terbukti jalan: trending `POST /wefeed-mobile-bff/subject-api/trending/v2 {}`, search `POST /subject-api/search {keyword,page,pageSize}`, detail `GET /subject-api/get?subjectId=`, stream `GET /subject-api/play-info/v2` (params subjectId, se, ep, quality, resourceId, tabId=2, categoryType=all), mirror `GET /subject-api/resource/v2` (isVip=true, se/epFrom/epTo)
- `play-info/v2` sering kosong untuk film → fallback `resource/v2` (sudah diimplementasikan)
- `resourceDetectors[].resourceId` bisa negatif — regex harus `(-?\d+)`
- Item trending dibungkus `{"subject": {...}}`; item search flat → parser menangani keduanya

### Streaming / playback (diverifikasi live)
- **Play-info bisa mengembalikan `format: "DASH"` (URL `.mpd`, HEVC)**. AVPlayer tidak bisa memutar MPD → tampilan hitam tanpa gambar/suara tapi jam jalan. Selalu filter `isPlayable()` (`playableStreams()`), lalu fallback ke `resource/v2`.
- `play-info` stream punya `signCookie` (kadang berisi `Edge-Cache-Cookie=urlprefix=…`). CDN bisa membalas 429 tanpa Referer/cookie → teruskan lewat `mediaHeaders()` ke AVURLAsset (`AVURLAssetHTTPHeaderFieldsKey`) dan ke request download.
- `PlaybackRequest.isSeries` menentukan `se/ep`: film mengirim 0 (parameter dihapus dari request), serial mengirim se/ep asli. `season-info/v2` hanya dipanggil untuk serial.
- Player memakai satu `AVPlayer`: `setMedia()` menukar `AVPlayerItem` (bukan membuat player baru), `DisposableEffect` mem-pause + melepas item saat layar ditutup. Untuk HLS, `preferredMaximumResolution` mengikuti pilihan kualitas/Auto (480p seluler, 720p Wi-Fi).
- Urutan kandidat stream: H.264 mobile → web contract → HEVC mobile → mirror. Jika `AVPlayerItem` siap tapi `presentationSize` kosong (`audio-only`), player otomatis pindah ke kandidat berikutnya. URL `/preview/` dianggap placeholder.
- Subtitle digambar native di `AVPlayerViewController.contentOverlayView` (UILabel), jadi tetap tampil saat fullscreen. Gaya subtitle (ukuran, bold, opacity background, warna) disimpan di `AppStorage` (`SubtitleStyleStore`).
- `UIBackgroundModes: audio` ada di Info.plist untuk PiP/background audio.
- File subtitle diunduh dengan header media yang sama (`fetchText(url, headers)`).
- Stream bisa `format: MP4` + `codecName: h264`/`hevc`, `resolutions: "360,480,720"`, `size`, `duration` (detik), `id`/`streamId` untuk caption.
- Konfigurasi `AVAudioSession` (category playback) perlu dilakukan sebelum playback, kalau tidak AVPlayer bisa memutar video tanpa suara.
- Beberapa judul (contoh: Weak Hero) `play-info`-nya **hanya** DASH → tanpa fallback mirror hasilnya "tidak ada stream".
- Subtitle sering **hanya** ada di `get-stream-captions` milik subject dub (mis. "Original Audio" punya English/Indonesian/…), jadi subtitle picker harus scan subject aktif + beberapa dub, bukan cuma stream yang sedang diputar.
- Film biasa tidak punya season: `resource/v2` harus dipanggil tanpa `se`/`epFrom`/`epTo` (kalau dikirim, hasilnya kosong).
- Home feed memakai `GET /wefeed-mobile-bff/tab-operating?tabId=&page=&pageSize=`: tab 2 film, 5 serial, 8 anime, 29 Indonesia. `POST /home/v2/get-list` di BFF mobile membalas 404.
- `GET /wefeed-mobile-bff/subject-api/season-info/v2?subjectId=` → `data.seasons[] = {se, maxEp, resolutions:[{resolution, epNum}]}`.
- **Kontrak web publik** (`MovieBoxWebClient`, diverifikasi live): base `https://h5-api.aoneroom.com`; guest bearer didapat dari header respons `x-user` (`{token}`) pada `GET /wefeed-h5api-bff/home` dengan `X-Client-Token: <detik>,<md5(detik terbalik)>`, `Referer/Origin: https://movieboxhd.net`, UA browser. Play: `/wefeed-h5api-bff/subject/play?subjectId=&se=&ep=&detailPath=&streamSignType=1` (se/ep 0 untuk film); caption: `/wefeed-h5api-bff/subject/caption?subjectId=&id=<streamId>`. `detailPath` diambil dari `data.detailUrl` di detail mobile, atau web search `POST /wefeed-h5api-bff/subject/search {keyword,page,perPage,subjectType}`. File media CDN butuh header `Referer: https://movieboxhd.net/` + `Origin`.
- Web play mengembalikan MP4 penuh (contoh Weak Hero: 1080p + 480p, caption Indonesian) saat BFF mobile hanya memberi DASH.

### AniFam (diverifikasi live)
- Base `https://anifam.net`, header `x-app-version: 20`, `x-app-platform: android`, UA `okhttp/4.12.0`; endpoint publik tanpa token untuk katalog/play.
- Endpoint: `/api/v1/app/home`, `/search?q=`, `/anime/{id}`, `/anime/{id}/episodes`, `POST /episodes/{id}/play {"track":"sub"|"dub"}`, `POST /episodes/{id}/resolve {"server_id":..,"track":..}`.
- Play mengembalikan source HLS (`master.m3u8`) + `media_headers` (Referer/Origin/UA) + subtitle VTT + skip intro. Header itu WAJIB diteruskan ke player.
- `Provider.AniFam` dipakai di `Movie.provider`; id AniFam berupa angka biasa.

### Subtitle / dubbing (diverifikasi live)
- `data.dubs[]` di detail: `{subjectId, lanName, original}`. **Setiap dub adalah subject penuh** — untuk memutar dub, panggil detail subject dub itu untuk `resourceId`/`seNum` sendiri lalu play-info dengan subjectId dub.
- `data.resourceDetectors[]`: `{resourceId, name, totalEpisode}`. `resourceId` sering angka negatif raksasa (user upload) dan tetap valid untuk play-info/resource.
- `get-ext-captions?subjectId=&resourceId=`: **hanya** untuk resourceId numerik positif (negatif → `400 PARAMS_ERROR invalid resource id`). Guard yang sama ada di client Android.
- `get-stream-captions?subjectId=&streamId=`: streamId dari play-info (`streams[].id`/`streamId`). Return `data.extCaptions[] = {lan, lanName, url}` (bisa kosong).
- `play-info` juga mengembalikan `data.subTitleList[]` dengan bentuk yang sama.
- Kontrak web (h5) sebagai cadangan: `https://h5-api.aoneroom.com/wefeed-h5api-bff/subject/caption?subjectId=&id=<streamId>`; file media CDN web butuh `Referer: https://movieboxhd.net/`.
- Parser caption menangani `extCaptions`/`captions`/`subTitleList`/`list`, dedupe per URL, suffix `(2)`, `(3)` untuk bahasa yang sama.

### iOS specifics
- `Info.plist` wajib punya `CADisableMinimumFrameDurationOnPhone = true` (kalau tidak, Compose crash saat launch)
- `connectionProxyDictionary` bertipe Kotlin `Map` (bridged cinterop)
- `Dispatchers.IO` di native perlu `import kotlinx.coroutines.IO`
- DoH fail-closed: kalau resolve gagal, proxy membalas `502` (jangan pernah connect ke `0.0.0.0`). Cache resolver pakai `Mutex` + TTL 5 menit + batas 256 entri.
- **`AVPlayerViewController` ada di `platform.AVKit`, bukan AVFoundation.**
- **`NSObject` ada di `platform.darwin`, bukan Foundation.**
- Pemakaian `CValue` (CMTime, CGRect, dll.) butuh opt-in: `@file:OptIn(ExperimentalForeignApi::class)`.
- Gesture target-action: subclass `NSObject`, method `@ObjCAction` (dari `kotlinx.cinterop`), daftarkan lewat `UITapGestureRecognizer(target, action = NSSelectorFromString("...:"))`.
- Banyak API Ktor/iOS hanya bisa diverifikasi via CI macOS.

### Download engine
- Transfer MEDIA memakai `http.prepareGet(url).execute { }` + `bodyAsChannel()` per 64 KiB langsung ke file (streaming). `http.get()` menampung seluruh body di memori — jangan dipakai.
- Timeout media: `requestTimeoutMillis = INFINITE`, `socketTimeoutMillis = 30_000` (per request), bukan timeout 20 detik client API.
- Resume: sidecar `<file>.part.json` (url, etag, lastModified, total, received) + `Range`/`If-Range`. `206` divalidasi, `200` restart dari nol, `416` selesai bila ukuran cocok. Sink dibuka append, `fsync` sebelum rename, rename hanya bila `received == total`.
- Index `downloads.json` dan `downloads-jobs.json` ditulis atomic (tmp + rename); job direstore sebagai Paused dan `.part` orphan dibersihkan saat `load()`.
- Antrean maksimal 2 job berjalan (`Semaphore`); pause membatalkan coroutine lalu checkpoint, resume melanjutkan dari Range.
- Nama file unik: `sanitize(title)` + hash pendek key/url + ekstensi.
- HLS belum didukung: job berstatus Failed dengan pesan jelas (playlist tidak pernah disimpan sebagai .mp4).

### Background download (batasan)
- `beginBackgroundTaskWithName` hanya membeli waktu tambahan dari OS (detik–menit), bukan transfer tak terbatas. File ditulis ke `<nama>.part` lalu di-rename saat selesai, jadi transfer yang terputus tidak pernah tampil sebagai download lengkap.
- Untuk transfer yang benar-benar jalan di background perlu `NSURLSessionConfiguration.backgroundSessionConfigurationWithIdentifier` + delegate `NSURLSessionDownloadDelegate` (belum diimplementasikan).

## Test yang ada (JVM)

- `Md5Test`: MD5 + HMAC-MD5 (RFC vectors)
- `DohResolverTest`: lookup DoH asli
- `LocalDohProxyTest`: CONNECT + TLS ke MovieBox via DoH
- `MovieBoxClientTest`: API live (trending, search, detail, play streams / mirror)
- `MovieBoxCaptionsTest`: detail extras (dubs/resources), stream list, caption endpoints live
- `MovieBoxHomeTest`: home feed `tab-operating` live
- `MovieBoxModelsTest`: parser detail/dubs/caption/play-info, filter DASH/placeholder, season-info (offline)
- `MediaHeadersTest`: cookie → Referer/Origin/Cookie (offline)
- `SubtitleParserTest`: SRT + WebVTT → cue (offline)
- `SearchRankingTest`: dedupe + ranking hasil search (offline)
- `WatchHistoryTest`: simpan/resume, drop yang sudah selesai atau terlalu awal (offline)
- `DownloadStoreTest`: unduh live, reject HLS, nama file unik, pause/resume dengan Range 206 (byte-per-byte)
