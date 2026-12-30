# Kept Notes — Synology NAS (Container Manager) Setup

Host **Kept** (from [`ericerkz/kept`](https://github.com/ericerkz/kept)) privately on your Synology NAS using the official multi-arch Docker image (`ghcr.io/ericerkz/kept:latest`), with support for both **LAN** and **Tailscale** access.

## 1. Install in Synology Container Manager

1. Open **File Station** on your Synology NAS and create this folder inside your `docker` shared folder:
   ```text
   docker/
   └── kept-notes/
       ├── data/                ← empty folder (stores kept.sqlite, uploads, attachments & backups)
       └── docker-compose.yml   ← copy from synology-docker/docker-compose.yml
   ```
2. Open **Container Manager → Project → Create**:
   - **Project name**: `kept-notes`
   - **Path**: `/docker/kept-notes`
   - **Source**: Choose **Use existing `docker-compose.yml`** (or paste its contents).
   - *(Optional)* Adjust `TZ` (e.g. `Europe/London`) if needed. No `PUID`/`PGID` setup is required — the container runs directly as `root` so `./data` works out of the box on Synology DSM regardless of folder ownership.
3. Click **Next → Done**. Container Manager pulls `ghcr.io/ericerkz/kept:latest` and starts the container on port **6767**.

## 2. Create Your Admin Account

Open the Kept Web UI in your browser:
- **On LAN:** `http://<YOUR-NAS-IP>:6767`
- **On Tailscale:** `http://<YOUR-TAILSCALE-HOST>:6767`

Create your first **username** and **password** (this becomes your admin account).

## 3. Connect the Kept Notes Android App

1. Install the APK (`KeptNotes-v1.0.0.apk` from Releases or `app/build/outputs/apk/debug/app-debug.apk`) on your Android phone.
2. Open **Kept Notes → Settings → Synology NAS Sync**.
3. Enter your **LAN URL** (e.g. `http://<YOUR-NAS-IP>:6767`) and **Tailscale URL** (e.g. `http://<YOUR-TAILSCALE-HOST>:6767`).
4. Enter your Kept **username** and **password** (and 2FA code if enabled) and tap **Sign In & Sync**.
5. The app automatically switches between LAN and Tailscale, caches all notes locally offline in Room SQLite, and syncs two-way whenever your NAS is reachable.

## 4. Add to Your Homepage Dashboard

In your **Homepage** app, add a Docker service card:
- **Name:** `Kept Notes`
- **Port:** `6767`
- **LAN URL:** `http://<YOUR-NAS-IP>:6767`
- **Tailscale URL:** `http://<YOUR-TAILSCALE-HOST>:6767`
- **Health endpoint:** `/api/health`

## 5. Backups & Updates

- **Data location:** Everything lives inside `/volume1/docker/kept-notes/data/` (`kept.sqlite`, images, attachments, and scheduled backups).
- **Update Kept:** In Container Manager → **Project** → select `kept-notes` → **Action → Build** (or `docker compose pull && docker compose up -d`).
