#!/usr/bin/env python3
"""Create a persistent signing key locally and set GitHub Actions secrets via stdin.
Never commit the keystore, password or Base64 key. Run only on a trusted machine.
"""
import argparse
import base64
import getpass
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys

REPO = "ctpactb666-tech/SCM-Android"
SECRET_NAMES = ("SCM_RELEASE_KEYSTORE_BASE64", "SCM_RELEASE_STORE_PASSWORD",
                "SCM_RELEASE_KEY_ALIAS", "SCM_RELEASE_KEY_PASSWORD", "SCM_APK_SIGNER_SHA256")

def run(argv, **kwargs):
    return subprocess.run(argv, check=True, **kwargs)

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--keystore", type=Path, default=Path.home()/".scm-party-signing"/"scm-party-release.p12")
    parser.add_argument("--alias", default="scm-party")
    parser.add_argument("--resume", action="store_true", help="Complete partial setup using the SAME existing keystore only")
    args = parser.parse_args()
    key = args.keystore.expanduser().resolve()
    root = Path(__file__).resolve().parents[1]
    if key == root or root in key.parents:
        raise SystemExit("Keep the private key outside the repository")
    if not shutil.which("keytool") or not shutil.which("gh"):
        raise SystemExit("Install JDK 17 and GitHub CLI; authenticate with gh auth login first")
    existing = json.loads(run(["gh","secret","list","--repo",REPO,"--json","name"],capture_output=True,text=True).stdout)
    present = {item["name"] for item in existing}.intersection(SECRET_NAMES)
    if present and (not args.resume or not key.is_file()):
        raise SystemExit("Signing secrets already exist. Do not replace the permanent signing key. Use --resume only with the original key after checking its fingerprint.")
    if args.resume and not key.is_file():
        raise SystemExit("Resume requires the original keystore")
    password = getpass.getpass("Keystore password (minimum 12 characters): ")
    if len(password) < 12:
        raise SystemExit("Password too short")
    if not key.exists() and password != getpass.getpass("Repeat password: "):
        raise SystemExit("Passwords differ")
    env = os.environ.copy()
    env["SCM_LOCAL_KEY_PASSWORD"] = password
    try:
        if not key.exists():
            key.parent.mkdir(mode=0o700,parents=True,exist_ok=True)
            run(["keytool","-genkeypair","-storetype","PKCS12","-keystore",str(key),
                 "-alias",args.alias,"-keyalg","RSA","-keysize","3072","-validity","10000",
                 "-dname","CN=SCM Party,O=Sunday City Mafia","-storepass:env","SCM_LOCAL_KEY_PASSWORD",
                 "-keypass:env","SCM_LOCAL_KEY_PASSWORD"],env=env)
            if os.name != "nt":
                key.chmod(0o600)
        cert = run(["keytool","-exportcert","-keystore",str(key),"-alias",args.alias,
                    "-storepass:env","SCM_LOCAL_KEY_PASSWORD"],env=env,capture_output=True).stdout
        fingerprint = hashlib.sha256(cert).hexdigest()
        print("Public signing certificate SHA-256:",fingerprint)
        print("Keystore:",key)
        print("Back up this keystore and password separately before proceeding.")
        if input("Type SCM-Android to configure repository secrets: ").strip() != "SCM-Android":
            raise SystemExit("No secrets changed")
        values = (base64.b64encode(key.read_bytes()),password.encode(),args.alias.encode(),password.encode(),fingerprint.encode())
        for name,value in zip(SECRET_NAMES,values):
            if name in present:
                continue
            run(["gh","secret","set",name,"--repo",REPO],input=value)
        print("Signing secrets configured. Run the signed release workflow manually.")
    finally:
        env.pop("SCM_LOCAL_KEY_PASSWORD",None)

if __name__ == "__main__":
    try:
        main()
    except (OSError,subprocess.CalledProcessError) as exc:
        print("Setup stopped. Keep the original key and use --resume for a partial setup.",file=sys.stderr)
        sys.exit(1)
