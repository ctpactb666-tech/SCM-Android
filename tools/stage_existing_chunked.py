#!/usr/bin/env python3
"""Stage a previously signed SCM Android artifact in small verified pieces.

No rebuild and no signing credentials. Uses the same restricted ephemeral
GitHub OIDC identity as the signed release workflow.
"""
import json
import os
import time
import urllib.error
import urllib.parse
import urllib.request
from stage_owner_candidate import AUDIENCE, BASE, NoRedirect, oidc_token, release_bundle

CHUNK_SIZE = 512 * 1024


def stage_existing():
    if os.getenv("GITHUB_REPOSITORY") != "ctpactb666-tech/SCM-Android":
        raise RuntimeError("Unexpected repository")
    if os.getenv("GITHUB_REF") != "refs/heads/feature/scm-159-device-fixes":
        raise RuntimeError("Unexpected branch")
    meta, raw = release_bundle("dist")
    if meta["version_code"] != 160:
        raise RuntimeError("Unexpected version")
    opener = urllib.request.build_opener(NoRedirect())
    with opener.open(BASE+"/health", timeout=15) as response:
        health = json.load(response)
    if not (health.get("enabled") and health.get("release_ready")
            and health.get("service") == "scm-party-android"):
        raise RuntimeError("Release API unavailable")
    latest = 0
    token = ""
    for offset in range(0, len(raw), CHUNK_SIZE):
        chunk = raw[offset:offset+CHUNK_SIZE]
        args = urllib.parse.urlencode({
            "sha256": meta["sha256"],
            "size": len(raw),
            "offset": offset,
            "version_code": meta["version_code"],
            "version_name": meta["version_name"],
            "notes": "Личный тест SCM Android 160. Только суперадмин.",
            "confirm": "true",
        })
        url = BASE+"/apk/upload-chunk?"+args
        for attempt in range(4):
            if time.monotonic()-latest > 120 or not token:
                token = oidc_token(opener)
                latest = time.monotonic()
            req = urllib.request.Request(
                url, data=chunk, method="POST",
                headers={"Content-Type": "application/octet-stream",
                         "X-SCM-GitHub-OIDC": token})
            try:
                with opener.open(req, timeout=30) as resp:
                    answer = json.load(resp)
                    status = resp.status
                break
            except urllib.error.HTTPError as error:
                message = error.read(2048)
                try:
                    code = json.loads(message).get("error","unknown")
                except ValueError:
                    code = "unknown"
                if error.code == 409 and code == "offset_conflict":
                    raise RuntimeError("Chunk offset conflict; server-side partial upload needs inspection") from None
                if error.code not in (408, 429, 500, 502, 503, 504) or attempt == 3:
                    raise RuntimeError(f"Chunk rejected: HTTP {error.code} ({str(code)[:64]})") from None
            except (urllib.error.URLError, OSError, TimeoutError) as error:
                reason = getattr(error, "reason", error)
                print("Chunk transfer error:", type(reason).__name__, "at offset", offset, flush=True)
                if attempt == 3:
                    raise RuntimeError("Chunk transport failed") from None
            token = ""
            time.sleep(attempt+1)
        if offset+len(chunk) < len(raw):
            if status not in (200, 202) or answer.get("received", 0) < offset+len(chunk):
                raise RuntimeError("Chunk not acknowledged")
        else:
            if status != 201 or answer.get("candidate") is not True:
                raise RuntimeError("Final chunk was not staged")
            if answer.get("release",{}).get("sha256") != meta["sha256"]:
                raise RuntimeError("Candidate checksum does not match signed APK")
        if (offset // CHUNK_SIZE + 1) % 8 == 0:
            print("Accepted", offset+len(chunk), "of", len(raw), "bytes", flush=True)
    print("Signed APK staged for SCM owner only. Public release unchanged.", flush=True)


if __name__ == "__main__":
    stage_existing()
