#!/usr/bin/env python3
"""Bisect d8 inputs to find the jar that triggers the R8 NPE."""
import glob
import os
import shutil
import subprocess
import sys

HOME = os.path.expanduser("~")
APP = os.path.join(HOME, "workspace", "muse-multi-account")
D8 = os.path.join(HOME, "workspace", "android-sdk", "build-tools", "34.0.0", "d8")
AJ = os.path.join(HOME, "workspace", "android-sdk", "platforms", "android-34", "android.jar")
STDLIB = os.path.join(HOME, "workspace", "android-sdk", "kotlin", "kotlinc", "lib", "kotlin-stdlib.jar")
BASE = [os.path.join(APP, "build", "manual", "program.jar"), STDLIB]

libs = sorted(glob.glob(os.path.join(APP, "build", "manual", "aar", "*", "classes.jar")))
libs += [j for j in sorted(glob.glob(os.path.join(APP, "libs", "*.jar")))
         if "kotlin-stdlib" not in os.path.basename(j)]
print(f"{len(libs)} library jars to bisect", flush=True)

_run = [0]


def fails(jars):
    _run[0] += 1
    out = f"/tmp/d8bisect{_run[0]}"
    shutil.rmtree(out, ignore_errors=True)
    os.makedirs(out)
    cmd = [D8, "--lib", AJ, "--min-api", "28", "--output", out] + BASE + jars
    r = subprocess.run(cmd, capture_output=True, text=True)
    bad = r.returncode != 0
    print(f"run {_run[0]}: {len(jars)} jars -> {'FAIL' if bad else 'ok'}", flush=True)
    return bad


# Confirm the full set fails (sanity), then bisect.
assert fails(libs), "full set unexpectedly passed"
bad = libs
while len(bad) > 1:
    mid = len(bad) // 2
    if fails(bad[:mid]):
        bad = bad[:mid]
    else:
        bad = bad[mid:]
print("CULPRIT:", bad[0] if bad else "none")
