# KMBS Video Player TV

A dedicated **Android TV / Google TV / Fire TV** edition of **KMBS Video Player**, featuring a **dual-engine architecture**: **AndroidX Media3 (ExoPlayer 1.5.1)** for zero-copy 4K/1080p hardware playback + **LibVLC 3.7.0** as an automatic fallback for exotic formats, network shares, and casting.

Designed to install alongside the mobile/tablet app (`com.kmbs.videoplayer.tv`).

## Download & Install
1. Open the **Releases** section of this repository.
2. Download `KMBS-Video-Player-TV-v2.0.0-debug.apk` onto your Android TV / Fire TV (Android 7.0 / API 24 or higher).
3. Install directly over v1.0.0-tv using a file manager, *Downloader*, or `adb install -r KMBS-Video-Player-TV-v2.0.0-debug.apk`.

## What's Fixed & Optimized in v2.0.0-tv
- **Dual-Engine 4K & 1080p Playback (Local Downloads + Google Drive Streams):**
  - Default **`EXO 4K`** engine uses **Media3 ExoPlayer 1.5.1** with a single **zero-copy `SurfaceView`** (`app:surface_type="surface_view"`), talking directly to Android TV's native `MediaCodec` (`c2.*` / `OMX.*`) for smooth 4K HEVC/H.265, H.264, VP9, AV1, HDR, and 1080p playback — both downloaded files and Google Drive streams.
  - Eliminates the LibVLC dual-surface HWC plane conflict that caused blank screens on 4K videos and choppiness on 1080p.
  - **Automatic fallback chain:** `EXO 4K` → `VLC HW+` (zero-copy DR) → `VLC HW` → `VLC JNI` → `VLC SW`, with a 5.5s first-frame watchdog and automatic routing of exotic formats (`RMVB`, `WMV`, `DivX`, `FLV`, `SMB`, `FTP`, Casting) to LibVLC.
  - **Fixed LibVLC fallback bugs:** removed forced `:no-mediacodec-dr` from `HW+`, fixed duplicate `:codec=` in `HW-JNI`, removed heavy global `--drop-late-frames` / `--skip-frames` / `--audio-time-stretch` options, and lazy-loads `libvlc.so` only when needed.
- **Smooth TV UI & Remote Navigation:**
  - Decoupled playback position into its own `StateFlow<Long>` so only the progress bar updates during playback (zero full-screen Compose recomposition lag).
  - Removed duplicate D-Pad focus stops in `tvFocusHighlight` and added focus rings to library cards.
  - Disabled multi-touch gesture detectors on non-touch Android TVs.
  - Live engine + resolution/codec badge in the player top bar (e.g., `EXO 4K • 4K HEVC`).
- **Full TV Remote / D-Pad Support:**
  - **OK / Enter / Play-Pause:** reveal controls and toggle Play/Pause.
  - **Left / Right / Rewind / Fast-Forward:** seek ±10s with HUD preview.
  - **Up / Down / Menu:** reveal controls and auto-focus **Play/Pause**.
  - **Next / Previous / PageUp / PageDown:** switch videos.
  - **Back:** hides controls first, then exits player.
  - Native **hardware TV volume keys** pass straight through untouched.
- **Zero Stuck Video Switching:** 3.5s timeout-guarded VLC `stop()` with fresh `MediaPlayer` recovery + 28s open watchdog.

## Build From Source
```bash
gradle assembleDebug
```
