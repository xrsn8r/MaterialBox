#!/usr/bin/env python3
"""Installs the minified app on a running emulator, fills it from a badly behaved addon (messy-addon.py), walks through it, and then
lets Android's "monkey" tap and swipe at random on the phone and TV versions. Stops with the crash if there is one."""
import importlib.util, os, re, subprocess, sys, threading, time, xml.etree.ElementTree as E

APP = "app.materialbox"
os.makedirs("shots", exist_ok=True)
spec = importlib.util.spec_from_file_location("messy", os.path.join(os.path.dirname(os.path.abspath(__file__)), "messy-addon.py"))
messy = importlib.util.module_from_spec(spec); spec.loader.exec_module(messy)
threading.Thread(target=messy.serve().serve_forever, daemon=True).start()

def adb(*a, check=False, wait=300):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=wait)
    if check and r.returncode: sys.exit(f"adb {' '.join(a)}: {r.stderr.decode()}")
    return r.stdout.decode(errors="replace")
def shot(name):
    with open(f"shots/{name}.png", "wb") as f: f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
OURS = re.compile(rf"Process: {re.escape(APP)}, |ANR in {re.escape(APP)}\\b|>>> {re.escape(APP)} <<<".replace("\\\\", "\\"))
def crash(): return OURS.search(log := adb("logcat", "-d", "-b", "crash,main,system")) and log
def frozen():
    """What the app was waiting for, from the report Android writes when an app stops answering."""
    adb("root"); time.sleep(3); adb("wait-for-device")
    report = adb("shell", "cat $(ls -t /data/anr/anr_* | head -1)"); open("shots/frozen.txt", "w").write(report)
    main = re.search(r'^"main" .*?\n\n', report, re.M | re.S); print(main.group(0) if main else report[:3000], flush=True)
def alive(what):
    if not (log := crash()): return
    shot("crashed"); open("shots/log.txt", "w").write(log)
    lines = log.splitlines(); at = [i for i, l in enumerate(lines) if OURS.search(l)]
    print(f"::error::The app crashed: {what}")
    if "ANR in" in log: frozen()
    print("\n".join("\n".join(lines[max(0, i - 2) : i + 45]) for i in at[:2])); sys.exit(1)
def nodes():
    for _ in range(5):
        adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
        try: return list(E.fromstring(adb("shell", "cat", "/sdcard/ui.xml")).iter("node"))
        except E.ParseError: time.sleep(1)
    return []
said = lambda n: (n.get("text"), n.get("content-desc"))
def find(label, tries=10, need=True):
    for _ in range(tries):
        for n in nodes():
            if any(s and re.fullmatch(label, s) for s in said(n)):
                l, t, r, b = map(int, re.findall(r"-?\d+", n.get("bounds"))); return (l + r) // 2, (t + b) // 2
        alive(f"looking for {label}"); time.sleep(1)
    if need: shot("missing"); print([s for n in nodes() for s in said(n) if s]); sys.exit(f"::error::{label} isn't on the screen")
def tap(label, wait=2.0, need=True, tries=10):
    if at := find(label, tries, need): adb("shell", "input", "tap", *map(str, at)); time.sleep(wait); alive(f"after a tap on {label}"); print("tapped", label, flush=True)
    return at
def back(): adb("shell", "input", "keyevent", "BACK"); time.sleep(1.5); alive("going back")

def home():
    for _ in range(4):
        if find("Home", tries=1, need=False): break
        back()
    tap("Home"); find("Popular.*", 25)

def fresh():
    """The app as it is right after installing, with the addon added by hand."""
    messy.calm = True
    # The monkey finds the quick settings now and then.
    adb("shell", "cmd", "connectivity", "airplane-mode", "disable"); adb("shell", "svc", "wifi", "enable"); adb("shell", "cmd", "statusbar", "collapse")
    adb("shell", "am", "force-stop", APP); adb("shell", "pm", "clear", APP); adb("logcat", "-b", "all", "-c")
    adb("shell", "pm", "grant", APP, "android.permission.POST_NOTIFICATIONS")
    adb("shell", "am", "start", "-W", "-n", f"{APP}/.MainActivity", check=True); time.sleep(5)
    tap("Not now", need=False, tries=4)  # The tip about running in the background.
    tap("Settings"); tap("Addons")
    # What's typed before the keyboard is there gets lost on a slow emulator.
    for _ in range(4):
        tap("Manifest URL"); adb("shell", "input", "text", "http://10.0.2.2:8899/manifest.json"); time.sleep(1)
        if find(r"http://10\.0\.2\.2:8899/manifest\.json", tries=3, need=False): break
        adb("shell", "input", "keyevent", "KEYCODE_MOVE_END", *["KEYCODE_DEL"] * 45)
    tap("Add")
    find("Messy"); adb("shell", "input", "keyevent", "111"); time.sleep(1)
    messy.calm = False

adb("install", "-r", sys.argv[1], check=True)
fresh(); shot("addon"); home(); time.sleep(3); shot("home")
print("Home is filled")
# Home again and again, with other rows and more or fewer cards each time.
w, h = map(int, re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))[-1])
for i in range(8): adb("shell", "input", "swipe", str(w // 2), str(h // 4), str(w // 2), str(h * 3 // 4), "250"); time.sleep(2); alive("refreshing Home")
shot("refreshed"); print("Refreshed eight times")
tap("Search"); tap("Library"); tap("Home")
print("Every tab opened")

def monkey(name, seed, events, *kinds):
    out = adb("shell", "monkey", "-p", APP, *kinds, "-s", str(seed), "--throttle", "60", "--pct-syskeys", "0", "--ignore-security-exceptions", str(events), wait=1200)
    shot(f"{name}-{seed}")
    if "CRASH" in out or "NOT RESPONDING" in out: print(out[-4000:])
    alive(f"{name}, monkey {seed}")
    if f"Events injected: {events}" not in out: print(out[-1500:]); sys.exit(f"::error::The monkey stopped early on the {name}")
    print(f"{name}: {events} random actions, seed {seed}", flush=True)

for seed in (11, 23, 42):
    fresh(); home()
    monkey("phone", seed, 5000, "--pct-touch", "55", "--pct-motion", "25", "--pct-nav", "5", "--pct-majornav", "5", "--pct-appswitch", "2", "--pct-anyevent", "0", "--pct-trackball", "0", "--pct-rotation", "3", "--pct-flip", "0")
# The other app style, with its own bottom bar, Home, Settings and player.
for seed in (7, 31):
    fresh(); home(); tap("Settings"); tap("Appearance"); tap("Liquid glass"); time.sleep(2); shot(f"glass-style-{seed}")
    home(); time.sleep(2); shot(f"glass-home-{seed}"); tap("Search"); back(); home(); tap("Library"); tap("Home"); alive("the Liquid glass style")
    monkey("glass", seed, 5000, "--pct-touch", "55", "--pct-motion", "25", "--pct-nav", "5", "--pct-majornav", "5", "--pct-appswitch", "2", "--pct-anyevent", "0", "--pct-trackball", "0", "--pct-rotation", "3", "--pct-flip", "0")
for seed in (5, 17):
    fresh(); adb("shell", "am", "force-stop", APP)
    adb("shell", "am", "start", "-W", "-n", f"{APP}/.tv.TvActivity", check=True); time.sleep(8); shot(f"tv-start-{seed}"); alive("starting on TV")
    monkey("tv", seed, 4000, "-c", "android.intent.category.LEANBACK_LAUNCHER", "--pct-nav", "70", "--pct-majornav", "25", "--pct-touch", "0", "--pct-motion", "0", "--pct-appswitch", "2", "--pct-anyevent", "0", "--pct-trackball", "0", "--pct-flip", "0")
print("Nothing crashed")
