# Kept Notes (Synology NAS Docker + Android App)

A private, self-hosted Google Keep-style notes suite powered by [**Kept**](https://github.com/ericerkz/kept) running in **Synology NAS Container Manager**, paired with an offline-first **Android app (Kotlin + Jetpack Compose + Room)** featuring automatic **LAN / Tailscale** failover and a **Memos → Kept** migration script.

## What's Included

- **`synology-docker/`**
  - [`docker-compose.yml`](synology-docker/docker-compose.yml) — Simplified, root-compatible Synology DSM Container Manager compose file using `ghcr.io/ericerkz/kept:latest` on port `6767`.
  - [`README.md`](synology-docker/README.md) — Step-by-step Synology Container Manager setup guide.
  - [`import_memos_to_kept.py`](synology-docker/import_memos_to_kept.py) — Zero-dependency Python script to migrate notes, `#tags`, checklists, pinned, and archived items from [Memos](https://github.com/usememos/memos) (via `/api/memos`, `/api/v1/memos`, or `memos_prod.db`) into Kept.
- **`app/` (Android — Kotlin + Jetpack Compose + Room + WorkManager)**
  - **Offline-first two-way sync** with your Kept NAS server (`/api/auth/login` with 2FA support, `/api/sync/bootstrap`, `/api/notes`).
  - **Dual-route NAS failover**: automatically switches between your LAN URL and Tailscale URL.
  - **Keep-style UX**: 2-column masonry grid / list toggle, pinned notes, interactive checklists (with indentation & check-off), official Kept 22-color palette, labels, Archive & Trash, instant search, Android Share Sheet receiver, and System / Light / Dark themes.

## Quick Start

### 1. Deploy on Synology NAS
Follow [`synology-docker/README.md`](synology-docker/README.md) to start the Kept server in Synology Container Manager on port `6767`.

### 2. Build Android APK
Requires **JDK 17** and **Android SDK 36** (`minSdk 26`, `targetSdk 36`):

```bash
./gradlew testDebugUnitTest assembleDebug
```

APK output: `app/build/outputs/apk/debug/app-debug.apk` (or download from [Releases](https://github.com/ashwanikoul/KeptNotes/releases)).

## Credits & Attribution

- **Kept** by [ericerkz](https://github.com/ericerkz) — This project is built around the open-source [**ericerkz/kept**](https://github.com/ericerkz/kept) server, API, Docker image (`ghcr.io/ericerkz/kept:latest`), and color palette design (`AGPL-3.0-only`). Full credit for Kept goes to the upstream author and contributors.
- **Memos** — The optional migration script supports importing notes from [usememos/memos](https://github.com/usememos/memos).
