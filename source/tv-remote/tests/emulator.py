"""Installs the real APK on an emulator, lets it find a pretend TV on the network, pairs and presses keys."""
import pathlib, re, subprocess, sys, time
apk, out = sys.argv[1], pathlib.Path(sys.argv[2]); out.mkdir(exist_ok=True, parents=True)
PKG = "com.appbucket.tvremote"
LG = len(sys.argv) > 3
tvlog = out / ("pretend-lg.log" if LG else "pretend-tv.log")
def adb(*a, **k): return subprocess.run(["adb", *a], capture_output=True, text=True, **k).stdout
def shot(n): (out / f"{'lg-' if LG else ''}{n}.png").write_bytes(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
def finish(ok, why):
    shot("last"); (out / ("lg-logcat.txt" if LG else "logcat.txt")).write_text(adb("logcat", "-d", "-t", "4000"))
    print(("ALL PASSED " if ok else "FAIL ") + why); sys.exit(0 if ok else 1)
def nodes():
    adb("shell", "uiautomator", "dump", "/sdcard/u.xml"); x = adb("shell", "cat", "/sdcard/u.xml"); r = []
    for m in re.finditer(r"<node [^>]*>", x):
        g = lambda k: (re.search(rf' {k}="([^"]*)"', m[0]) or [0, ""])[1]
        b = list(map(int, re.findall(r"\d+", g("bounds"))))
        if len(b) == 4 and b[2] > b[0] and b[3] > b[1]: r.append((g("text") or g("content-desc"), b, g("class")))
    return r
def find(text, wait=60, exact=True):
    end = time.time() + wait
    while time.time() < end:
        n = nodes(); c = [b for t, b, k in n if (t == text if exact else text in t)]
        if c: return c
        # A slow emulator's own launcher can freeze and cover the app with a dialog.
        if any("isn't responding" in t and PKG not in t and "TV Remote" not in t for t, _, _ in n): [tap(b) for t, b, _ in n if t == "Wait"]
        time.sleep(1)
    finish(False, f"'{text}' never appeared; screen: {[t for t, _, _ in nodes() if t]}")
def tap(b): adb("shell", "input", "tap", str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2))
def saw(s, wait=25):
    end = time.time() + wait
    while time.time() < end:
        if s in tvlog.read_text(): print("ok TV got:", s); return
        time.sleep(.3)
    finish(False, f"TV never got '{s}'; it saw: {tvlog.read_text()[-600:]}")
print(adb("install", "-r", "-g", apk)); adb("shell", "pm", "clear", PKG); adb("shell", "pm", "grant", PKG, "android.permission.RECORD_AUDIO"); adb("logcat", "-c"); adb("shell", "am", "start", "-W", "-n", PKG + "/.MainActivity")
find("Connect your TV"); shot("1-search")
if LG:
    tap(find("LG OLED55C1", 60, exact=False)[-1]); print("ok found the LG TV by searching the network")
    find("Allow this phone on your TV"); shot("2-prompt"); saw("ASKING PROMPT"); saw("POINTER open"); print("ok paired and connected")
    find("YouTube", exact=False); time.sleep(3); shot("3-remote"); n = nodes(); B = {t: b for t, b, _ in n}
    for label, want in [("OK", "name:ENTER"), ("Volume up", "name:VOLUMEUP"), ("Exit", "name:EXIT")]: tap(B[label]); saw(want)
    adb("shell", "input", "keyevent", "25"); saw("name:VOLUMEDOWN")
    tap(B["Switch between arrows and touchpad"]); time.sleep(1); b = B["OK"]; x, y = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
    adb("shell", "input", "swipe", str(x), str(y), str(x + 200), str(y - 60), "400"); saw("type:move"); tap(b); saw("type:click"); shot("4-pointer")
    tap(find("Apps")[-1]); time.sleep(2); shot("5-apps"); tap(find("Netflix")[-1]); saw('launch {"id": "netflix"}')
    find("The TV is waiting for text.", exact=False); print("ok text box opens when the TV asks for text")
    adb("shell", "am", "force-stop", PKG); before = tvlog.read_text().count("POINTER open"); adb("shell", "am", "start", "-W", "-n", PKG + "/.MainActivity"); t = time.time()
    while tvlog.read_text().count("POINTER open") == before:
        if time.time() - t > 30: finish(False, "did not reconnect after a restart")
        time.sleep(.3)
    if tvlog.read_text().count("ASKING") != 1: finish(False, "asked for permission again")
    print("ok reconnects by itself after a restart"); find("YouTube", exact=False); tap(find("Power")[-1]); saw("DO system/turnOff"); find("TV is off", exact=False)
    if "FATAL EXCEPTION" in adb("logcat", "-d"): finish(False, "the app crashed")
    finish(True, "LG on the emulator")
tap(find("Living Room", 60, exact=False)[-1]); print("ok found the TV by searching the network")
find("Type the code on your TV", exact=False); time.sleep(1)
code = re.findall(r"CODE (\w{6})", tvlog.read_text())[-1]; shot("2-code")
keys = {t: b for t, b, k in nodes() if len(t) == 1 and "Button" in k}
for c in code: tap(keys[c]); time.sleep(.4)
find("Netflix", exact=False); saw("pong 41"); print("ok paired and connected"); tap(find("Remote")[-1]); time.sleep(3); shot("3-remote")
n = nodes(); B = {t: b for t, b, _ in n}
for label, k in [("OK", 23), ("Up", 19), ("Volume up", 24), ("Play or pause", 85)]:
    if label not in B: finish(False, f"no {label} key; screen: {list(B)}")
    b = B[label]
    if label == "Up": b = [b[0], b[1], b[2], b[1] + (b[3] - b[1]) // 6]
    tap(b); saw(f"key {k}/3")
adb("shell", "input", "keyevent", "25"); saw("key 25/3")
m = next(b for t, b, _ in n if "Hold to talk" in t); x, y = (m[0] + m[2]) // 2, (m[1] + m[3]) // 2
adb("shell", "input", "swipe", str(x), str(y), str(x), str(y), "3000"); saw("key 84/3"); saw("voice 99"); saw("sound 99/8192"); saw("voice-end 99")
tap(find("Apps")[-1]); tap(find("YouTube")[-1]); saw("link https://www.youtube.com"); shot("4-apps")
adb("shell", "am", "force-stop", PKG); before = tvlog.read_text().count("pong 41")
adb("shell", "am", "start", "-W", "-n", PKG + "/.MainActivity"); t = time.time()
while tvlog.read_text().count("pong 41") == before:
    if time.time() - t > 30: finish(False, "did not reconnect after a restart")
    time.sleep(.3)
print("ok reconnects by itself after a restart, no new code needed"); find("Netflix", exact=False); shot("5-restarted")
if "FATAL EXCEPTION" in adb("logcat", "-d"): finish(False, "the app crashed")
finish(True, "on the emulator")
