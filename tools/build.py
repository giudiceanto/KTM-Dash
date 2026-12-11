#!/usr/bin/env python3
"""Build a development or Global APK using the public Android SDK."""

import argparse
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]
APP = ROOT / "app"
ORIGINAL_ID = "it.antoniogiudice.ktm690dash"
GLOBAL_ID = ORIGINAL_ID + ".stock"
ANDROID_NS = "http://schemas.android.com/apk/res/android"
A = "{" + ANDROID_NS + "}"


def run(argv):
    subprocess.run([str(x) for x in argv], check=True)


def jdk(name):
    exe = name + (".exe" if os.name == "nt" else "")
    if os.environ.get("JAVA_HOME"):
        return Path(os.environ["JAVA_HOME"]) / "bin" / exe
    found = shutil.which(exe)
    if not found:
        raise SystemExit("Install a JDK and set JAVA_HOME or put its bin directory on PATH.")
    return found


def manifest(path, app_id):
    ET.register_namespace("android", ANDROID_NS)
    tree = ET.parse(APP / "AndroidManifest.xml")
    root = tree.getroot()
    root.set("package", app_id)
    for entry in list(root):
        if entry.tag == "uses-permission" and entry.get(A + "name") in {
            "android.permission.INTERNET", "android.permission.REQUEST_INSTALL_PACKAGES",
        }:
            root.remove(entry)  # Only the official package uses the GitHub updater.
    app = root.find("application")
    app.attrib.pop(A + "usesNonSdkApi", None)
    app.set(A + "label", "KTM DashOS Dev")
    for item in app:
        name = item.get(A + "name", "")
        if name.startswith("."):
            item.set(A + "name", ORIGINAL_ID + name)
        if item.tag == "provider" and item.get(A + "authorities") == ORIGINAL_ID + ".update":
            item.set(A + "authorities", app_id + ".update")
    tree.write(path, encoding="utf-8", xml_declaration=True)


def global_manifest(path):
    ET.register_namespace("android", ANDROID_NS)
    galaxy = ET.parse(APP / "AndroidManifest.xml").getroot()
    root = ET.Element("manifest", {
        "package": GLOBAL_ID,
        A + "versionCode": galaxy.get(A + "versionCode"),
        A + "versionName": galaxy.get(A + "versionName") + "-global",
    })
    root.append(galaxy.find("uses-sdk"))
    ET.SubElement(root, "uses-feature", {A + "name": "android.hardware.bluetooth", A + "required": "false"})
    ET.SubElement(root, "uses-permission", {A + "name": "android.permission.BLUETOOTH_CONNECT"})
    for permission in ("android.permission.INTERNET", "android.permission.REQUEST_INSTALL_PACKAGES"):
        ET.SubElement(root, "uses-permission", {A + "name": permission})
    # Shortcut discovery: launchable apps and the Android Settings activity.
    queries = ET.SubElement(root, "queries")
    query = ET.SubElement(queries, "intent")
    ET.SubElement(query, "action", {A + "name": "android.intent.action.MAIN"})
    ET.SubElement(query, "category", {A + "name": "android.intent.category.LAUNCHER"})
    settings = ET.SubElement(queries, "intent")
    ET.SubElement(settings, "action", {A + "name": "android.settings.SETTINGS"})
    app = ET.SubElement(root, "application", {
        A + "allowBackup": "false", A + "label": "KTM DashOS Global",
        A + "icon": "@drawable/launcher", A + "theme": "@style/DashboardTheme",
    })
    activity = ET.SubElement(app, "activity", {
        A + "name": ORIGINAL_ID + ".MainActivity", A + "exported": "true",
        A + "launchMode": "singleTask", A + "screenOrientation": "sensorLandscape",
        A + "configChanges": "orientation|screenSize|keyboardHidden",
    })
    ET.SubElement(app, "provider", {
        A + "name": ORIGINAL_ID + ".DashUpdateFile",
        A + "authorities": GLOBAL_ID + ".update",
        A + "exported": "false", A + "grantUriPermissions": "true",
    })
    launch = ET.SubElement(activity, "intent-filter")
    ET.SubElement(launch, "action", {A + "name": "android.intent.action.MAIN"})
    ET.SubElement(launch, "category", {A + "name": "android.intent.category.LAUNCHER"})
    ET.ElementTree(root).write(path, encoding="utf-8", xml_declaration=True)
    return root.get(A + "versionName")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    default_sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    parser.add_argument("--sdk", type=Path, default=default_sdk)
    parser.add_argument("--platform", default="android-35")
    parser.add_argument("--build-tools", default="35.0.0")
    parser.add_argument("--app-id", default=ORIGINAL_ID + ".dev")
    parser.add_argument("--global", dest="global_build", action="store_true",
                        help="Build the standard Android app without Galaxy-only integrations.")
    parser.add_argument("--key-store", type=Path, help="Global release signing keystore.")
    parser.add_argument("--key-alias", default="dashos-stock")
    parser.add_argument("--key-password-env", default="DASHOS_STOCK_SIGN_PASS",
                        help="Environment variable containing the Global signing password.")
    parser.add_argument("--test-only", action="store_true", help="Run tests without signing or assembling an APK.")
    args = parser.parse_args()
    if not re.fullmatch(r"[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+", args.app_id) or args.app_id in {ORIGINAL_ID, GLOBAL_ID}:
        parser.error("--app-id needs a valid and different application ID; the release ID is reserved.")
    if args.global_build and not args.test_only:
        if not args.key_store or not args.key_store.expanduser().is_file():
            parser.error("--global requires an existing --key-store so updates retain the same signing identity.")
        if not os.environ.get(args.key_password_env):
            parser.error("Set the signing password environment variable before building Global.")
    if not args.sdk:
        parser.error("Pass --sdk or set ANDROID_HOME to the Android SDK directory.")
    sdk = args.sdk.expanduser().resolve()
    tools = sdk / "build-tools" / args.build_tools
    android = sdk / "platforms" / args.platform / "android.jar"
    exe, script = (".exe", ".bat") if os.name == "nt" else ("", "")
    aapt2, zipalign = tools / ("aapt2" + exe), tools / ("zipalign" + exe)
    d8, apksigner = tools / ("d8" + script), tools / ("apksigner" + script)
    for dependency in ([android, aapt2] if args.test_only else [android, aapt2, zipalign, d8, apksigner]):
        if not dependency.is_file():
            raise SystemExit(f"Missing SDK tool: {dependency}. See BUILDING.md.")

    with tempfile.TemporaryDirectory(prefix="dashos-build-") as tmp:
        work = Path(tmp)
        classes, generated, test_classes, dex = (work / name for name in ("classes", "gen", "tests", "dex"))
        for directory in (classes, generated, test_classes, dex):
            directory.mkdir()
        m, res, raw, aligned = (work / name for name in ("AndroidManifest.xml", "res.zip", "unsigned.apk", "aligned.apk"))
        if args.global_build:
            version = global_manifest(m)
        else:
            manifest(m, args.app_id)
        run([aapt2, "compile", "--dir", APP / "res", "-o", res])
        run([aapt2, "link", "-I", android, "--manifest", m, "--custom-package", ORIGINAL_ID,
             "--java", generated, "-o", raw, res])
        sources = sorted((APP / "src").rglob("*.java")) + sorted(generated.rglob("*.java"))
        run([jdk("javac"), "--release", "8", "-encoding", "UTF-8", "-cp", android, "-d", classes, *sources])
        tests = sorted((ROOT / "tests").glob("*Test.java"))
        if not tests:
            raise SystemExit("The checked-in test files are missing.")
        classpath = os.pathsep.join(map(str, (classes, android)))
        run([jdk("javac"), "--release", "8", "-encoding", "UTF-8", "-cp", classpath, "-d", test_classes, *tests])
        test_classpath = os.pathsep.join(map(str, (classes, test_classes, android)))
        for test in tests:
            run([jdk("java"), "-cp", test_classpath, ORIGINAL_ID + "." + test.stem])
        if args.test_only:
            return

        archive = work / "classes.jar"
        with zipfile.ZipFile(archive, "w", zipfile.ZIP_DEFLATED) as jar:
            for file in sorted(classes.rglob("*.class")):
                jar.write(file, file.relative_to(classes).as_posix())
        run([d8, "--lib", android, "--min-api", "33", "--output", dex, archive])
        with zipfile.ZipFile(raw, "a", zipfile.ZIP_DEFLATED) as apk:
            for file in sorted(dex.glob("classes*.dex")):
                apk.write(file, file.name)
        run([zipalign, "-f", "-p", "4", raw, aligned])

        out = ROOT / "build"
        out.mkdir(exist_ok=True)
        key = out / "dev-signing.p12"
        # This is an ordinary local debug key, not the platform or release key.
        if not args.global_build and not key.exists():
            run([jdk("keytool"), "-genkeypair", "-storetype", "PKCS12", "-keystore", key,
                 "-storepass", "android", "-keypass", "android", "-alias", "dashos-dev",
                 "-dname", "CN=DashOS Local Debug", "-keyalg", "RSA", "-keysize", "2048", "-validity", "10000"])
        signed = work / ("KTMDashOS-" + version + ".apk" if args.global_build else "KTM-DashOS-dev.apk")
        if args.global_build:
            key, alias, password = args.key_store.expanduser().resolve(), args.key_alias, "env:" + args.key_password_env
        else:
            alias, password = "dashos-dev", "pass:android"
        run([apksigner, "sign", "--ks", key, "--ks-key-alias", alias,
             "--ks-pass", password, "--v4-signing-enabled", "false", "--out", signed, aligned])
        run([apksigner, "verify", "--verbose", signed])
        final = out / signed.name
        shutil.copyfile(signed, final)
        print(f"{'Global' if args.global_build else 'Development'} APK: {final}")


if __name__ == "__main__":
    main()