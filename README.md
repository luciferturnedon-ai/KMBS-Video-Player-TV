# KMBS Video Player TV

A dedicated **Android TV / Google TV / Fire TV** edition of **KMBS Video Player**, powered by **Kotlin**, **Jetpack Compose**, **Material 3**, and **libVLC 3.7.0**.

Designed to install alongside the mobile/tablet app (`com.kmbs.videoplayer.tv`).

## Download & Install
1. Open the **Releases** section of this repository.
2. Download `KMBS-Video-Player-TV-v1.0.0-debug.apk` onto your Android TV / Fire TV (Android 7.0 / API 24 or higher).
3. Install using a file manager, *Downloader*, or `adb install KMBS-Video-Player-TV-v1.0.0-debug.apk`.

## What's Fixed & Optimized for Android TV
- **Full TV Remote / D-Pad Support:**
  - Press **OK / Enter / Play-Pause** to show controls and toggle Play/Pause.
  - Press **Left / Right / Rewind / Fast-Forward** to seek ±10s with HUD preview.
  - Press **Up / Down / Menu** to bring up the controls overlay and auto-focus **Play/Pause**.
  - Press **Next / Previous / PageUp / PageDown** to switch videos.
  - Crisp cyan focus highlights across every player button, chip, and track row.
  - Press **Back** once to hide controls, again to exit the player.
  - Native **hardware TV volume keys** pass straight through untouched.
- **TV-Safe 4K & Google Drive Decoder Pipeline (`HW` → `HW-JNI` → `HW+` → `SW`):**
  - Removes forced `--mediacodec-dr` from the default `HW` mode (eliminates *"failed to render"* errors on Amlogic, MediaTek, Realtek, TCL, Hisense, Xiaomi, Sony & Fire TV boxes).
  - Adds **`HW-JNI`** fallback mode for TVs where NDK MediaCodec breaks on 4K HEVC/MKV.
  - **Automatic decoder fallback:** Seamlessly retries `HW` → `HW-JNI` → `SW` before showing an error popup.
  - **Multi-threaded `SW` fallback** with `:avcodec-skiploopfilter=1` for smoother decoding.
- **Zero Stuck Video Switching from Google Drive:**
  - **3.5-second timeout-guarded `mp.stop()`** with automatic **fresh `MediaPlayer` recovery** — if a stalled Google Drive HTTP/TLS socket or 4K hardware decoder hangs during teardown, the player cleanly discards it and loads the next video immediately.
  - **28-second open watchdog** with Retry / Try SW / Next buttons.
  - Google Drive API streams include `supportsAllDrives=true`, `:http-reconnect`, `:ipv4-timeout=5000`, and `6s` Wi-Fi buffering cache.
- **Android TV Home Screen Integration:**
  - `LEANBACK_LAUNCHER` intent filter + custom `320×180dp` TV banner.

## All Included Features
- All-format playback (MKV, MP4, AVI, MOV, WMV, FLV, WebM, TS, VOB, RMVB, FLAC, AC3, DTS, TrueHD, Opus, SRT/ASS/SSA/VTT, HTTP/HLS/DASH/RTSP/RTMP)
- Google Drive integration (API Key / OAuth token folder browser with Play & Shuffle, saved share links, and multi-file picker)
- Folder browsing, custom playlists, queue, Repeat (`Off`/`All`/`One`) & Shuffle everywhere
- 10-band Audio Equalizer & 200% Volume Boost
- MX Player-style custom aspect ratio & scale (`50%–300%`)
- Background play with notification controls, A-B loop & Sleep Timer
- Network shares (SMB/FTP/SFTP/HTTP/NFS), live DLNA/UPnP discovery & Casting

## Build From Source
```bash
gradle assembleDebug
```
