# Audio Room

Aplikasi Android untuk mengolah audio, sepenuhnya offline.

- Konversi video/audio ke MP3, M4A, OGG, OPUS, FLAC, WAV (bisa banyak file)
- Potong audio, dengar dulu, lalu jadikan nada dering
- Editing room: nama file, judul, penyanyi, album, sampul lagu (bisa diatur ke 1:1)
- Samakan volume (-14 LUFS) saat konversi atau potong
- Menu Bagikan: kirim video/audio dari aplikasi lain langsung ke Audio Room

Hasil disimpan di `Music/AudioRoom`. File asli tidak diubah.

## Unduh APK

Tab **Actions** → pilih build teratas yang hijau → **Artifacts** → `AudioRoom-apk` (ZIP berisi APK).

## Keystore (sekali saja)

Tanpa keystore, tiap build memakai kunci berbeda sehingga versi lama harus di-uninstall dulu.
Buat di Termux:

```sh
pkg install openjdk-17
keytool -genkeypair -v -keystore audioroom.jks -alias audioroom -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 audioroom.jks > audioroom.txt
```

Lalu di GitHub: **Settings → Secrets and variables → Actions**, tambahkan:

| Secret | Isi |
|---|---|
| `KEYSTORE_BASE64` | isi `audioroom.txt` |
| `KEYSTORE_PASSWORD` | password keystore |
| `KEY_ALIAS` | `audioroom` |
| `KEY_PASSWORD` | password kunci (biasanya sama) |

Simpan `audioroom.jks` di tempat aman. Jangan masukkan ke repo.

## Lisensi pihak ketiga

FFmpeg lewat [ffmpegkit-maintained](https://github.com/ffmpegkit-maintained/ffmpeg) varian audio (LGPL-3.0).
