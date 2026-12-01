#!/usr/bin/env python3
"""Local MWM catalog proxy for NEWVER overview hardlink simulation.

Serves on 127.0.0.1:18080 (use with `adb reverse tcp:18080 tcp:18080`).

Modes via query / path:
  GET /mwm/current.json
    ?mode=same_cid   -> version 261201, overviews keep content_id, URLs under 261201/
    ?mode=new_cid    -> same but content_id rewritten to force re-download
    (default same_cid; set OVERVIEW_PROXY_MODE env)

  GET /mwm/261201/...  -> fetches upstream /mwm/261115/... (or OVERVIEW_PROXY_SRC_VER)
  GET /mwm/<other>/... -> proxied to upstream
"""

from __future__ import annotations

import json
import os
import sys
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

UPSTREAM = os.environ.get("OVERVIEW_PROXY_UPSTREAM", "https://navigate-me.duckdns.org").rstrip("/")
NEW_VER = os.environ.get("OVERVIEW_PROXY_NEW_VER", "261201")
SRC_VER = os.environ.get("OVERVIEW_PROXY_SRC_VER", "261115")
MODE = os.environ.get("OVERVIEW_PROXY_MODE", "same_cid")  # same_cid | new_cid | no_overviews
PORT = int(os.environ.get("OVERVIEW_PROXY_PORT", "18080"))


def fetch(path: str) -> tuple[int, bytes, str]:
    url = f"{UPSTREAM}{path}"
    req = urllib.request.Request(url, headers={"User-Agent": "NaviOverviewNewverProxy/1.0"})
    try:
        with urllib.request.urlopen(req, timeout=120) as resp:
            ctype = resp.headers.get("Content-Type", "application/octet-stream")
            return resp.status, resp.read(), ctype
    except urllib.error.HTTPError as e:
        return e.code, e.read() if e.fp else b"", "text/plain"


def build_catalog(mode: str) -> bytes:
    code, body, _ = fetch("/mwm/current.json")
    if code != 200:
        raise SystemExit(f"upstream current.json HTTP {code}")
    cat = json.loads(body.decode())
    old_ver = cat.get("version", SRC_VER)
    cat["version"] = NEW_VER
    if mode == "no_overviews":
        cat.pop("overviews", None)
    else:
        overs = cat.get("overviews") or []
        for ov in overs:
            url = ov.get("url") or ""
            ov["url"] = url.replace(f"{old_ver}/", f"{NEW_VER}/", 1).replace(
                f"{SRC_VER}/", f"{NEW_VER}/", 1
            )
            if mode == "new_cid":
                cid = ov.get("content_id") or "cid"
                ov["content_id"] = f"{cid}-newver-test"
        cat["overviews"] = overs
    # Keep leaf URLs pointing at NEW_VER so install looks for that tree; proxy remaps.
    for leaf in cat.get("leaves") or []:
        for key in ("sidecar_url", "comaps_file"):
            pass
        if "sidecar_url" in leaf and isinstance(leaf["sidecar_url"], str):
            leaf["sidecar_url"] = leaf["sidecar_url"].replace(f"{old_ver}/", f"{NEW_VER}/").replace(
                f"{SRC_VER}/", f"{NEW_VER}/"
            )
    return json.dumps(cat, indent=2).encode()


class Handler(BaseHTTPRequestHandler):
    def log_message(self, fmt, *args):
        sys.stderr.write("proxy: " + (fmt % args) + "\n")

    def do_GET(self):
        path = self.path.split("?", 1)[0]
        if path in ("/mwm/current.json", "/current.json"):
            mode = MODE
            if "mode=new_cid" in self.path:
                mode = "new_cid"
            elif "mode=same_cid" in self.path:
                mode = "same_cid"
            elif "mode=no_overviews" in self.path:
                mode = "no_overviews"
            try:
                body = build_catalog(mode)
            except Exception as e:
                self.send_error(502, str(e))
                return
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return

        # Remap new version paths to source version on upstream.
        upstream_path = path
        if f"/mwm/{NEW_VER}/" in path:
            upstream_path = path.replace(f"/mwm/{NEW_VER}/", f"/mwm/{SRC_VER}/", 1)
        code, body, ctype = fetch(upstream_path)
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


def main():
    httpd = ThreadingHTTPServer(("127.0.0.1", PORT), Handler)
    print(
        f"overview-newver-proxy on 127.0.0.1:{PORT} mode={MODE} "
        f"new={NEW_VER} src={SRC_VER} upstream={UPSTREAM}",
        flush=True,
    )
    httpd.serve_forever()


if __name__ == "__main__":
    main()
