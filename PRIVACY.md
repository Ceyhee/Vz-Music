# Privacy Policy for Vz Music

**Last updated:** December 2026

This Privacy Policy applies to **Vz Music** (`com.vzmusic.android`), an open-source YouTube Music client for Android. Vz Music is an independent music player and is not affiliated with Google or YouTube.

## 1. Zero Data Collection

Vz Music has **no backend server of its own** and collects **no personal data**.
- No analytics or telemetry SDKs (no Firebase, no Crashlytics, no Sentry, no ad networks).
- No tracking, profiling, or third-party data sharing.
- All app settings, custom themes, playlists on device, cached songs, and listening history stay strictly on your phone.

## 2. Network Requests

Vz Music communicates directly from your device only to:
- **YouTube Music / Google APIs** to fetch music feeds, search results, artwork, audio streams, and (if you choose to sign in) your personal library & playlists.
- **Public lyrics providers** (such as LRCLIB) when fetching synchronized or plain lyrics for the currently playing track.

## 3. Optional Account Sign-In

Sign-in is completely optional. If you sign in, authentication uses Google's official OAuth 2.0 device flow directly with Google. Credentials and tokens are stored locally on your device and can be removed at any time by signing out or clearing app data.

## 4. Permissions

- **Internet & Network State:** Required to stream audio, fetch metadata, and load cover artwork.
- **Audio / Media Storage (optional):** Used only if you browse local phone music or save downloaded songs to device storage.
- **Notifications (Android 13+):** Used strictly for the active media playback notification and download progress.
