# Trafade

Browser Android dengan profil ganda. Tiap profil punya cookie, login, localStorage
dan riwayat sendiri lewat API multi-profile `androidx.webkit` (`ProfileStore` +
`WebViewBuilder.setProfile`), jadi tidak perlu mengelola `CookieManager` manual.

Situs bisa di-"install" seperti Chrome: satu ikon di home screen per situs
(`ShortcutManagerCompat.requestPinShortcut`), dan ganti profil tetap dilakukan
di dalam app.

Tab: satu WebView hidup pada satu waktu, tab lain menyimpan URL dan state-nya.
Pindah tab menyimpan state tab lama lalu memuat tab tujuan, jadi tetap hemat memori.

- Package: `com.trafade.browser`
- Versi: 1.1.2 (versionCode 6)
- minSdk 26, targetSdk 36, Kotlin + Jetpack Compose + Room
- Deep link: `trafade://open?space=<id>&profile=<nama>`
- Ikon launcher adaptif: `res/drawable-nodpi/ic_launcher_foreground.webp` di atas latar `#3E4921`

## Build lokal

Butuh JDK 17 dan Android SDK 36.

```bash
gradle :app:assembleDebug
```

## Kunci rilis

Keystore rilis tidak pernah masuk repo. Salinan lokal ada di `keystore/`
(di-ignore git) bersama file password-nya; salinan untuk CI disimpan di secret
`KEYSTORE_BASE64`.

- Alias: `trafade`, RSA 2048, PKCS12, berlaku sampai 2054
- Sertifikat SHA-256: `678b09d6aa5051bbe5e8a842fc055f17b2f480207dc511cc5b75e057dcdd6eeb`
- Kalau 4 secret terisi, CI hanya menerbitkan APK rilis bertanda tangan itu
  (`Trafade-release.apk`); build debug jadi cadangan saat secret kosong.

APK debug lama ditandatangani kunci debug, jadi pindah ke APK rilis sekali ini
perlu uninstall dulu. Sesudah itu update berikutnya bisa dipasang langsung di
atasnya tanpa uninstall.

## Build lewat GitHub Actions

Workflow `.github/workflows/android.yml`:

- Push ke `main`: build, lalu prerelease `nightly` diperbarui dengan APK rilis
  bertanda tangan (`Trafade-release.apk`). Artifact `Trafade-apk` di tab Actions
  berisi APK yang sama.
- Push tag `v*` (mis. `v1.1.2`): build dari commit tag itu dan menerbitkan release
  final bernama tag tersebut, bukan prerelease. Unduhan stabil:
  `https://github.com/<owner>/<repo>/releases/latest/download/Trafade-release.apk`
- `workflow_dispatch`: build manual, tidak menerbitkan release.

APK debug hanya diunggah sebagai cadangan kalau keempat secret signing kosong.
Kalau secret terisi, tidak ada APK debug di artifact maupun di release.

Untuk APK bertanda tangan (release), isi secrets repo:
`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

Membuat keystore baru (kalau mau ganti kunci):

```bash
keytool -genkeypair -v -keystore trafade.keystore -alias trafade \
  -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 trafade.keystore   # isi hasilnya ke secret KEYSTORE_BASE64
```

Membuat rilis final:

```bash
git tag -a v1.1.2 -m "Trafade 1.1.2"
git push origin v1.1.2
```

## Struktur

- `data/` — Room: profil, situs, URL terakhir per (situs, profil), riwayat
- `web/WebViewProfiles.kt` — feature gate `MULTI_PROFILE` + pembuatan WebView per profil
- `pwa/` — pembacaan `manifest.webmanifest` dan pemasangan shortcut
- `ui/` — Compose: address bar, sheet tab & profil, daftar situs, riwayat

## Catatan

- Multi-profil butuh WebView yang mendukung `MULTI_PROFILE`. Kalau tidak, app
  otomatis jalan dalam mode satu profil.
- Hanya satu WebView yang hidup pada satu waktu supaya hemat memori; tab
  menyimpan state dan URL-nya masing-masing.
- `window.open` / `target=_blank` dibuka sebagai tab baru, dan kegagalan muat
  halaman (DNS, koneksi, SSL, renderer berhenti) menampilkan panel error dengan
  tombol coba lagi, bukan halaman kosong.
- Situs di belakang Cloudflare (mis. claude.ai) bisa membalas HTTP 403 berisi
  challenge bot yang tidak bisa dilalui WebView. Balasan itu sekarang tampil
  sebagai panel error dengan tombol "Buka di browser", bukan layar putih kosong.
- User-Agent tidak lagi membawa penanda WebView (`wv`, `Version/4.0`) dan cookie
  pihak ketiga diaktifkan, supaya situs tidak menganggap app ini in-app browser
  yang diblokir.
