# XtraPlus 1.4.15

### New Features
- **Chromecast / Google Cast (Mobile)** *(contributed by @foxwoosh)*:
  - Cast live streams, VODs, and clips directly from your phone or tablet to a Chromecast or Google TV device.
  - Off by default — enable the **Cast** button in *Settings → Player → Player buttons*.
- **Free Pinch-to-Zoom (Mobile)**:
  - Pinch with two fingers to zoom up to **4×** into any area of a live stream, VOD, or clip, drag with one finger to pan around, and double-tap (or pinch back out) to reset.
  - Toggleable in *Settings → Player → Free pinch zoom*.
- **Contributors in About (TV & Mobile)**:
  - Added a **Contributors** section in *Settings → About* highlighting community members who contributed to XtraPlus.

### Stability & Bug Fixes (Android TV)
- **MultiStream Anti-Freeze Protection**:
  - Staggered multi-view tile startup and clean decoder handoff from solo playback, plus an automatic anti-freeze watchdog that recovers stalled tiles without needing to reboot your Android TV box.
- **Low-RAM Android TV Stability**:
  - Automatically reduces background memory cache and releases idle preview decoders immediately on low-memory Android TV devices to prevent unexpected app closures.

### Install
- **Direct APK**: Download the 1.4.15 APK below and install it over the previous version — your settings and account are kept.
- **Android TV / Fire TV (Downloader app)**: Enter code **`8750269`** (or `aftv.news/8750269`) to always download the latest release automatically.
