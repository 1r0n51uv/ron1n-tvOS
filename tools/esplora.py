#!/usr/bin/env python3
"""Giro dell'app col telecomando (adb + uiautomator): per ogni schermata percorre il focus
riga per riga e segnala i problemi; poi prova le azioni principali e registra dove portano.

Segnala:
  - focus perso (nessun elemento col focus dopo un tasto);
  - elemento col focus tagliato o fuori dallo schermo;
  - elementi focalizzabili visibili all'apertura che il giro non raggiunge;
  - crash dell'app (FATAL EXCEPTION nel logcat) e schermata cambiata da un tasto di movimento.
Uso: tools/esplora.py [--serial emulator-5554] [--shots DIR] [--out FILE.json] [schermata ...]
Le schermate partono dalla Home (l'app deve essere già configurata: addon, contenuti).
"""
import argparse, json, os, re, subprocess, sys, time, xml.etree.ElementTree as ET

PKG = "it.ron1n.tvos"
K = {"U": "DPAD_UP", "D": "DPAD_DOWN", "L": "DPAD_LEFT", "R": "DPAD_RIGHT", "C": "DPAD_CENTER", "B": "BACK", "M": "MENU"}
W, H = 1920, 1080

ap = argparse.ArgumentParser()
ap.add_argument("--serial", default="emulator-5554")
ap.add_argument("--shots", default="/tmp/esplora")
ap.add_argument("--out", default="/tmp/esplora/risultati.json")
ap.add_argument("screens", nargs="*")
a = ap.parse_args()
os.makedirs(a.shots, exist_ok=True)


def adb(*x, binary=False):
    r = subprocess.run(["adb", "-s", a.serial, *x], capture_output=True)
    return r.stdout if binary else r.stdout.decode("utf-8", "replace")


def key(k, wait=0.45):
    adb("shell", "input", "keyevent", K.get(k, k))
    time.sleep(wait)


def dump():
    for _ in range(3):
        adb("shell", "uiautomator", "dump", "/sdcard/e.xml")
        raw = adb("shell", "cat", "/sdcard/e.xml").strip()
        if raw.startswith("<?xml"):
            try:
                return ET.fromstring(raw)
            except ET.ParseError:
                pass
        time.sleep(0.5)
    return ET.fromstring("<hierarchy/>")


def bounds(n):
    m = re.match(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", n.get("bounds", ""))
    return tuple(map(int, m.groups())) if m else (0, 0, 0, 0)


def texts(n):
    return " | ".join(dict.fromkeys(t for d in n.iter("node") for t in (d.get("text"), d.get("content-desc")) if t))[:70]


def focused(root):
    for n in root.iter("node"):
        if n.get("focused") == "true" and n.get("package") == PKG:
            return n
    return None


def leaves(root):
    out = []
    for n in root.iter("node"):
        if n.get("package") != PKG or n.get("focusable") != "true" or n.get("visible-to-user") == "false":
            continue
        if any(d is not n and d.get("focusable") == "true" for d in n.iter("node")):
            continue
        b = bounds(n)
        if b[2] - b[0] >= 8 and b[3] - b[1] >= 8:
            out.append(n)
    return out


def activity():
    out = adb("shell", "dumpsys", "activity", "activities")
    m = re.search(r"(?:topResumedActivity|mResumedActivity)[^\n]*? ([\w.]+)/([\w.$]+)", out)
    return (m.group(2).split(".")[-1] if m else "?")


def window():
    out = adb("shell", "dumpsys", "window", "windows")
    m = re.search(r"mCurrentFocus=Window\{[^ ]+ [^ ]+ ([^}]+)\}", out)
    return m.group(1).split("/")[-1].split(".")[-1] if m else "?"


def shot(name):
    with open(f"{a.shots}/{name}.png", "wb") as f:
        f.write(adb("exec-out", "screencap", "-p", binary=True))


def crashed():
    log = adb("logcat", "-d", "-s", "AndroidRuntime:E")
    return "FATAL EXCEPTION" in log and PKG in log


def home():
    adb("shell", "am", "force-stop", PKG)
    adb("logcat", "-c")
    time.sleep(0.6)
    adb("shell", "am", "start", "-n", f"{PKG}/.home.HomeActivity")
    time.sleep(7)


def go(seq):
    for k in seq:
        key(k, 3.0 if k in "CB" else 0.5)


# nome: (tasti dalla Home, attesa finale)
# Barra laterale: ← apre, poi ↓ fino alla voce (0 Home … 8 Impostazioni), OK.
def side(i):
    return "L" + "D" * i + "C"


SCREENS = {
    "home": "",
    "cerca": side(1),
    "film": side(2),
    "serie": side(3),
    "tv": side(4),
    "sport": side(5),
    "calendario": side(6),
    "app": side(7),
    "impostazioni": side(8),
    # Film e Serie: dal carosello ↓ sui pallini, ↓ sulla prima locandina, OK (la Home non ha più il carosello, ADR 0036).
    "dettaglio-film": side(2) + "DDC",
    "dettaglio-serie": side(3) + "DDC",
}

problems, results = [], {}


def focus_id():
    """Il view col focus, veloce (dumpsys activity top, senza aspettare che l'interfaccia sia ferma): hash e attività."""
    out = adb("shell", "dumpsys", "activity", "top")
    act, ours, found = "?", False, None
    for line in out.splitlines():
        m = re.search(r"ACTIVITY ([\w.]+)/([\w.$]+)", line)
        if m:
            ours = m.group(1) == PKG
            if ours:
                act = m.group(2).split(".")[-1]
            continue
        m = re.search(r"\{([0-9a-f]+) [V.][F.][E.]\S* [.\w]F\S* ", line)
        if m and ours:
            found = m.group(1)
    return found, act


def sweep(name, max_rows=14, max_right=7):
    """Percorre la schermata: → fino alla fine della riga, poi ↓; registra i focus e i problemi."""
    root = dump()
    start_act = activity()
    initial = [n for n in leaves(root) if bounds(n)[0] >= 0 and bounds(n)[2] <= W and bounds(n)[1] >= 0 and bounds(n)[3] <= H]
    seen, trail, ids = {}, [], set()

    def note(how):
        r = dump(); n = focused(r)
        if n is None:
            return None
        b = bounds(n); sig = (texts(n), b)
        if sig not in seen:
            seen[sig] = how
            trail.append(f"{how}:{texts(n)[:28] or n.get('class').split('.')[-1]}")
        if b[0] < 0 or b[1] < 0 or b[2] > W or b[3] > H:
            problems.append(f"{name}: col focus fuori schermo/tagliato: «{texts(n)}» {b}")
        return n

    fid, _ = focus_id()
    if fid is None:
        problems.append(f"{name}: nessun focus all'apertura")
    else:
        ids.add(fid); note("start")

    def press(k):
        before, _ = focus_id()
        key(k, 0.5)
        after, act = focus_id()
        if after is None:
            problems.append(f"{name}: focus perso dopo {k}")
            return "lost"
        if act != start_act:
            problems.append(f"{name}: {k} ha cambiato schermata ({act})")
            return "left"
        if after == before:
            return "same"
        if after not in ids:
            ids.add(after); note(k)
        return "moved"

    # Prima verso l'alto (intestazione, widget, filtri): poi si torna giù e si percorre la schermata riga per riga.
    for _ in range(4):
        r = press("U")
        if r != "moved":
            break
        for _ in range(3):
            if press("R") != "moved":
                break
    if r in ("lost", "left"):
        return trail, seen, initial
    rows = 0
    while rows < max_rows:
        for _ in range(max_right):
            r = press("R")
            if r != "moved":
                break
        if r in ("lost", "left"):
            break
        r = press("D")
        if r != "moved":
            break
        rows += 1
    if crashed():
        problems.append(f"{name}: CRASH durante il giro")
    seen_t = {s[0] for s in seen} | {""}
    seen_b = {s[1] for s in seen}
    for n in initial:
        # La barra laterale si apre con ←: non fa parte del giro della schermata.
        if bounds(n)[2] <= 120:
            continue
        if texts(n) not in seen_t and bounds(n) not in seen_b and not any(texts(n) and texts(n) in t for t in seen_t):
            problems.append(f"{name}: visibile ma non raggiunto: «{texts(n) or n.get('class')}» {bounds(n)}")
    return trail, seen, initial


for name in (a.screens or SCREENS):
    home()
    go(SCREENS[name])
    act = activity()
    shot(f"{name}-0")
    trail, seen, initial = sweep(name)
    shot(f"{name}-1")
    results[name] = {"activity": act, "focus": len(seen), "visibili": len(initial), "percorso": trail}
    print(f"{name} [{act}]: {len(seen)} focus, {len(initial)} visibili all'apertura", flush=True)

with open(a.out, "w") as f:
    json.dump({"schermate": results, "problemi": problems}, f, ensure_ascii=False, indent=1)
print("\nPROBLEMI:" if problems else "\nNessun problema.")
for p in problems:
    print(" -", p)
