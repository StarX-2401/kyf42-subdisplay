import hashlib
import os
import subprocess
import sys
import time

SERIAL = os.environ.get("ANDROID_SERIAL")
ADB = ["adb"] + (["-s", SERIAL] if SERIAL else [])


def capture():
    subprocess.run(ADB + ["logcat", "-c"], capture_output=True)
    subprocess.run(ADB + ["shell", "dumpsys subdisplay --dumplog"], capture_output=True)
    time.sleep(0.6)
    out = subprocess.run(ADB + ["logcat", "-d", "-s", "SubDisplay-JNI"],
                         capture_output=True, text=True, errors="replace").stdout
    lines = []
    for line in out.splitlines():
        if "nativeDumpToLog:" in line:
            lines.append(line.split("nativeDumpToLog:", 1)[1].strip())
    return lines


a = capture()
b = capture()
print("lines", len(a), len(b))
for i in range(min(6, len(a), len(b))):
    ha = hashlib.sha256(a[i].encode()).hexdigest()[:12]
    hb = hashlib.sha256(b[i].encode()).hexdigest()[:12]
    print(i, ha, hb, "SAME" if ha == hb else "DIFF")
