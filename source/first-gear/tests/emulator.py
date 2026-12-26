"""Installs the APK on an emulator and plays it: opens lesson 1, holds the accelerator, turns, goes back. emulator.py <apk> <out> <name>"""
import pathlib, re, subprocess, sys, time
apk, out, name = sys.argv[1], pathlib.Path(sys.argv[2]), sys.argv[3]
PKG = "com.appbucket.firstgear"
def adb(*a): return subprocess.run(["adb", *a], capture_output=True, text=True).stdout
def shot(n): (out / f"{name}-{n}.png").write_bytes(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
def finish(ok, why):
    shot("last"); (out / f"{name}-logcat.txt").write_text(adb("logcat", "-d", "-t", "4000")); print(("ALL PASSED " if ok else "FAIL ") + name + ": " + why); sys.exit(0 if ok else 1)
def log(): return adb("logcat", "-d", "-s", "FirstGear:I")
def saw(rx, wait=90):
    end = time.time() + wait
    while time.time() < end:
        m = re.findall(rx, log())
        if m: return m[-1]
        time.sleep(1)
    finish(False, f"never saw {rx}; log: {log()[-800:]}")
def at(key):
    x, y = map(int, saw(rf"{key}@(\d+),(\d+)")); ox, oy = map(int, saw(r"offset (\d+),(\d+)")); return x + ox, y + oy
adb("shell", "settings", "put", "global", "hide_error_dialogs", "1")  # the emulator's own launcher sometimes freezes
adb("shell", "am", "broadcast", "-a", "android.intent.action.CLOSE_SYSTEM_DIALOGS")
adb("shell", "settings", "put", "secure", "immersive_mode_confirmations", "confirmed")
adb("uninstall", PKG)
r = subprocess.run(["adb", "install", apk], capture_output=True, text=True); print(r.stdout, r.stderr)
if "Success" not in r.stdout: finish(False, "did not install")
adb("logcat", "-c"); adb("shell", "am", "start", "-W", "-n", PKG + "/.MainActivity")
saw("screen menu"); time.sleep(6)
shot("1-menu")
def tap(k): x, y = at(k); print("tap", k, x, y); adb("shell", "input", "tap", str(x), str(y))
tap("lesson1"); saw("screen brief"); time.sleep(4); shot("2-lesson"); tap("start"); saw("screen drive"); time.sleep(4)
x, y = map(str, at("accel")); adb("shell", "input", "swipe", x, y, x, y, "6000"); shot("3-drive")
adb("shell", "input", "keyevent", "4"); v = float(saw(r"left drive top=([\d.]+)"))
if v < 3: finish(False, f"the car hardly moved: top speed {v} km/h")
print("ok car reached", v, "km/h"); time.sleep(3); shot("4-back")
if "FATAL EXCEPTION" in adb("logcat", "-d") or "page error" in log(): finish(False, "error in the log")
finish(True, "installs, opens and drives")
