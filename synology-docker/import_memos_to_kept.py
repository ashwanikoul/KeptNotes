#!/usr/bin/env python3
"""
Import notes from Memos (usememos/memos) into Kept Notes (ericerkz/kept).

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

Add --dry-run to preview what will be imported without creating notes in Kept.
"""

import argparse
import getpass
import html
import json
import re
import sqlite3
import sys
import urllib.error
import urllib.parse
import urllib.request
from typing import Any, Dict, List, Optional, Tuple


TAG_RE = re.compile(r"(?:^|\s)#([A-Za-z0-9_\-/]+)")
CHECKLIST_RE = re.compile(r"^(\s*)[-*]\s+\[([ xX])\]\s+(.*)$")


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
        with urllib.request.urlopen(req, timeout=20) as resp:
            raw = resp.read().decode("utf-8", errors="replace")
            return resp.status, json.loads(raw) if raw.strip() else {}
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8", errors="replace")
        try:
            body = json.loads(raw)
        except Exception:
            body = {"error": raw}
        return e.code, body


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
            all_memos.append({
                "content": m.get("content") or "",
                "pinned": bool(m.get("pinned", False)),
                "archived": forced_archived or state_str == "ARCHIVED",
                "tags": m.get("tags") or [],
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

    # 1) Try latest Memos REST API (/api/memos) first, then /api/v1/memos
    for endpoint_path in ("/api/memos", "/api/v1/memos"):
        ok_normal = fetch_paginated(endpoint_path, {"state": "NORMAL"}, forced_archived=False)
        ok_archived = fetch_paginated(endpoint_path, {"state": "ARCHIVED"}, forced_archived=True)
        if not ok_normal and not ok_archived:
            fetch_paginated(endpoint_path, {}, forced_archived=False)
        if all_memos:
            break

    # 2) If still empty, check current user via /api/v1/auth/status or /api/v1/auth/me and query /api/v1/users/{id}/memos
    if not all_memos:
        for auth_path in ("/api/v1/auth/status", "/api/v1/auth/me"):
            code, body = http_json("POST" if auth_path.endswith("status") else "GET", f"{base}{auth_path}", payload={} if auth_path.endswith("status") else None, token=token)
            if code == 200 and isinstance(body, dict):
                user_obj = body.get("user") if isinstance(body.get("user"), dict) else body
                user_name = user_obj.get("name") or ""
                if not user_name and user_obj.get("id"):
                    user_name = f"users/{user_obj['id']}"
                if user_name:
                    fetch_paginated(f"/api/v1/{user_name}/memos", {}, forced_archived=False)
                    fetch_paginated(f"/api/v1/{user_name}/memos", {"state": "ARCHIVED"}, forced_archived=True)
                    break

    # 3) Fallback: older Memos API (/api/v1/memo)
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

        select_parts = ["content"]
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
            })
        return memos
    finally:
        conn.close()


def convert_memo_to_kept_note(memo: Dict[str, Any]) -> Dict[str, Any]:
    raw = (memo.get("content") or "").replace("\r\n", "\n").strip()
    lines = raw.split("\n")

    # Extract #tags into Kept labels
    found_tags = list(memo.get("tags") or [])
    for match in TAG_RE.finditer(raw):
        tag = match.group(1).strip("/")
        if tag and tag not in found_tags:
            found_tags.append(tag)

    # Use leading `# Heading` or `## Heading` as the note title if present
    title = ""
    if lines:
        heading_match = re.match(r"^\s*#{1,3}\s+(.*)$", lines[0])
        if heading_match:
            title = heading_match.group(1).strip()
            lines = lines[1:]
            while lines and not lines[0].strip():
                lines = lines[1:]

    # Detect if remaining non-empty lines are mostly markdown checklist items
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
        kept_labels = [{"name": tag, "added": True} for tag in found_tags]
        return {
            "noteTitle": title,
            "noteBody": "",
            "isCbox": True,
            "checkBoxes": check_boxes,
            "labels": kept_labels,
            "pinned": bool(memo.get("pinned", False)),
            "archived": bool(memo.get("archived", False)),
            "trashed": False,
        }

    # Regular note: convert lines to Kept's <p>...</p> HTML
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


def main() -> int:
    parser = argparse.ArgumentParser(description="Import Memos notes into Kept Notes")
    src = parser.add_mutually_exclusive_group(required=True)
    src.add_argument("--memos-url", help="Memos server URL (e.g. http://YOUR-NAS-IP:5230)")
    src.add_argument("--memos-db", help="Path to local Memos SQLite DB (e.g. memos_prod.db)")
    parser.add_argument("--memos-token", help="Memos Access Token (Settings → My Account → Access Tokens)")
    parser.add_argument("--kept-url", default="http://localhost:6767", help="Kept server URL")
    parser.add_argument("--kept-user", required=True, help="Kept username")
    parser.add_argument("--kept-password", help="Kept password (prompted securely if omitted)")
    parser.add_argument("--totp", help="Optional Kept 2FA code")
    parser.add_argument("--dry-run", action="store_true", help="Preview memos without importing")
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

    print(f"Found {len(memos)} memo(s).")
    if not memos:
        return 0

    converted = [convert_memo_to_kept_note(m) for m in memos]

    if args.dry_run:
        for i, note in enumerate(converted, start=1):
            kind = "checklist" if note["isCbox"] else "note"
            preview = note["noteTitle"] or (
                note["checkBoxes"][0]["data"] if note["checkBoxes"] else note["noteBody"][:60]
            )
            print(f"  [{i}] ({kind}) labels={note['labels']} pinned={note['pinned']} archived={note['archived']} :: {preview}")
        print("Dry run complete — no notes were created.")
        return 0

    password = args.kept_password or getpass.getpass(f"Kept password for {args.kept_user}: ")
    token = login_kept(args.kept_url, args.kept_user, password, args.totp)

    imported = 0
    failed = 0
    kept_endpoint = f"{args.kept_url.rstrip('/')}/api/notes"
    for idx, note in enumerate(converted, start=1):
        code, resp = http_json("POST", kept_endpoint, payload=note, token=token)
        if code in (200, 201):
            imported += 1
        else:
            failed += 1
            print(f"  Failed memo #{idx} (HTTP {code}): {resp}", file=sys.stderr)

    print(f"Done! Imported {imported}/{len(converted)} notes into Kept ({failed} failed).")
    return 0 if failed == 0 else 1


if __name__ == "__main__":
    raise SystemExit(main())
