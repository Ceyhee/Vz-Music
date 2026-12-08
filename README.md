<div align="center">

<img src=".github/assets/logo.png" alt="Vz Music Logo" width="112" height="112" />

# Vz Music

**A dedicated, deeply customizable YouTube Music client for Android.**

[![Version](https://img.shields.io/badge/version-1.7.3-FF0000?style=for-the-badge)](https://github.com/Ceyhee/Vz-Music/releases)
[![Android](https://img.shields.io/badge/Android-7.0%2B%20(API%2024)-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://github.com/Ceyhee/Vz-Music)
[![Media3](https://img.shields.io/badge/Engine-Media3%20ExoPlayer-0A84FF?style=for-the-badge)](https://developer.android.com/media/media3)
[![License](https://img.shields.io/badge/License-GPL--3.0-blue?style=for-the-badge)](LICENSE)

*Pure music streaming. Crisp HD 1200×1200 artwork. Liquid Glass & Apple Music aesthetics. Zero video clutter.*

</div>

---

## Overview

**Vz Music** (`com.vzmusic.android`) is a standalone Android music player built exclusively around **YouTube Music** — stripping away video-feed clutter, Shorts, and unnecessary bloat to focus entirely on audio quality, fluid design, and granular UI customization.

Built on **AndroidX Media3 (ExoPlayer)** with FFmpeg audio decoding, Vz Music delivers gapless playback, synced lyrics, offline caching & downloads, a 7-band + dynamic equalizer, and one of the most comprehensive layout & theme customization engines available on Android.

---

## Key Features

### Pure Music Streaming & Audio Engine
- **Dedicated YouTube Music Experience** — Home recommendations, Explore charts & moods, Personal Library, Search, Artist/Album/Playlist pages, and smart Radio queues.
- **High-Definition Cover Art Pipeline** — Forces `1200×1200` (`ARGB_8888`, `-l100`) artwork resolution across Now Playing, feeds, offline downloads, and embedded local-file tags.
- **Synced & Offline Lyrics** — Real-time live singing inline preview, full-screen synchronized lyrics with offset tuning, and offline `.lrc` caching for downloaded songs.
- **Studio-Grade Audio Controls** — Dynamic tone-pad Equalizer, 7-band manual Equalizer with presets, L/R channel balance, Crossfade (0–12s), Automix beat-matched transitions, loudness normalization, and per-network streaming quality (Wi-Fi / Mobile data).
- **Offline & Local Music** — Download songs directly to `Vz Music` storage, smart song caching, and full playback of local audio files stored on your device.
- **Privacy-First** — Zero ads, zero analytics, zero trackers, and optional Google account sign-in via official OAuth device flow.

---

### Global App Themes (`Settings → Customization → Theme & colors`)

Switch the entire visual identity of Vz Music — accent colors, page background surfaces, glass refraction, navigation chrome, card styles, and Now Playing layout — in a single tap:

| Theme | Aesthetic |
| :--- | :--- |
| **Vz Music Default** | Pure AMOLED black, Ember Red accent, floating Liquid Glass pills, Full Bleed player |
| **Apple Music** | Pure black, Apple Crimson (`#FA233B`), Frosted Glass cards, large framed album card with pause-shrink |
| **Apple Music Light** | Crisp white surfaces, Apple Crimson accent, light Frosted Glass cards & Apple Music player |
| **YouTube Music Original** | Authentic `#030303` charcoal, YouTube Red (`#FF0000`), classic docked bars, sharp covers & matte buttons |
| **Spotify Midnight** | `#121212` charcoal, Spotify Green (`#1DB954`), classic bars & solid white play button |
| **Tidal HiFi** | AMOLED black, electric Cyan (`#00E5FF`), lit-rim cards, glass capsule nav & centered studio player |
| **Midnight Ocean** | Deep navy (`#07111F`), Ocean Blue accent, dual-light glass cards & mist sheets |
| **Velvet Amethyst** | Royal plum-black (`#10091A`), vivid Purple (`#A855F7`), mist glass & gradient accent play button |
| **SoundCloud Sunset** | Warm charcoal, SoundCloud Orange (`#FF5500`), corner-ember cards & thick orange seek bar |

> Plus an independent **Page Background Tint** override (*Auto*, *Pure AMOLED Black*, *Charcoal Dark*, *Midnight Navy*, *Royal Plum*, *Deep Forest*, *Warm Espresso*) to mix and match with any accent color.

---

### Categorized Layout Customization

All customization options are organized into **7 clean categories** under **Settings → Customization**:

1. **Theme & Colors** — Global app themes, Dark/Light/System mode, Page background tint, Accent palette, 7 Card styles, Liquid Glass toggle, and Sheet styles (Glass / AMOLED / Mist).
2. **Top Bar & Brand** — Floating glass pills vs. Classic docked bar, custom brand title & opacity, and Home mood filter chips.
3. **Home & Feed Layout** — 3×3 Speed Dial, cover glow, cover corner radius, shelf card size, Library grid columns (2–4), and subtitle visibility.
4. **Navigation Bar** — Live interactive preview, 3 bar styles (*Default Glass*, *Glassy Capsule*, *Minimal Jelly*), tab labels, tab glow, lens motion, auto-fold on scroll, and Size / Spacing / Transparency / Blur sliders.
5. **Now Playing Layout** — One of the most detailed player customizers on Android:
   - **Quick Layout Presets:** *Classic Full Bleed*, *Apple Music*, *Compact Studio*, *Minimal Focus*.
   - **Artwork & Backdrop:** 5 framing modes (*Full Bleed*, *Framed Card*, *Compact Card*, *Wide Cinematic*, *Circle / Vinyl*), Apple Music pause-shrink spring animation, bottom fade depth, corner radius, shadow, scale (`65%–120%`), vertical offset, side padding, ambient blur, backdrop darkness, and beat pulse.
   - **Scale, Padding & Spacing:** Overall UI scale (`75%–115%`), density, side margin, bottom lift, and individual gaps between Title, Seek Bar, Volume Bar, Audio Quality Pill, and Bottom Actions.
   - **Header, Inline Lyrics & Transport:** Exact title/artist/timestamp font sizes, title-artist gap, alignment, bounce animation, live-toggled inline lyrics (placement, alignment, max lines, size, spacing, opacity), Play/Pause styles (*Clean*, *Solid White*, *Glass*, *Accent*), exact button sizes, surface consistency, and individual bottom row toggles.
6. **Mini Player Layout** — YouTube Music circular seek/loading indicator (or Neon ring / Bottom bar / Off), X close button, swipe-down dismiss, IME keyboard auto-lift, Like button toggle, artist subtitle, cover shape (*Rounded Square*, *Circle*, *Sharp*), and compact 48 dp mode.
7. **Effects & Performance** — Authentic YouTube Music loading spinner & opening disc animation (default), 9 loading spinner styles, 7 launch animations, Search & typing glow, haptics, pull-to-refresh sound, Clear cache utility, and High Refresh Rate (120 Hz) mode.

---

## Building from Source

### Prerequisites
- **JDK 17+**
- **Android SDK** (compileSdk 37, minSdk 24)
- **Gradle Wrapper** (included)

### Build Universal Debug APK

```bash
git clone https://github.com/Ceyhee/Vz-Music.git
cd Vz-Music
./gradlew :mobile:assembleStmobileDebug
```

On Windows PowerShell:

```powershell
.\gradlew.bat :mobile:assembleStmobileDebug
```

The universal APK (`armeabi-v7a`, `arm64-v8a`, `x86`) is generated at:

```text
mobile/build/outputs/renamed_apks/stmobileDebug/VzMusic_<version>_universal.apk
```

### Build Release APK

Create a `keystore.properties` file in the project root (ignored by Git):

```properties
storeFile=/path/to/release.jks
storePassword=your_store_password
keyAlias=your_key_alias
keyPassword=your_key_password
```

Then run:

```bash
./gradlew :mobile:assembleStmobileRelease
```

---

## Project Structure

```text
Vz-Music/
├── mobile/                      # Main Vz Music Android app module (stmobile flavor)
├── common/                      # Shared playback controllers, presenters & models
├── MediaServiceCore/            # YouTube Music InnerTube API & stream extraction
├── SharedModules/               # Core utilities, preferences & UI helpers
├── sabr-media3/                 # Media3 SABR adaptive streaming support
├── doubletapplayerview-media3/  # Player gesture & double-tap seek view
├── filepicker-lib/              # Library import/export file picker
├── slidableactivity/            # Smooth swipe-back activity transitions
└── macrobenchmark/              # Startup & scrolling performance benchmarks
```

---

## Privacy & License

- **Privacy:** Vz Music collects zero telemetry, analytics, or personal data. See [PRIVACY.md](PRIVACY.md) for details.
- **License:** Distributed under the **GNU General Public License v3.0**. See [LICENSE](LICENSE) for full license terms.
