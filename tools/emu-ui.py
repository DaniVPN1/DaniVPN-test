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


def raw_nodes():
    """(text, desc, enabled, cx, cy) for every node of the current screen."""
    adb("shell", "rm", "-f", "/sdcard/u.xml")
    adb("shell", "uiautomator", "dump", "/sdcard/u.xml", timeout=30)
    xml = adb("shell", "cat", "/sdcard/u.xml")
    out = []
    try:
        root = ET.fromstring(xml)
    except Exception:  # noqa
        return out
    for n in root.iter("node"):
        b = re.findall(r"\d+", n.get("bounds", ""))
        if len(b) != 4:
            continue
        x1, y1, x2, y2 = map(int, b)
        out.append((n.get("text") or "", n.get("content-desc") or "", n.get("enabled"), (x1 + x2) // 2, (y1 + y2) // 2))
    return out


def lock_check():
    """Free configs (admin site) must be locked like the built-in servers."""
    if not (tap(r"^(Servers|سرورها)$", 3)):
        adb("shell", "input", "tap", str(int(W * 0.40)), str(int(H * 0.92)))
        time.sleep(3)
    tap(r"^All$", 2)
    shot("08-servers")
    texts = [t or d for t, d, *_ in raw_nodes() if (t or d)]
    log("servers texts:", texts[:120])
    leaks = [t for t in texts if re.search(r"(vless|vmess|trojan|ss|hy2|hysteria2?)://|remote\s+\S+\s+\d+", t, re.I)]
    log("LOCK-CHECK raw-uri-on-screen:", "LEAK " + str(leaks[:3]) if leaks else "none")
    target = None
    for name in (r"^Test VLESS", r"^Test OpenVPN"):
        target = scroll_to(name, swipes=14)
        if target:
            break
    if not target:
        log("LOCK-CHECK free config not found on the Servers screen")
        return
    # Expand the row ("Show details"): still no raw config may appear.
    adb("shell", "input", "tap", str(int(W * 0.87)), str(target[1]))
    time.sleep(2)
    shot("08b-free-config-expanded")
    ex = [t or d for t, d, *_ in raw_nodes() if (t or d)]
    log("LOCK-CHECK expanded texts:", ex[:80])
    exl = [t for t in ex if re.search(r"://|remote\s|<ca>|uuid|password", t, re.I)]
    log("LOCK-CHECK expanded raw:", "LEAK " + str(exl[:3]) if exl else "none")
    target = find(r"^" + re.escape(target[2]) + r"$") or target
    log("LOCK-CHECK long-press", target)
    adb("shell", "input", "swipe", str(target[0]), str(target[1]), str(target[0]), str(target[1]), "1200")
    time.sleep(2.5)
    shot("09-free-config-menu")
    menu = raw_nodes()
    def state(rx):
        hits = [e for t, d, e, *_ in menu if re.search(rx, t or d or "", re.I)]
        return "absent" if not hits else ("enabled" if "true" in hits else "disabled")
    res = {k: state(v) for k, v in {
        "share": r"^(Share|اشتراک)", "qr": r"QR", "edit": r"^(Edit|ویرایش)$", "rename": r"^(Rename|تغییر نام)",
        "move": r"^(Move to group|انتقال)", "delete": r"^(Delete|حذف)$", "ping": r"(TCP|ping|پینگ)"}.items()}
    blocked = all(res[k] != "enabled" for k in ("share", "qr", "edit", "rename", "move", "delete"))
    log("LOCK-CHECK menu:", res, "=> BLOCKED" if blocked else "=> NOT BLOCKED")
    # Tapping the (disabled) Edit item must not open an editor.
    hit = find(r"^(Edit|ویرایش)$")
    if hit:
        adb("shell", "input", "tap", str(hit[0]), str(hit[1]))
        time.sleep(2)
    shot("10-after-edit-tap")
    after = [t or d for t, d, *_ in raw_nodes() if (t or d)]
    opened = any(re.search(r"://|^(Address|Port|UUID|آدرس|پورت)$", t) for t in after)
    log("LOCK-CHECK editor opened:", "YES (FAIL)" if opened else "no")
    back(1)


# 1. Onboarding -> Home
shot("01-first-screen")
for _ in range(3):
    if not tap(r"^(Skip|رد شدن|پرش)$", 3):
        break
time.sleep(4)
shot("01a-update-dialog")
ut = [t or d for t, d, *_ in nodes() if (t or d)]
log("UPDATE-CHECK dialog texts:", ut[:40])
log("UPDATE-CHECK dialog:", "shown" if any(re.search(r"Update available|به‌روزرسانی جدید", t) for t in ut) else "NOT shown",
    "| later button:", "yes" if any(re.fullmatch(r"(Later|بعداً)", t) for t in ut) else "no")
tap(r"^(Later|بعداً)$", 3)
shot("01b-home-sponsor-banner")
seen_banner = False
for _ in range(5):
    bt = [t or d for t, d, *_ in nodes() if (t or d)]
    if any(re.search(r"\(v\d", t) for t in bt):
        seen_banner = True
        shot("01c-banner-update-item")
        log("UPDATE-CHECK banner item:", [t for t in bt if re.search(r"\(v\d|^(Update|آپدیت)$", t)])
        break
    time.sleep(2)
log("UPDATE-CHECK banner:", "shown" if seen_banner else "NOT shown")
log("home first texts:", [t or d for t, d, *_ in nodes() if (t or d)][:80])
for _ in range(4):  # tour / permission / announcement dialogs (also closes sponsor banner items)
    if not tap(r"^(Skip|Skip tour|Not now|Later|Close|OK|Got it|Done|Allow|Don.t allow)$", 2):
        break
time.sleep(3)
shot("02-home-idle")
log("home idle texts:", [t or d for t, d, *_ in nodes() if (t or d)][:80])

try:
    lock_check()
except Exception as e:  # noqa
    log("lock_check error", e)
adb("shell", "monkey", "-p", "com.danivpn.app", "-c", "android.intent.category.LAUNCHER", "1")
time.sleep(3)
tap(r"^(Home|خانه)$", 2)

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
