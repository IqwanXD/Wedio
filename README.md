# Wedio Shorts

Pemutar YouTube Shorts (tonton saja, tanpa login). Data dari NewPipeExtractor v0.27.1,
library yang sama dengan aplikasi NewPipe. Unduh tiap Short sebagai **Video (MP4)** atau **Audio (M4A)**.

## Cara build di GitHub (keystore debug)

File `.jks` tidak masuk repo. Simpan sebagai GitHub Secrets di
Settings → Secrets and variables → Actions:

| Secret | Isi |
|---|---|
| `DEBUG_KEYSTORE_BASE64` | hasil `base64 -w0 debug.jks` (jalankan di komputer Anda) |
| `DEBUG_KEYSTORE_PASSWORD` | password keystore |
| `DEBUG_KEY_ALIAS` | `debug` |
| `DEBUG_KEY_PASSWORD` | password kunci (biasanya sama dengan password keystore) |

Push ke `main`, lalu ambil APK di tab Actions → artifact `WedioShorts-debug`.

## Catatan

- Audio disimpan sebagai M4A (AAC asli, tanpa transcode). Android tidak punya encoder MP3 bawaan.
- MP4 memakai stream progresif YouTube (video + audio jadi satu), resolusi tertinggi yang tersedia.
- Hasil Shorts bergantung pada pencarian YouTube dan parser NewPipe. Bila YouTube berubah, perbarui
  `NewPipeExtractor` di `app/build.gradle`.
- Folder unduhan: `Download/Wedio`.
