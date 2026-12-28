"""Installs the APK on an emulator and uses it like a person: set a reminder, lock the phone, get the call, answer,
snooze, miss one, get the redial, decline, restart. emulator.py <apk> <out> <name>"""
import pathlib, re, subprocess, sys, time
apk, out, name = sys.argv[1], pathlib.Path(sys.argv[2]), sys.argv[3]
PKG = "com.appbucket.remindercall"
def adb(*a): return subprocess.run(["adb", *a], capture_output=True, text=True, errors="replace").stdout
def sh(c): return adb("shell", c)
def shot(n): (out / f"{name}-{n}.png").write_bytes(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
def finish(ok, why):
    shot("last"); (out / f"{name}-logcat.txt").write_text(adb("logcat", "-d", "-t", "60000")); (out / f"{name}-ui.xml").write_text(ui())
    print(("ALL PASSED " if ok else "FAIL ") + name + ": " + why); sys.exit(0 if ok else 1)
def log(): return adb("logcat", "-d", "-s", "ReminderCall:V")
def saw(rx, wait=60):
    end = time.time() + wait
    while time.time() < end:
        if re.search(rx, log()): print("ok saw", rx); return
        time.sleep(1)
    finish(False, f"never saw {rx}; log: {log()[-1500:]}")
def clear(): adb("logcat", "-b", "main", "-c")
def ui():
    sh("uiautomator dump /sdcard/ui.xml"); return sh("cat /sdcard/ui.xml")
def tap(label, wait=40):
    end = time.time() + wait
    while time.time() < end:
        for node in re.findall(r"<node [^>]*>", ui()):
            t = re.search(r'text="([^"]*)"', node).group(1); d = re.search(r'content-desc="([^"]*)"', node).group(1)
            if label.lower() in (t.lower(), d.lower()):
                a, b, c, e = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups())
                if c > a and e > b:
                    sh(f"input tap {(a + c) // 2} {(b + e) // 2}"); print("ok tapped", label); return
        time.sleep(1)
    finish(False, f"no button '{label}'")
def share(text): sh(f"am start -n {PKG}/.MainActivity -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT '{text}'")
def alarms(): return len(re.findall(r"RTC_WAKEUP #\d+: Alarm\{[^}]*" + PKG, sh("dumpsys alarm")))
def locked_call():
    end = time.time() + 15
    while time.time() < end:
        if re.search(r"(?:topResumedActivity|mResumedActivity|ResumedActivity)[^\n]*CallActivity", sh("dumpsys activity activities")): print("ok call screen is up"); return
        time.sleep(1)
    finish(False, "call screen did not open over the lock screen")

adb("shell", "settings", "put", "global", "hide_error_dialogs", "1")
sh("am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS"); adb("uninstall", PKG)
r = subprocess.run(["adb", "install", apk], capture_output=True, text=True); print(r.stdout, r.stderr)
if "Success" not in r.stdout: finish(False, "did not install")
sh(f"pm grant {PKG} android.permission.POST_NOTIFICATIONS"); sh(f"dumpsys deviceidle whitelist +{PKG}")
sh("locksettings set-disabled false"); clear()
sh("input keyevent KEYCODE_WAKEUP"); sh("wm dismiss-keyguard"); time.sleep(2)  # The round before ends on the lock screen.
def crashed(): return PKG in adb("logcat", "-d", "-b", "crash")
def in_front(): return re.search(r"(?:topResumedActivity|ResumedActivity)[^\n]*" + PKG, sh("dumpsys activity activities"))
GMS = "Killing .*" + PKG + ".*depends on provider com.google.android.gms"
for go in range(3):
    # Google Play services updates itself soon after a new emulator starts, and Android then closes every app using it.
    # Only that is tried again.
    print(sh(f"am start -W -n {PKG}/.MainActivity")); time.sleep(25); shot("1-setup")
    if in_front(): break
    why = adb("logcat", "-d")
    if crashed() or not re.search(GMS, why): finish(False, "closed by itself: " + adb("logcat", "-d", "-b", "crash")[-3000:])
    print("closed by the Google Play services update, opening again"); clear()
else: finish(False, "would not stay open")
tap("Done"); time.sleep(1); shot("2-home")

# 1. A real reminder rings over the lock screen, speaks, and snoozes.
share("Standup in 1 minute https://meet.google.com/abc-defg-hij"); time.sleep(3); shot("3-new")
tap("Set call"); saw(r"plan Standup \d+s", 10); time.sleep(1); shot("4-list")
if alarms() != 1: finish(False, f"{alarms()} alarms set, expected 1")
sh("input keyevent 26"); saw("ringing Standup", 150); locked_call(); time.sleep(2); shot("5-ringing")
if "mWakefulness=Awake" not in sh("dumpsys power"): finish(False, "the screen stayed off")
tap("Answer"); saw("answered Standup", 10); print("ok voice:", re.findall(r"say .*|no voice.*", log())); saw(r"say Hello\. This is your reminder call\. Standup, at .* That's now|no voice", 20); time.sleep(3); shot("6-talking")
tap("Snooze 10 min"); saw(r"plan Standup (59\d|600)s", 10)
if alarms() != 1: finish(False, "snooze did not set an alarm")
# 2. Tapped away: nobody answers, so it calls again 2 minutes later. Then decline.
sh("input keyevent 82"); time.sleep(1); clear(); share("Take medicine in 1 minute"); tap("Set call"); saw("plan Take medicine", 10); sh("input keyevent 3")
saw("ringing Take medicine", 150); time.sleep(2); shot("7-banner")
saw("missed Take medicine", 70); saw(r"plan Take medicine 1[12]\ds", 5); clear(); sh("cmd statusbar expand-notifications"); time.sleep(2); shot("8-missed"); sh("cmd statusbar collapse")
sh("input keyevent 26"); saw("ringing Take medicine", 150); locked_call(); tap("Decline"); saw("ended Declined", 10)
if sh(f"dumpsys activity services {PKG}").count("CallService") and "isForeground=true" in sh(f"dumpsys activity services {PKG}"): finish(False, "still ringing after decline")
# 3. Alarms come back after a restart.
adb("root"); time.sleep(4); adb("wait-for-device"); sh(f"am force-stop {PKG}")
if alarms() != 0: finish(False, "force stop kept alarms?")
sh(f"am broadcast -a android.intent.action.BOOT_COMPLETED -f 32 -n {PKG}/.BootReceiver"); time.sleep(4)
if alarms() != 1: finish(False, f"after a restart {alarms()} alarms, expected the snoozed one")
print("ok alarm restored after a restart")
if crashed(): finish(False, "crash: " + adb("logcat", "-d", "-b", "crash")[-3000:])
print("spoken:", re.findall(r"say .*|no voice.*", log())[-3:])
finish(True, "set, rang over the lock screen, answered, snoozed, missed, redialled, declined, restored")
