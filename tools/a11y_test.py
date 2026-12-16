#!/usr/bin/env python3
"""Prova di accessibilità col telecomando, sulla TV (adb).

Per ogni schermata: parte dal primo focus, esplora con ↑↓←→ tutto quello che si raggiunge e
confronta con gli elementi focalizzabili visti negli `uiautomator dump`. Segnala:
  - elementi focalizzabili che il telecomando non raggiunge;
  - elementi con i bordi fuori dallo schermo (tagliati) quando hanno il focus;
  - schermate senza focus iniziale.
Uso: tools/a11y_test.py [--serial IP:5555] [--shots DIR] [schermata ...]
"""
import argparse, re, subprocess, sys, time, xml.etree.ElementTree as ET

PKG = "it.ron1n.tvos"
KEYS = {"U": "DPAD_UP", "D": "DPAD_DOWN", "L": "DPAD_LEFT", "R": "DPAD_RIGHT", "C": "DPAD_CENTER", "B": "BACK"}
OPP = {"U": "D", "D": "U", "L": "R", "R": "L"}
SCREEN = (1920, 1080)

ap = argparse.ArgumentParser()
ap.add_argument("--serial", default="192.168.224.131:5555")
ap.add_argument("--shots", default="/tmp/a11y")
ap.add_argument("screens", nargs="*")
args = ap.parse_args()
ADB = ["adb", "-s", args.serial]

def adb(*a, **k):
    return subprocess.run(ADB + list(a), capture_output=True, text=True, **k).stdout

def key(code, wait=0.5): adb("shell", "input", "keyevent", code); time.sleep(wait)

def bounds(n):
    m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds", ""))
    return tuple(map(int, m.groups())) if m else (0, 0, 0, 0)

def dump():
    adb("shell", "uiautomator", "dump", "/sdcard/a11y.xml")
    root = ET.fromstring(adb("shell", "cat", "/sdcard/a11y.xml").strip() or "<hierarchy/>")
    return [n for n in root.iter("node") if n.get("package") == PKG]

def sig(n):
    texts = [t for d in n.iter("node") for t in (d.get("text"), d.get("content-desc")) if t]
    return (n.get("class"), "|".join(texts)) if texts else (n.get("class"), str(bounds(n)))

def focused(nodes):
    for n in nodes:
        if n.get("focused") == "true": return n
    return None

def leaves(nodes):
    """Elementi focalizzabili che non contengono altri focalizzabili (i contenitori non contano)."""
    out = []
    for n in nodes:
        if n.get("focusable") != "true" or n.get("visible-to-user") == "false": continue
        if any(d is not n and d.get("focusable") == "true" for d in n.iter("node")): continue
        b = bounds(n)
        if b[2] - b[0] < 4 or b[3] - b[1] < 4: continue
        out.append(n)
    return out

def focusables(nodes):
    return {sig(n): n for n in leaves(nodes)}

def texts(n):
    return frozenset(t for d in n.iter("node") for t in (d.get("text"), d.get("content-desc")) if t)

def inside(b):
    return b[0] >= 0 and b[1] >= 0 and b[2] <= SCREEN[0] and b[3] <= SCREEN[1] and b[2] > b[0] and b[3] > b[1]

def shot(name):
    import os
    os.makedirs(args.shots, exist_ok=True)
    with open(f"{args.shots}/{name}.png", "wb") as f:
        f.write(subprocess.run(ADB + ["exec-out", "screencap", "-p"], capture_output=True).stdout)

def start(cmd, pre):
    adb("shell", "am", "force-stop", PKG)
    time.sleep(0.8)
    adb("shell", *cmd.split())
    time.sleep(4)
    for k in pre: key(KEYS[k], 3.5 if k == "C" else 0.5)

HOME = "am start -n it.ron1n.tvos/.home.HomeActivity"
SET = "LDDDDDDDDC"   # barra → Impostazioni → OK (le Activity interne non sono esportate)
APPS = "LDDDDDDDC"
SIDE = "DDDDDDDDD"
SCREENS = {
    # nome: (comando, tasti per arrivarci, tasti da percorrere)
    "home": (HOME, "", "RLDRRRDRRRRRRRRRRRRDRRRRRRLLLLLLLLUUUUU"),
    "header": (HOME, "", "UUUULDDRR"),
    "sidebar": (HOME, "L", SIDE + "UUUUUUUUU"),
    "apps": (HOME, APPS, "RRRRDLLLLDRRRRDLLLLUUUU"),
    "settings": (HOME, SET, "DDDDD"),
    "settings-aspetto": (HOME, SET + "R", "DDDDDD"),
    "settings-glass": (HOME, SET + "DR", "DDDDDD"),
    "settings-widget": (HOME, SET + "DDR", "DD"),
    "settings-sistema": (HOME, SET + "DDDR", "DD"),
    "settings-info": (HOME, SET + "DDDDR", "D"),
}

problems = []

# Zona dove contano gli elementi: dietro la barra aperta la home non è raggiungibile (voluto).
REGION = {"sidebar": (0, 430)}
for _n in ("settings-aspetto", "settings-glass", "settings-widget", "settings-sistema", "settings-info"): REGION[_n] = (560, 1920)
REGION["settings"] = (0, 560)

def walk(name, cmd, pre, steps):
    """Parte dalla schermata, preme i tasti di [steps] (con un dump dopo ognuno) e registra i focus."""
    start(cmd, pre)
    nodes = dump()
    f = focused(nodes)
    if f is None:
        problems.append(f"{name}: nessun focus iniziale"); return
    seen, allf, trail = [f], list(leaves(nodes)), [" | ".join(sorted(texts(f)))[:28]]
    for k in steps:
        key(KEYS[k])
        nodes = dump(); g = focused(nodes); allf.extend(leaves(nodes))
        if g is None:
            trail.append("(nessun focus)"); continue
        seen.append(g); trail.append(" | ".join(sorted(texts(g)))[:28] or g.get("class").split(".")[-1])
    shot(name)
    seen_texts = {texts(n) for n in seen if texts(n)}
    seen_bounds = {bounds(n) for n in seen}
    reported = set()
    lo, hi = REGION.get(name, (0, 1920))
    for n in allf:
        if not (lo <= bounds(n)[0] < hi): continue
        k = (texts(n), bounds(n))
        if k in reported: continue
        reported.add(k)
        t = texts(n)
        if not ((t and t in seen_texts) or bounds(n) in seen_bounds):
            problems.append(f"{name}: non raggiungibile col telecomando: {' | '.join(sorted(t))[:60] or n.get('class')} {bounds(n)}")
    for n in seen:
        if not inside(bounds(n)):
            problems.append(f"{name}: tagliato/fuori schermo col focus: {' | '.join(sorted(texts(n)))[:60]} {bounds(n)}")
    print(f"{name}: {len({(texts(n), bounds(n)) for n in seen})} focus diversi, {len(reported)} focalizzabili visti")
    print("   percorso: " + " → ".join(trail), flush=True)

for name in (args.screens or SCREENS):
    cmd, pre, steps = SCREENS[name]
    walk(name, cmd, pre, steps)

print()
if problems:
    print("PROBLEMI:"); [print(" -", p) for p in problems]; sys.exit(1)
print("Nessun problema trovato.")
