#!/usr/bin/env python3
"""Emulator UI walk for the smoke test: skips onboarding, tries to connect, and screenshots
Home, About, Licenses and the donation page. Every step is best-effort; failures are logged."""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

OUT = sys.argv[1] if len(sys.argv) > 1 else "shots"
subprocess.run(["mkdir", "-p", OUT])
LOG = open(f"{OUT}/walk.log", "w")


def log(*a):
    msg = " ".join(str(x) for x in a)
    print(msg, flush=True)
    LOG.write(msg + "\n")
    LOG.flush()


def adb(*args, timeout=40):
    try:
        return subprocess.run(["adb", *args], capture_output=True, text=True, timeout=timeout).stdout
    except Exception as e:  # noqa
        log("adb error", args, e)
        return ""


def shot(name):
    with open(f"{OUT}/{name}.png", "wb") as f:
        try:
            f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=30).stdout)
        except Exception as e:  # noqa
            log("screencap failed", e)
    log("shot", name)


def nodes():
    for _ in range(3):
        adb("shell", "rm", "-f", "/sdcard/u.xml")
        out = adb("shell", "uiautomator", "dump", "/sdcard/u.xml", timeout=30)
        xml = adb("shell", "cat", "/sdcard/u.xml")
        if xml.strip().startswith("<?xml"):
            try:
                root = ET.fromstring(xml)
            except ET.ParseError:
                continue
            res = []
            for n in root.iter("node"):
                b = re.findall(r"\d+", n.get("bounds", ""))
                if len(b) != 4:
                    continue
                x1, y1, x2, y2 = map(int, b)
                res.append(((n.get("text") or ""), (n.get("content-desc") or ""), (x1 + x2) // 2, (y1 + y2) // 2, n.get("clickable")))
            return res
        log("dump failed:", out.strip()[:200])
        time.sleep(2)
    return []


def find(pattern):
    if pattern.startswith("="):
        rx = re.compile(pattern[1:])
    else:
        rx = re.compile(pattern, re.I)
    for t, d, x, y, _ in nodes():
        if (t and rx.search(t)) or (d and rx.search(d)):
            return x, y, t or d
    return None


def tap(pattern, wait=2.0):
    hit = find(pattern)
    if not hit:
        log("not found:", pattern)
        return False
    adb("shell", "input", "tap", str(hit[0]), str(hit[1]))
    log("tap", pattern, "->", hit)
    time.sleep(wait)
    return True


def size():
    m = re.search(r"(\d+)x(\d+)", adb("shell", "wm", "size"))
    return (int(m.group(1)), int(m.group(2))) if m else (1080, 2400)


W, H = size()


def scroll_to(pattern, swipes=10, up=False):
    for _ in range(swipes):
        hit = find(pattern)
        if hit:
            return hit
        if up:
            adb("shell", "input", "swipe", str(W // 2), str(H * 3 // 10), str(W // 2), str(H * 7 // 10), "300")
        else:
            adb("shell", "input", "swipe", str(W // 2), str(H * 7 // 10), str(W // 2), str(H * 3 // 10), "300")
        time.sleep(1.2)
    return find(pattern)


def back(n=1):
    for _ in range(n):
        adb("shell", "input", "keyevent", "4")
        time.sleep(1.5)


# 1. Onboarding -> Home
shot("01-first-screen")
for _ in range(3):
    if not tap(r"^(Skip|رد شدن|پرش)$", 3):
        break
time.sleep(2)
shot("01b-home-sponsor-banner")
log("home first texts:", [t or d for t, d, *_ in nodes() if (t or d)][:80])
for _ in range(4):  # tour / permission / announcement dialogs (also closes sponsor banner items)
    if not tap(r"^(Skip|Skip tour|Not now|Later|Close|OK|Got it|Done|Allow|Don.t allow)$", 2):
        break
time.sleep(3)
shot("02-home-idle")
log("home idle texts:", [t or d for t, d, *_ in nodes() if (t or d)][:80])

# 3. Settings -> About -> Licenses
def open_settings():
    if tap(r"^(Settings|تنظیمات)$", 3) or tap(r"settings", 3):
        return True
    # Noir dock has icon-only tabs: Settings is the last one (bottom right).
    adb("shell", "input", "tap", str(int(W * 0.82)), str(int(H * 0.92)))
    log("tap dock settings by position")
    time.sleep(3)
    return bool(find(r"^(About|درباره|Language|زبان)") or scroll_to(r"=^(About|درباره)$", swipes=3))


if open_settings():
    hit = scroll_to(r"=^(About|درباره)$")
    if hit:
        adb("shell", "input", "tap", str(hit[0]), str(hit[1]))
        time.sleep(3)
        shot("04-about")
        lic = scroll_to(r"^(Open-source licenses|مجوزهای متن‌باز)$")
        shot("04b-about-bottom")
        if lic:
            adb("shell", "input", "tap", str(lic[0]), str(lic[1]))
            time.sleep(3)
            shot("05-licenses")
            back()
        back()
    time.sleep(2)
    lang = scroll_to(r"^(Language|زبان)$", up=True) or scroll_to(r"^(Language|زبان)$")
    if lang:
        adb("shell", "input", "tap", str(lang[0]), str(lang[1]))
        time.sleep(3)
        shot("07-language")
        back()
    sup = scroll_to(r"^(Support the project|حمایت مالی)$", up=True) or scroll_to(r"^(Support the project|حمایت مالی)$")
    if sup:
        adb("shell", "input", "tap", str(sup[0]), str(sup[1]))
        time.sleep(3)
        shot("06-donate")
        tap(r"TJsfpTLhu", 2)
        shot("06b-donate-copied")
        back()
back(1)
adb("shell", "monkey", "-p", "com.danivpn.app", "-c", "android.intent.category.LAUNCHER", "1")
time.sleep(3)
if not tap(r"^(Home|خانه)$", 3):
    adb("shell", "input", "tap", str(int(W * 0.18)), str(int(H * 0.92)))
    time.sleep(3)
# 4. Back to Home, then try to connect (built-in servers need the CI secret and a network path)
if tap(r"^(Connect|Tap to connect|اتصال)$", 3) or tap(r"connect", 3):
    for _ in range(3):
        if not tap(r"^(OK|Allow|اجازه|تأیید)$", 2):
            break
    for i in range(12):
        time.sleep(5)
        if find(r"^(Connected|متصل)") or find(r"Connected to"):
            log("connected after", (i + 1) * 5, "s")
            break
    time.sleep(6)
shot("03-home-after-connect")
log("home texts:", [t or d for t, d, *_ in nodes() if (t or d)][:60])

if not adb("shell", "pidof", "com.danivpn.app").strip():
    log("APP NOT RUNNING after connect")
else:
    log("app still running after connect")
log("walk done")
