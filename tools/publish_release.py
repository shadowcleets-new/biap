#!/usr/bin/env python3
"""Publish a new app version to everyone who installed it from the download link.

1. Raise versionCode (and versionName) in app/build.gradle.kts.
2. python tools/publish_release.py            builds, checks and uploads it as a trial
                                              (a GitHub pre-release; nobody is offered it)
3. Install that file on a test phone and try it.
4. python tools/publish_release.py --go-live  makes it the invite link's download and tells
                                              every installed app to update

Needs: gh (signed in), gcloud (signed in as the project owner), release signing in
local.properties. No key or token is written anywhere.
"""
import argparse
import datetime
import glob
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import urllib.error
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PROJECT = "biap-67a71"
REPO = "shadowcleets-new/biap"
DOC = f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents/releases/android"
# SHA-256 of the release certificate. A file signed with anything else cannot update anyone.
CERT = "503066619c1d8597e03417a05f0965e6d7a816684b2a8bf2a20dd7734d92d3a4"


def run(*args, capture=False):
    exe = shutil.which(args[0]) or args[0]
    done = subprocess.run([exe, *args[1:]], cwd=ROOT, check=True, text=True, capture_output=capture)
    return done.stdout if capture else ""


def version():
    text = open(os.path.join(ROOT, "app", "build.gradle.kts"), encoding="utf-8").read()
    return int(re.search(r"versionCode = (\d+)", text).group(1)), re.search(r'versionName = "([^"]+)"', text).group(1)


def build_tool(name):
    sdk = os.environ.get("ANDROID_HOME") or os.path.join(os.environ["LOCALAPPDATA"], "Android", "Sdk")
    found = sorted(glob.glob(os.path.join(sdk, "build-tools", "*", name)))
    if not found:
        sys.exit(f"{name} not found under {sdk}")
    return found[-1]


def verify(apk, code):
    """The file is this version and signed with the release key."""
    badging = run(build_tool("aapt2.exe"), "dump", "badging", apk, capture=True)
    if f"versionCode='{code}'" not in badging:
        sys.exit(f"{apk} is not versionCode {code}. Refusing to publish it.")
    certs = run(build_tool("apksigner.bat"), "verify", "--print-certs", apk, capture=True)
    if CERT not in certs.lower().replace(":", ""):
        sys.exit(f"{apk} is not signed with the release key. Refusing to publish it.")


def token():
    return run("gcloud", "auth", "print-access-token", capture=True).strip()


def firestore(method, body=None, auth=None):
    request = urllib.request.Request(DOC, method=method, data=json.dumps(body).encode() if body else None)
    request.add_header("Authorization", f"Bearer {auth}")
    request.add_header("x-goog-user-project", PROJECT)
    request.add_header("Content-Type", "application/json")
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            return json.load(response)
    except urllib.error.HTTPError as error:
        if error.code == 404 and method == "GET":
            return None
        sys.exit(f"Firestore {method} failed: {error.code} {error.read().decode()[:300]}")


def published_code(auth):
    doc = firestore("GET", auth=auth)
    return int(doc["fields"]["versionCode"]["integerValue"]) if doc else 0


def release_state(name):
    """None, or whether the GitHub release for this version is still only a trial."""
    done = subprocess.run([shutil.which("gh") or "gh", "release", "view", f"v{name}", "--repo", REPO, "--json", "isPrerelease"],
                          cwd=ROOT, text=True, capture_output=True)
    if done.returncode == 0:
        return json.loads(done.stdout)["isPrerelease"]
    if "release not found" not in done.stderr:
        sys.exit(f"Could not ask GitHub about v{name}: {done.stderr.strip()}")
    return None


def trial(code, name):
    if code <= published_code(token()):
        sys.exit(f"versionCode {code} is not newer than what people already have. Raise it first.")
    state = release_state(name)
    if state is False:
        sys.exit(f"v{name} is already released. Raise versionName as well as versionCode.")
    gradle = os.path.join(ROOT, "gradlew.bat" if os.name == "nt" else "gradlew")
    run(gradle, ":app:testDebugUnitTest", ":app:assembleRelease")
    with tempfile.TemporaryDirectory() as tmp:
        apk = os.path.join(tmp, "BIAP.apk")
        shutil.copy(os.path.join(ROOT, "app", "build", "outputs", "apk", "release", "app-release.apk"), apk)
        verify(apk, code)
        if state:  # an earlier trial of this version: replace its file
            run("gh", "release", "upload", f"v{name}", apk, "--repo", REPO, "--clobber")
        else:
            run("gh", "release", "create", f"v{name}", apk, "--repo", REPO, "--prerelease",
                "--title", f"BIAP {name}", "--notes", f"BIAP {name} (build {code}).")
        print(f"\nTrial uploaded: https://github.com/{REPO}/releases/download/v{name}/BIAP.apk"
              f"\nTry it on a test phone, then run: python tools/publish_release.py --go-live")


def go_live(code, name):
    auth = token()
    if code <= published_code(auth):
        sys.exit(f"versionCode {code} is already live (or older than what is).")
    with tempfile.TemporaryDirectory() as tmp:
        # The file people will actually get, not whatever is in the build folder now.
        run("gh", "release", "download", f"v{name}", "--repo", REPO, "--pattern", "BIAP.apk", "--dir", tmp)
        apk = os.path.join(tmp, "BIAP.apk")
        verify(apk, code)
        with open(apk, "rb") as f:
            data = f.read()
    run("gh", "release", "edit", f"v{name}", "--repo", REPO, "--prerelease=false", "--latest")
    fields = {
        "versionCode": {"integerValue": str(code)},
        "versionName": {"stringValue": name},
        "url": {"stringValue": f"https://github.com/{REPO}/releases/download/v{name}/BIAP.apk"},
        "sizeBytes": {"integerValue": str(len(data))},
        "sha256": {"stringValue": hashlib.sha256(data).hexdigest()},
        "publishedAt": {"timestampValue": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")},
    }
    firestore("PATCH", {"fields": fields}, auth)
    print(f"Live: version {name} ({code}). Installed apps will pick it up within a few hours.")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--go-live", action="store_true", help="release the tried file to everyone")
    args = parser.parse_args()
    code, name = version()
    go_live(code, name) if args.go_live else trial(code, name)


if __name__ == "__main__":
    main()
