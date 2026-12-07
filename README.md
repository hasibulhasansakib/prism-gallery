# Prism Gallery — ad-free, offline Android gallery

**Prism is a free, open-source photo and video gallery for Android with no ads, no trackers and no internet permission.** Your photos never leave your phone. It includes an AES-256 encrypted private vault, a duplicate and similar-photo cleaner, a non-destructive photo editor, an offline map and memories.

[**Download the latest APK**](../../releases/latest) · Android 11+ · about 6 MB

<p>
<img src="docs/screens/timeline.png" width="170"> <img src="docs/screens/library-dark.png" width="170"> <img src="docs/screens/vault.png" width="170"> <img src="docs/screens/similar.png" width="170">
</p>

## Features

- **Timeline and albums** with pinch to change columns, drag-select and a fast scrubber.
- **Viewer** with zoom, swipe to close, video speed and loop, and an info sheet with EXIF details.
- **Private Vault**: files are encrypted with AES-256-GCM using an Android Keystore key that needs your fingerprint, PIN or pattern.
- **Clean up**: exact duplicates, similar photos and bursts, large files, old screenshots, storage breakdown. Nothing is deleted without your approval; items go to Trash first.
- **Editor**: crop, rotate, straighten, filters, adjustments, markup, undo and redo. Save as a copy or replace the original.
- **Search** across type, year, month, size, folder, file name, places and `#tags`, for example `videos 2025` or `>10mb`.
- **Memories, offline map and places**, all computed on the device.
- **Privacy tools**: app lock, screenshot blocking, and GPS location removed automatically when you share a photo.
- Light, dark and AMOLED themes with six accent colours.

## Privacy: how to verify

Prism does not declare the `INTERNET` permission, so Android itself prevents it from sending anything online. You can check this in *Settings → Apps → Prism → Permissions*, or inside Prism under *Settings → Permissions this app has*. It has no analytics, no ads and no cloud backup (`allowBackup=false`).

## FAQ

**Is Prism free?** Yes, free and open source under GPL-3.0.

**Does Prism need internet?** No. It cannot access the network at all.

**Where is my data stored?** Photos stay where they already are on your phone. Favorites, tags and place names are in a small local database. Vault files are encrypted inside Prism's private storage; uninstalling Prism or clearing its data deletes them, so restore them first.

**Which Android versions work?** Android 11 (API 30) and newer.

**What is not included?** Chromecast, cloud sync and AI object or face labels. The offline map is simple and has no map tiles.

## Install

1. Download the APK from [Releases](../../releases/latest).
2. Allow *Install unknown apps* for your browser or file manager.
3. Open Prism and allow photo access (choose "Allow all"). Location access is optional and used only for the map and places.

Verify the download with the SHA-256 shown in the release notes.

## Build from source

Requires JDK 17 and the Android SDK (platform 37).

```
./gradlew assembleDebug
```

Release builds read `PRISM_KEYSTORE` and `PRISM_KS_PASS` from the environment.

## Tech

Kotlin, Jetpack Compose (Material 3), Media3 ExoPlayer, AndroidX Biometric, MediaStore, SQLite.

## License

GPL-3.0. See [LICENSE](LICENSE).
