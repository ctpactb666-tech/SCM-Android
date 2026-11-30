#!/usr/bin/env python3
"""Build locally; never publish or upload anything. Python 3.9+."""
import argparse
import hashlib
import getpass
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
PACKAGE = 'com.scm.party'
GRADLE_VERSION = '8.9'
BUILD_TOOLS = '35.0.0'
RELEASE_VARS = ('SCM_RELEASE_KEYSTORE', 'SCM_RELEASE_STORE_PASSWORD',
                'SCM_RELEASE_KEY_ALIAS', 'SCM_RELEASE_KEY_PASSWORD', 'SCM_APK_SIGNER_SHA256')

class BuildError(Exception):
    pass

def run(args, env, capture=False):
    result = subprocess.run([str(x) for x in args], cwd=ROOT, env=env,
                            text=True, encoding='utf-8', errors='replace',
                            stdout=subprocess.PIPE if capture else None,
                            stderr=subprocess.STDOUT if capture else None)
    if result.returncode:
        raise BuildError(f'{Path(args[0]).name}: exit {result.returncode}')
    return result.stdout or ''

def fingerprint(value):
    value = value.replace(':', '').strip().lower()
    if not re.fullmatch(r'[0-9a-f]{64}', value):
        raise BuildError('SCM_APK_SIGNER_SHA256: expected 64 hexadecimal characters')
    return value

def version_info():
    source = (ROOT / 'app/build.gradle.kts').read_text(encoding='utf-8')
    code = re.search(r'^\s*versionCode\s*=\s*(\d+)\s*$', source, re.M)
    name = re.search(r'^\s*versionName\s*=\s*"([^"]+)"\s*$', source, re.M)
    if not code or not name:
        raise BuildError('Cannot identify version from app/build.gradle.kts')
    return int(code.group(1)), name.group(1)

def verify_output(badging, certs, code, version, release=False, expected=None):
    package_line = re.search(r'^package: (.*)$', badging, re.M)
    if not package_line:
        raise BuildError('APK package metadata missing')
    fields = dict(re.findall(r"(\w+)='([^']*)'", package_line.group(1)))
    if (fields.get('name'), fields.get('versionCode'), fields.get('versionName')) != (PACKAGE, str(code), version):
        raise BuildError('APK package or version mismatch')
    debug = bool(re.search(r'^application-debuggable\s*$', badging, re.M))
    if release and debug:
        raise BuildError('Debuggable APK cannot be released')
    if not release and not debug:
        raise BuildError('Expected debug APK')
    signers = re.findall(r'^Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]{64})\s*$', certs, re.M)
    if len(signers) != 1:
        raise BuildError('APK must have exactly one verified signer')
    signer = signers[0].lower()
    if release and signer != fingerprint(expected or ''):
        raise BuildError('APK signer does not match the configured production certificate')
    return {'package': PACKAGE, 'version_code': code, 'version_name': version,
            'debuggable': debug, 'signer_sha256': signer}

def sdk_path(env):
    paths = [env.get('ANDROID_HOME'), env.get('ANDROID_SDK_ROOT')]
    configured = [Path(p).expanduser().resolve() for p in paths if p]
    if len(set(configured)) > 1:
        raise BuildError('ANDROID_HOME and ANDROID_SDK_ROOT disagree')
    if configured:
        return configured[0]
    if os.name == 'nt' and env.get('LOCALAPPDATA'):
        return Path(env['LOCALAPPDATA']) / 'Android/Sdk'
    return Path.home() / ('Library/Android/sdk' if sys.platform == 'darwin' else 'Android/Sdk')

def preflight(env, mode):
    sdk = sdk_path(env).resolve()
    env['ANDROID_HOME'] = env['ANDROID_SDK_ROOT'] = str(sdk)
    suffix = '.exe' if os.name == 'nt' else ''
    tools = sdk / 'build-tools' / BUILD_TOOLS
    aapt = tools / ('aapt' + suffix)
    signer = tools / ('apksigner.bat' if os.name == 'nt' else 'apksigner')
    java = (Path(env['JAVA_HOME']) / 'bin' / ('java' + suffix)) if env.get('JAVA_HOME') else shutil.which('java')
    gradle = shutil.which('gradle.bat' if os.name == 'nt' else 'gradle')
    missing = []
    if not java or not Path(java).is_file(): missing.append('JDK 17 or 21 (JAVA_HOME)')
    if not gradle: missing.append('Gradle 8.9 on PATH')
    for p in (sdk / 'platforms/android-35/android.jar', aapt, signer):
        if not p.is_file(): missing.append(str(p))
    if missing:
        raise BuildError('Missing prerequisites:\n  ' + '\n  '.join(missing))
    java_version = run([java, '-version'], env, True)
    if not re.search(r'version "(?:17|21)(?:[.\"]|$)', java_version):
        raise BuildError('Use JDK 17 or 21')
    if not re.search(r'^Gradle 8\.9\s*$', run([gradle, '--version'], env, True), re.M):
        raise BuildError('Use exactly Gradle ' + GRADLE_VERSION)
    local = ROOT / 'local.properties'
    if local.exists():
        # AGP prioritises local.properties; avoid silently using a different SDK.
        raise BuildError('Move local.properties aside for this CLI; SDK is selected from ANDROID_HOME')
    if mode == 'release':
        if sys.stdin.isatty():
            for key in ('SCM_RELEASE_STORE_PASSWORD', 'SCM_RELEASE_KEY_PASSWORD'):
                if not env.get(key): env[key] = getpass.getpass(key + ': ')
        missing = [v for v in RELEASE_VARS if not env.get(v)]
        if missing: raise BuildError('Missing release configuration: ' + ', '.join(missing))
        key = Path(env['SCM_RELEASE_KEYSTORE']).expanduser()
        if not key.is_absolute() or not key.is_file():
            raise BuildError('SCM_RELEASE_KEYSTORE must be an existing absolute path')
        if ROOT.parent == key.resolve() or ROOT.parent in key.resolve().parents:
            raise BuildError('Keep the release key outside the Android source tree')
        env['SCM_RELEASE_KEYSTORE'] = str(key.resolve())
        fingerprint(env['SCM_APK_SIGNER_SHA256'])
    elif mode == 'debug':
        for key in RELEASE_VARS: env.pop(key, None)
    if not (ROOT / 'app/google-services.json').is_file():
        print('WARNING: google-services.json absent; Firebase push will not be configured.')
    print('Preflight OK: JDK, Gradle 8.9, Android API 35, Build Tools 35.0.0')
    return gradle, aapt, signer

def digest(path):
    h = hashlib.sha256()
    with path.open('rb') as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b''): h.update(chunk)
    return h.hexdigest()

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('mode', choices=('check', 'debug', 'release'))
    args = parser.parse_args()
    env = os.environ.copy()
    try:
        gradle, aapt, signer = preflight(env, args.mode)
        if args.mode == 'check': return 0
        release = args.mode == 'release'
        code, version = version_info()
        name = f'SCM-Party-{version}-{args.mode}'
        dest = ROOT / 'dist' / (name + '.apk')
        metadata = dest.with_suffix('.json')
        built = ROOT / 'app/build/outputs/apk' / args.mode / f'app-{args.mode}.apk'
        dest.parent.mkdir(exist_ok=True)
        for path in (built, dest, metadata): path.unlink(missing_ok=True)
        run([gradle, '--no-daemon', ':app:assemble' + args.mode.capitalize()], env)
        if not built.is_file(): raise BuildError('Expected APK not produced')
        certs = run([signer, 'verify', '--min-sdk-version', '26', '--print-certs', built], env, True)
        badging = run([aapt, 'dump', 'badging', built], env, True)
        info = verify_output(badging, certs, code, version, release, env.get('SCM_APK_SIGNER_SHA256'))
        info.update(sha256=digest(built), size=built.stat().st_size, file=dest.name)
        shutil.copyfile(built, dest)
        if digest(dest) != info['sha256']:
            dest.unlink(missing_ok=True)
            raise BuildError('APK copy failed integrity verification')
        metadata.write_text(json.dumps(info, indent=2) + '\n', encoding='utf-8')
        print('Verified APK:', dest)
        print('Metadata:', metadata)
        print('No automatic publication. Device testing remains required.')
        return 0
    except (BuildError, OSError) as e:
        print('BUILD BLOCKED:', e, file=sys.stderr)
        return 1

if __name__ == '__main__':
    sys.exit(main())
