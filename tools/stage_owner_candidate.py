#!/usr/bin/env python3
"""Stage a signed feature candidate into SCM's owner-only catalogue via OIDC.

Never publishes to users. No stored SCM password/token and no follow-redirect
on credential-bearing HTTP requests. Must run inside GitHub Actions only.
"""
import hashlib
import json
import os
from pathlib import Path
import re
import time
import urllib.error
import urllib.parse
import urllib.request

AUDIENCE = "scm-party-android-candidate:1477951696"
BASE = "https://bot-1787818964-2094-ivan-amen.bothost.tech/api/party/android"

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


def release_bundle(folder):
    files = list(Path(folder).rglob("*.json"))
    if len(files) != 1:
        raise ValueError("Expected exactly one signed release metadata file")
    meta = json.loads(files[0].read_text(encoding="utf-8"))
    filename = meta["file"]
    if Path(filename).name != filename:
        raise ValueError("Invalid APK filename")
    apk = files[0].parent / filename
    raw = apk.read_bytes()
    if not (0 < len(raw) <= 100 * 1024 * 1024
            and len(raw) == meta["size"]
            and hashlib.sha256(raw).hexdigest() == meta["sha256"]
            and meta["package"] == "com.scm.party"
            and isinstance(meta["version_code"], int)
            and meta["version_code"] > 159):
        raise ValueError("Candidate integrity or version check failed")
    return meta, raw


def oidc_token(opener):
    url = os.environ["ACTIONS_ID_TOKEN_REQUEST_URL"]
    parts = urllib.parse.urlsplit(url)
    if parts.scheme != "https":
        raise RuntimeError("OIDC URL is not HTTPS")
    parameters = [(k, v) for k, v in urllib.parse.parse_qsl(parts.query)
                  if k != "audience"]
    parameters.append(("audience", AUDIENCE))
    url = urllib.parse.urlunsplit(parts._replace(query=urllib.parse.urlencode(parameters)))
    req = urllib.request.Request(url, headers={
        "Authorization": "Bearer " + os.environ["ACTIONS_ID_TOKEN_REQUEST_TOKEN"]})
    with opener.open(req, timeout=25) as response:
        token = json.load(response)["value"]
    if not isinstance(token, str) or len(token) > 16384 or token.count(".") != 2:
        raise RuntimeError("Invalid workload identity")
    print("::add-mask::" + token, flush=True)
    return token


def main():
    if os.environ.get("GITHUB_REPOSITORY") != "ctpactb666-tech/SCM-Android":
        raise RuntimeError("Unexpected repository")
    if os.environ.get("GITHUB_REF") != "refs/heads/feature/scm-159-device-fixes":
        raise RuntimeError("Not a private feature candidate")
    meta, raw = release_bundle("dist")
    opener = urllib.request.build_opener(NoRedirect())
    with opener.open(BASE + "/health", timeout=15) as response:
        health = json.load(response)
    if not (health.get("enabled") and health.get("release_ready")
            and health.get("service") == "scm-party-android"):
        raise RuntimeError("SCM Bothost release API is not enabled and ready")
    query = urllib.parse.urlencode({
        "confirm": "true",
        "version_code": meta["version_code"],
        "version_name": meta["version_name"],
        "notes": "Личный тест: адаптация фото и видео сборов под экран. Только суперадмин.",
    })
    for attempt in range(3):
        identity = oidc_token(opener)
        req = urllib.request.Request(
            BASE + "/apk/upload?" + query,
            data=raw,
            headers={
                "Content-Type": "application/octet-stream",
                "X-SCM-GitHub-OIDC": identity,
            },
            method="POST",
        )
        try:
            with opener.open(req, timeout=160) as response:
                result = json.load(response)
            if result.get("candidate") is not True:
                raise RuntimeError("Server did not confirm private candidate")
            if result.get("release", {}).get("sha256") != meta["sha256"]:
                raise RuntimeError("Server candidate checksum mismatch")
            print("Private owner-only SCM candidate staged.")
            return
        except urllib.error.HTTPError as error:
            body = error.read(2048)
            try:
                reason = json.loads(body).get("error", "unknown")
                if not isinstance(reason, str) or not re.fullmatch(r"[a-z_]{1,64}", reason):
                    reason = "unknown"
            except (ValueError, TypeError):
                reason = "unknown"
            print(f"Candidate staging failed: HTTP {error.code} ({reason})", flush=True)
            if error.code not in (408, 429, 500, 502, 503, 504) or attempt == 2:
                raise RuntimeError(f"Candidate staging rejected ({error.code}: {reason})") from None
        except (urllib.error.URLError, OSError, TimeoutError) as error:
            # Some reverse proxies terminate a large APK upload before an HTTP
            # response; retry with a fresh short-lived GitHub OIDC identity.
            reason = getattr(error, "reason", error)
            # The reason contains transport diagnostics, never the OIDC token or APK.
            print(f"Candidate upload transport failure: {type(error).__name__} / {type(reason).__name__}: {str(reason)[:260]}; attempt {attempt+1}/3", flush=True)
            if attempt == 2:
                raise RuntimeError("SCM upload transport failed across three attempts") from None
        if attempt < 2:
            time.sleep(5 * (attempt + 1))
    raise RuntimeError("Owner-only staging unavailable")


if __name__ == "__main__":
    main()
