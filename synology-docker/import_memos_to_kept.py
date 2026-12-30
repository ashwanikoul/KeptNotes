#!/usr/bin/env python3
"""
Import notes AND attached photos from Memos (usememos/memos) into Kept Notes (ericerkz/kept).

Zero external dependencies (Python 3 stdlib only).

Supports TWO sources:
  1) Live Memos API (recommended — works over LAN or Tailscale):
       python3 import_memos_to_kept.py \
         --memos-url http://YOUR-NAS-IP:5230 \
         --memos-token YOUR_MEMOS_ACCESS_TOKEN \
         --kept-url http://YOUR-NAS-IP:6767 \
         --kept-user YOUR_KEPT_USERNAME

  2) Direct Memos SQLite database file (memos_prod.db):
       python3 import_memos_to_kept.py \
         --memos-db /path/to/memos_prod.db \
         --kept-url http://YOUR-NAS-IP:6767 \
         --kept-user YOUR_KEPT_USERNAME

Useful flags:
  --dry-run            Preview memos & photo counts without modifying Kept.
  --attach-photos-only Match memos with photos to existing Kept notes and attach
                       missing photos without creating duplicate notes.
"""

import argparse
import base64
import getpass
import html
import json
import mimetypes
import re
import sqlite3
import sys
import urllib.error
import urllib.parse
import urllib.request
import uuid
from typing import Any, Dict, List, Optional, Tuple


TAG_RE = re.compile(r"(?:^|\s)#([A-Za-z0-9_\-/]+)")
CHECKLIST_RE = re.compile(r"^(\s*)[-*]\s+\[([ xX])\]\s+(.*)$")
IMAGE_EXTS = {".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp", ".heic"}


def http_json(
    method: str,
    url: str,
    payload: Optional[Dict[str, Any]] = None,
    token: Optional[str] = None,
) -> Tuple[int, Any]:
    data = json.dumps(payload).encode("utf-8") if payload is not None else None
    headers = {"Accept": "application/json"}
    if data is not None:
        headers["Content-Type"] = "application/json"
    if token:
        headers["Authorization"] = f"Bearer {token}"
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=25) as resp:
            raw = resp.read().decode("utf-8", errors="replace")
            return resp.status, json.loads(raw) if raw.strip() else {}
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8", errors="replace")
        try:
            body = json.loads(raw)
        except Exception:
            body = {"error": raw}
        return e.code, body


def http_bytes(url: str, token: Optional[str] = None) -> Tuple[int, bytes, str]:
    headers = {}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    req = urllib.request.Request(url, headers=headers, method="GET")
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            ctype = resp.headers.get("Content-Type", "application/octet-stream")
            return resp.status, resp.read(), ctype
    except urllib.error.HTTPError as e:
        return e.code, b"", ""


def upload_image_to_kept(
    kept_url: str,
    kept_token: str,
    filename: str,
    data: bytes,
    mime_type: str,
) -> Optional[Dict[str, Any]]:
    boundary = f"----KeptImport{uuid.uuid4().hex}"
    safe_name = filename.replace('"', "").replace("\r", "").replace("\n", "") or "photo.jpg"
    body = bytearray()
    body.extend(f"--{boundary}\r\n".encode("utf-8"))
    body.extend(
        f'Content-Disposition: form-data; name="image"; filename="{safe_name}"\r\n'.encode("utf-8")
    )
    body.extend(f"Content-Type: {mime_type}\r\n\r\n".encode("utf-8"))
    body.extend(data)
    body.extend(f"\r\n--{boundary}--\r\n".encode("utf-8"))

    req = urllib.request.Request(
        f"{kept_url.rstrip('/')}/api/uploads/images",
        data=bytes(body),
        headers={
            "Authorization": f"Bearer {kept_token}",
            "Accept": "application/json",
            "Content-Type": f"multipart/form-data; boundary={boundary}",
        },
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            raw = resp.read().decode("utf-8", errors="replace")
            return json.loads(raw) if raw.strip() else None
    except urllib.error.HTTPError as e:
        err = e.read().decode("utf-8", errors="replace")
        print(f"  Image upload failed ({safe_name}, HTTP {e.code}): {err[:160]}", file=sys.stderr)
        return None


def is_image_attachment(att: Dict[str, Any]) -> bool:
    mime = str(att.get("type") or att.get("mimeType") or "").lower()
    if mime.startswith("image/"):
        return True
    fname = str(att.get("filename") or "").lower()
    return any(fname.endswith(ext) for ext in IMAGE_EXTS)


def download_memos_attachment(base_url: str, memos_token: str, att: Dict[str, Any]) -> Optional[Tuple[str, bytes, str]]:
    filename = str(att.get("filename") or "photo.jpg")
    mime = str(att.get("type") or att.get("mimeType") or "") or (mimetypes.guess_type(filename)[0] or "image/jpeg")

    # Inline base64 content (some Memos API versions include this)
    if att.get("content"):
        try:
            raw = base64.b64decode(att["content"])
            if raw:
                return filename, raw, mime
        except Exception:
            pass

    base = base_url.rstrip("/")
    candidates: List[str] = []
    ext_link = str(att.get("externalLink") or "").strip()
    if ext_link:
        candidates.append(ext_link)
    name = str(att.get("name") or "").strip().lstrip("/")
    uid = str(att.get("uid") or "").strip()
    encoded_fn = urllib.parse.quote(filename)
    if name:
        candidates.append(f"{base}/file/{name}/{encoded_fn}")
        candidates.append(f"{base}/file/{name}")
    if uid:
        candidates.append(f"{base}/file/resources/{uid}/{encoded_fn}")
        candidates.append(f"{base}/o/r/{uid}")

    for url in candidates:
        code, data, resp_mime = http_bytes(url, token=memos_token if url.startswith(base) else None)
        if code == 200 and data:
            final_mime = resp_mime.split(";")[0].strip() if resp_mime.startswith("image/") else mime
            return filename, data, final_mime
    return None


def fetch_memos_from_api(base_url: str, token: str) -> List[Dict[str, Any]]:
    base = base_url.rstrip("/")
    seen_keys = set()
    all_memos: List[Dict[str, Any]] = []
    errors: List[str] = []

    def add_batch(batch: List[Dict[str, Any]], forced_archived: bool = False) -> None:
        for m in batch:
            key = m.get("name") or m.get("uid") or m.get("id") or m.get("content")
            if key in seen_keys:
                continue
            seen_keys.add(key)
            state_str = str(m.get("state") or m.get("rowStatus") or "").upper()
            raw_atts = m.get("attachments") or m.get("resources") or m.get("resourceList") or []
            img_atts = [a for a in raw_atts if isinstance(a, dict) and is_image_attachment(a)]
            all_memos.append({
                "content": m.get("content") or "",
                "pinned": bool(m.get("pinned", False)),
                "archived": forced_archived or state_str == "ARCHIVED",
                "tags": m.get("tags") or [],
                "attachments": img_atts,
            })

    def fetch_paginated(path: str, extra_params: Dict[str, str], forced_archived: bool = False) -> bool:
        page_token = ""
        worked = False
        while True:
            params = {"pageSize": "100", **extra_params}
            if page_token:
                params["pageToken"] = page_token
            url = f"{base}{path}?{urllib.parse.urlencode(params)}"
            code, body = http_json("GET", url, token=token)
            if code != 200 or not isinstance(body, dict):
                errors.append(f"GET {path} ({extra_params}) -> HTTP {code}: {str(body)[:160]}")
                break
            if "memos" not in body:
                errors.append(f"GET {path} ({extra_params}) -> HTTP 200 without 'memos' key: {list(body.keys())}")
                break
            worked = True
            batch = body.get("memos") or []
            add_batch(batch, forced_archived=forced_archived)
            page_token = body.get("nextPageToken") or ""
            if not page_token or not batch:
                break
        return worked

    for endpoint_path in ("/api/memos", "/api/v1/memos"):
        ok_normal = fetch_paginated(endpoint_path, {"state": "NORMAL"}, forced_archived=False)
        ok_archived = fetch_paginated(endpoint_path, {"state": "ARCHIVED"}, forced_archived=True)
        if not ok_normal and not ok_archived:
            fetch_paginated(endpoint_path, {}, forced_archived=False)
        if all_memos:
            break

    if not all_memos:
        for auth_path in ("/api/v1/auth/status", "/api/v1/auth/me"):
            code, body = http_json(
                "POST" if auth_path.endswith("status") else "GET",
                f"{base}{auth_path}",
                payload={} if auth_path.endswith("status") else None,
                token=token,
            )
            if code == 200 and isinstance(body, dict):
                user_obj = body.get("user") if isinstance(body.get("user"), dict) else body
                user_name = user_obj.get("name") or ""
                if not user_name and user_obj.get("id"):
                    user_name = f"users/{user_obj['id']}"
                if user_name:
                    fetch_paginated(f"/api/v1/{user_name}/memos", {}, forced_archived=False)
                    fetch_paginated(f"/api/v1/{user_name}/memos", {"state": "ARCHIVED"}, forced_archived=True)
                    break

    if not all_memos:
        for row_status in ("NORMAL", "ARCHIVED"):
            url = f"{base}/api/v1/memo?rowStatus={row_status}"
            code, body = http_json("GET", url, token=token)
            if code == 200 and isinstance(body, list):
                add_batch(body, forced_archived=(row_status == "ARCHIVED"))
            else:
                errors.append(f"GET /api/v1/memo?rowStatus={row_status} -> HTTP {code}: {str(body)[:160]}")

    if not all_memos and errors:
        print("Diagnostics from Memos API:", file=sys.stderr)
        for err in errors[:5]:
            print(f"  - {err}", file=sys.stderr)

    return all_memos


def fetch_memos_from_sqlite(db_path: str) -> List[Dict[str, Any]]:
    conn = sqlite3.connect(db_path)
    conn.row_factory = sqlite3.Row
    try:
        cols = {row["name"] for row in conn.execute("PRAGMA table_info(memo)")}
        status_col = "row_status" if "row_status" in cols else None
        pinned_col = "pinned" if "pinned" in cols else None

        select_parts = ["id", "content"]
        if status_col:
            select_parts.append(status_col)
        if pinned_col:
            select_parts.append(pinned_col)

        rows = conn.execute(f"SELECT {', '.join(select_parts)} FROM memo ORDER BY id ASC").fetchall()
        memos = []
        for r in rows:
            content = r["content"] or ""
            if not content.strip():
                continue
            archived = bool(status_col and str(r[status_col]).upper() == "ARCHIVED")
            pinned = bool(pinned_col and r[pinned_col])
            memos.append({
                "content": content,
                "pinned": pinned,
                "archived": archived,
                "tags": [],
                "attachments": [],
            })
        return memos
    finally:
        conn.close()


def convert_memo_to_kept_note(memo: Dict[str, Any]) -> Dict[str, Any]:
    raw = (memo.get("content") or "").replace("\r\n", "\n").strip()
    lines = raw.split("\n")

    found_tags = list(memo.get("tags") or [])
    for match in TAG_RE.finditer(raw):
        tag = match.group(1).strip("/")
        if tag and tag not in found_tags:
            found_tags.append(tag)

    title = ""
    if lines:
        heading_match = re.match(r"^\s*#{1,3}\s+(.*)$", lines[0])
        if heading_match:
            title = heading_match.group(1).strip()
            lines = lines[1:]
            while lines and not lines[0].strip():
                lines = lines[1:]

    non_empty = [ln for ln in lines if ln.strip()]
    checklist_matches = [CHECKLIST_RE.match(ln) for ln in non_empty]
    is_checklist = bool(non_empty) and all(m is not None for m in checklist_matches)

    if is_checklist:
        check_boxes = []
        for idx, m in enumerate(checklist_matches, start=1):
            assert m is not None
            indent = min(len(m.group(1)) // 2, 2)
            done = m.group(2).lower() == "x"
            text = m.group(3).strip()
            check_boxes.append({
                "id": idx,
                "data": text,
                "done": done,
                "indentLevel": indent,
            })
        return {
            "noteTitle": title,
            "noteBody": "",
            "isCbox": True,
            "checkBoxes": check_boxes,
            "images": [],
            "labels": [{"name": tag, "added": True} for tag in found_tags],
            "pinned": bool(memo.get("pinned", False)),
            "archived": bool(memo.get("archived", False)),
            "trashed": False,
        }

    html_parts = []
    for ln in lines:
        if ln == "":
            html_parts.append("<p><br></p>")
        else:
            html_parts.append(f"<p>{html.escape(ln)}</p>")

    return {
        "noteTitle": title,
        "noteBody": "".join(html_parts),
        "isCbox": False,
        "checkBoxes": [],
        "images": [],
        "labels": [{"name": tag, "added": True} for tag in found_tags],
        "pinned": bool(memo.get("pinned", False)),
        "archived": bool(memo.get("archived", False)),
        "trashed": False,
    }


def login_kept(kept_url: str, username: str, password: str, totp: Optional[str]) -> str:
    payload: Dict[str, Any] = {"username": username, "password": password}
    if totp:
        payload["totpToken"] = totp
    code, body = http_json("POST", f"{kept_url.rstrip('/')}/api/auth/login", payload=payload)
    if code == 401 and isinstance(body, dict) and body.get("requires2FA") and not totp:
        totp_input = input("Kept 2FA code: ").strip()
        return login_kept(kept_url, username, password, totp_input)
    if code not in (200, 201) or not isinstance(body, dict) or not body.get("token"):
        raise RuntimeError(f"Kept login failed (HTTP {code}): {body}")
    return body["token"]


def resolve_kept_labels(kept_url: str, token: str, labels: List[Dict[str, Any]], cache: Dict[str, Dict[str, Any]]) -> List[Dict[str, Any]]:
    resolved = []
    for lbl in labels:
        name = str(lbl.get("name") or "").strip()
        if not name:
            continue
        key = name.lower()
        if key not in cache:
            code, resp = http_json("POST", f"{kept_url.rstrip('/')}/api/labels/find-or-create", payload={"name": name}, token=token)
            if code in (200, 201) and isinstance(resp, dict) and resp.get("id"):
                cache[key] = {"id": resp["id"], "name": resp.get("name") or name, "added": True}
            else:
                cache[key] = {"name": name, "added": True}
        resolved.append(cache[key])
    return resolved


def strip_html(s: str) -> str:
    return re.sub(r"\s+", " ", html.unescape(re.sub(r"<[^>]+>", " ", s or ""))).strip().lower()


def main() -> int:
    parser = argparse.ArgumentParser(description="Import Memos notes and photos into Kept Notes")
    src = parser.add_mutually_exclusive_group(required=True)
    src.add_argument("--memos-url", help="Memos server URL (e.g. http://YOUR-NAS-IP:5230)")
    src.add_argument("--memos-db", help="Path to local Memos SQLite DB (e.g. memos_prod.db)")
    parser.add_argument("--memos-token", help="Memos Access Token (Settings → My Account → Access Tokens)")
    parser.add_argument("--kept-url", default="http://localhost:6767", help="Kept server URL")
    parser.add_argument("--kept-user", required=True, help="Kept username")
    parser.add_argument("--kept-password", help="Kept password (prompted securely if omitted)")
    parser.add_argument("--totp", help="Optional Kept 2FA code")
    parser.add_argument("--dry-run", action="store_true", help="Preview memos and photo counts without importing")
    parser.add_argument(
        "--attach-photos-only",
        action="store_true",
        help="Match memos that have photos to existing Kept notes and attach missing photos without creating duplicates",
    )
    args = parser.parse_args()

    if args.memos_url:
        if not args.memos_token:
            print("Error: --memos-token is required when using --memos-url.", file=sys.stderr)
            return 1
        print(f"Fetching memos from {args.memos_url} ...")
        memos = fetch_memos_from_api(args.memos_url, args.memos_token)
    else:
        print(f"Reading memos from SQLite database {args.memos_db} ...")
        memos = fetch_memos_from_sqlite(args.memos_db)

    total_photos = sum(len(m.get("attachments") or []) for m in memos)
    print(f"Found {len(memos)} memo(s) with {total_photos} attached photo(s).")
    if not memos:
        return 0

    converted = [(m, convert_memo_to_kept_note(m)) for m in memos]

    if args.dry_run:
        for i, (m, note) in enumerate(converted, start=1):
            kind = "checklist" if note["isCbox"] else "note"
            photos = len(m.get("attachments") or [])
            if args.attach_photos_only and photos == 0:
                continue
            preview = note["noteTitle"] or (
                note["checkBoxes"][0]["data"] if note["checkBoxes"] else strip_html(note["noteBody"])[:60]
            )
            print(f"  [{i}] ({kind}) photos={photos} labels={[l['name'] for l in note['labels']]} :: {preview}")
        print("Dry run complete — no changes were made to Kept.")
        return 0

    password = args.kept_password or getpass.getpass(f"Kept password for {args.kept_user}: ")
    token = login_kept(args.kept_url, args.kept_user, password, args.totp)
    label_cache: Dict[str, Dict[str, Any]] = {}

    if args.attach_photos_only:
        code, snap = http_json("GET", f"{args.kept_url.rstrip('/')}/api/sync/bootstrap", token=token)
        if code != 200 or not isinstance(snap, dict):
            print(f"Failed to load existing Kept notes (HTTP {code})", file=sys.stderr)
            return 1
        existing_notes = snap.get("notes") or []
        updated = 0
        uploaded_count = 0
        for m, note in converted:
            atts = m.get("attachments") or []
            if not atts:
                continue
            target_title = note["noteTitle"].strip().lower()
            target_body = strip_html(note["noteBody"])
            match = None
            for en in existing_notes:
                et = str(en.get("noteTitle") or "").strip().lower()
                eb = strip_html(str(en.get("noteBody") or ""))
                if target_title and et == target_title:
                    match = en
                    break
                if target_body and target_body[:40] in eb:
                    match = en
                    break
            if not match:
                continue
            existing_imgs = list(match.get("images") or [])
            existing_names = {str(img.get("name") or "") for img in existing_imgs if isinstance(img, dict)}
            added_any = False
            for att in atts:
                dl = download_memos_attachment(args.memos_url, args.memos_token, att)
                if not dl:
                    continue
                fname, raw_bytes, mime = dl
                if fname in existing_names:
                    continue
                up = upload_image_to_kept(args.kept_url, token, fname, raw_bytes, mime)
                if up and up.get("url"):
                    existing_imgs.append({
                        "id": f"memos-{uuid.uuid4().hex[:10]}",
                        "dataUrl": up["url"],
                        "name": up.get("name") or fname,
                        "placement": "top",
                    })
                    uploaded_count += 1
                    added_any = True
            if added_any:
                put_code, put_resp = http_json(
                    "PUT",
                    f"{args.kept_url.rstrip('/')}/api/notes/{match['id']}",
                    payload={"images": existing_imgs},
                    token=token,
                )
                if put_code in (200, 204):
                    updated += 1
                else:
                    print(f"  Failed updating note #{match['id']} (HTTP {put_code}): {put_resp}", file=sys.stderr)
        print(f"Done! Attached {uploaded_count} photo(s) across {updated} existing Kept note(s).")
        return 0

    imported = 0
    uploaded_photos = 0
    failed = 0
    kept_endpoint = f"{args.kept_url.rstrip('/')}/api/notes"
    for idx, (m, note) in enumerate(converted, start=1):
        note["labels"] = resolve_kept_labels(args.kept_url, token, note["labels"], label_cache)
        atts = m.get("attachments") or []
        if atts and args.memos_url and args.memos_token:
            imgs = []
            for att in atts:
                dl = download_memos_attachment(args.memos_url, args.memos_token, att)
                if not dl:
                    continue
                fname, raw_bytes, mime = dl
                up = upload_image_to_kept(args.kept_url, token, fname, raw_bytes, mime)
                if up and up.get("url"):
                    imgs.append({
                        "id": f"memos-{uuid.uuid4().hex[:10]}",
                        "dataUrl": up["url"],
                        "name": up.get("name") or fname,
                        "placement": "top",
                    })
                    uploaded_photos += 1
            note["images"] = imgs

        code, resp = http_json("POST", kept_endpoint, payload=note, token=token)
        if code in (200, 201):
            imported += 1
        else:
            failed += 1
            print(f"  Failed memo #{idx} (HTTP {code}): {resp}", file=sys.stderr)

    print(f"Done! Imported {imported}/{len(converted)} notes and {uploaded_photos} photo(s) into Kept ({failed} failed).")
    return 0 if failed == 0 else 1


if __name__ == "__main__":
    raise SystemExit(main())
