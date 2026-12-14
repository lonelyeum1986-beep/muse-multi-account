#!/usr/bin/env python3
"""Manual Android build (no Gradle): aapt2 + kotlinc + d8 + zipalign + apksigner.

Usage: build_manual.py
Assumes: SDK at ~/workspace/android-sdk, project at ~/workspace/muse-multi-account,
libs/ populated by tools/resolve_deps.py, kotlinc at ~/workspace/android-sdk/kotlin/kotlinc.
"""
import glob
import os
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile

HOME = os.path.expanduser("~")
APP = os.path.join(HOME, "workspace", "muse-multi-account")
SDK = os.path.join(HOME, "workspace", "android-sdk")
AAPT2 = os.path.join(SDK, "build-tools", "34.0.0", "aapt2")
D8 = os.path.join(SDK, "build-tools", "34.0.0", "d8")
ZIPALIGN = os.path.join(SDK, "build-tools", "34.0.0", "zipalign")
APKSIGNER = os.path.join(SDK, "build-tools", "34.0.0", "apksigner")
ANDROID_JAR = os.path.join(SDK, "platforms", "android-34", "android.jar")
KOTLINC = os.path.join(SDK, "kotlin", "kotlinc", "bin", "kotlinc")
KOTLIN_STDLIB = os.path.join(SDK, "kotlin", "kotlinc", "lib", "kotlin-stdlib.jar")

BUILD = os.path.join(APP, "build", "manual")
AAR_DIR = os.path.join(BUILD, "aar")
COMPILED = os.path.join(BUILD, "compiled")
GEN = os.path.join(BUILD, "gen")
CLASSES = os.path.join(BUILD, "classes")
DEX = os.path.join(BUILD, "dex")
SRC = os.path.join(APP, "app", "src", "main")
KEYSTORE = os.path.join(BUILD, "debug.keystore")


def run(cmd, **kw):
    print("+", " ".join(str(c) for c in cmd))
    r = subprocess.run(cmd, **kw)
    if r.returncode != 0:
        raise SystemExit(f"FAILED ({r.returncode}): {' '.join(str(c) for c in cmd)}")
    return r


def manifest_package(path):
    tree = ET.parse(path)
    return tree.getroot().get("package")


def main():
    for d in (AAR_DIR, COMPILED, GEN, CLASSES, DEX):
        os.makedirs(d, exist_ok=True)

    # 1. Unpack AARs; collect package names + classes.jars.
    lib_packages = []
    lib_jars = []
    flat_zips = []
    for aar in sorted(glob.glob(os.path.join(APP, "libs", "*.aar"))):
        name = os.path.basename(aar)[:-4]
        out = os.path.join(AAR_DIR, name)
        if not os.path.exists(os.path.join(out, "classes.jar")):
            with zipfile.ZipFile(aar) as z:
                z.extractall(out)
        pkg = manifest_package(os.path.join(out, "AndroidManifest.xml"))
        lib_packages.append(pkg)
        lib_jars.append(os.path.join(out, "classes.jar"))
        res = os.path.join(out, "res")
        if os.path.isdir(res) and os.listdir(res):
            flat = os.path.join(COMPILED, name + ".zip")
            if not os.path.exists(flat):
                run([AAPT2, "compile", "--dir", res, "-o", flat])
            flat_zips.append(flat)
    print(f"libraries: {len(lib_packages)} packages, {len(flat_zips)} with resources")

    # Extra jars (non-AAR) for compile + dex, except the kotlin-stdlib family
    # (kotlinc's bundled 1.9.24 stdlib is used instead).
    extra_jars = []
    for jar in sorted(glob.glob(os.path.join(APP, "libs", "*.jar"))):
        base = os.path.basename(jar)
        if "kotlin-stdlib" in base:
            continue
        extra_jars.append(jar)
    print(f"extra jars: {len(extra_jars)}")

    # 2. Compile the app's own resources.
    app_flat = os.path.join(COMPILED, "app.zip")
    run([AAPT2, "compile", "--dir", os.path.join(SRC, "res"), "-o", app_flat])

    # 3. Link: produces the APK skeleton + R.java for every package.
    unsigned_apk = os.path.join(BUILD, "app-unsigned.apk")
    link = [AAPT2, "link", "-o", unsigned_apk,
            "-I", ANDROID_JAR,
            "--manifest", os.path.join(SRC, "AndroidManifest.xml"),
            "--java", GEN,
            "--min-sdk-version", "28",
            "--target-sdk-version", "34",
            "--version-code", os.environ.get("VERSION_CODE", "7"),
            "--version-name", os.environ.get("VERSION_NAME", "2.5"),
            "--auto-add-overlay",
            "-R", app_flat]
    for f in flat_zips:
        link += ["-R", f]
    for pkg in lib_packages:
        link += ["--extra-packages", pkg]
    run(link)

    # 4. Compile generated R.java.
    r_java = glob.glob(os.path.join(GEN, "**", "R.java"), recursive=True)
    print(f"R.java files: {len(r_java)}")
    cp = ":".join([ANDROID_JAR] + lib_jars + extra_jars)
    run(["javac", "-cp", cp, "-d", CLASSES] + r_java)

    # 5. Compile Kotlin sources (R classes on the classpath).
    kt_files = glob.glob(os.path.join(SRC, "java", "**", "*.kt"), recursive=True)
    run([KOTLINC, "-jvm-target", "17", "-cp", cp + ":" + CLASSES,
         "-d", CLASSES] + kt_files)

    # 6. Dex everything (program classes + libraries + bundled stdlib).
    # R8 8.2.2-dev NPEs on MethodParameters attributes with unnamed
    # parameters (appcompat); strip them first (idempotent).
    run(["python3", os.path.join(APP, "tools", "strip_methodparams.py"),
         CLASSES] + lib_jars + extra_jars)
    # This d8 build rejects a bare directory of .class files as program
    # input, so jar the program classes first.
    program_jar = os.path.join(BUILD, "program.jar")
    if os.path.exists(program_jar):
        os.remove(program_jar)
    run(["jar", "cf", program_jar, "-C", CLASSES, "."])
    dex_inputs = [program_jar] + lib_jars + extra_jars + [KOTLIN_STDLIB]
    run([D8, "--lib", ANDROID_JAR, "--min-api", "28", "--release",
         "--output", DEX] + dex_inputs)

    # 7. Add dex files to the APK.
    dex_files = sorted(glob.glob(os.path.join(DEX, "classes*.dex")))
    print(f"dex files: {[os.path.basename(f) for f in dex_files]}")
    with zipfile.ZipFile(unsigned_apk, "a", zipfile.ZIP_DEFLATED) as z:
        for dex in dex_files:
            z.write(dex, os.path.basename(dex))

    # 8. Align + sign with a debug keystore.
    aligned_apk = os.path.join(BUILD, "app-aligned.apk")
    out_apk = os.environ.get("APK_OUT", os.path.join(APP, "app-debug.apk"))
    run([ZIPALIGN, "-f", "4", unsigned_apk, aligned_apk])
    if not os.path.exists(KEYSTORE):
        run(["keytool", "-genkeypair", "-keystore", KEYSTORE,
             "-alias", "androiddebugkey", "-storepass", "android",
             "-keypass", "android", "-keyalg", "RSA", "-keysize", "2048",
             "-validity", "10000",
             "-dname", "CN=Android Debug,O=Android,C=US"])
    run([APKSIGNER, "sign", "--ks", KEYSTORE, "--ks-key-alias", "androiddebugkey",
         "--ks-pass", "pass:android", "--key-pass", "pass:android",
         "--out", out_apk, aligned_apk])
    run([APKSIGNER, "verify", "--verbose", out_apk])
    print("APK:", out_apk)


if __name__ == "__main__":
    main()
