#!/usr/bin/env python3
"""
Extract Spring: 1944 unit stats, PNG icons, and audio from
spring1944-test-5738-36b570c25.zip or s44-test-5738-36b570c25.sdz
into app/src/main/assets/s44/ before building on GitHub Actions.

Usage (Termux / Linux / PC):
  python3 tools/import_s44_assets.py /storage/emulated/0/Download/spring1944-test-5738-36b570c25.zip
"""
import json
import re
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT_DIR = ROOT / "app" / "src" / "main" / "assets" / "s44"
ICONS_DIR = OUT_DIR / "icons"
SOUNDS_DIR = OUT_DIR / "sounds"

NAME_RE = re.compile(r'name\s*=\s*["\']([^"\']+)["\']', re.I)
MAX_DMG_RE = re.compile(r'maxDamage\s*=\s*([0-9.]+)', re.I)
SPEED_RE = re.compile(r'maxVelocity\s*=\s*([0-9.]+)', re.I)
COST_RE = re.compile(r'buildCostMetal\s*=\s*([0-9.]+)', re.I)
SIGHT_RE = re.compile(r'sightDistance\s*=\s*([0-9.]+)', re.I)
SIDE_RE = re.compile(r'side\s*=\s*["\']([^"\']+)["\']', re.I)
CAT_RE = re.compile(r'category\s*=\s*["\']([^"\']+)["\']', re.I)
FOOT_RE = re.compile(r'footprintX\s*=\s*([0-9]+)', re.I)

def parse_unit(fname: str, text: str):
    uid = Path(fname).stem.lower()
    if not uid or uid.startswith(("corpse", "feature")):
        return None
    m_name = NAME_RE.search(text)
    m_hp = MAX_DMG_RE.search(text)
    if not m_name or not m_hp:
        return None
    hp_raw = float(m_hp.group(1))
    if hp_raw <= 0:
        return None
    cat_str = (CAT_RE.search(text).group(1) if CAT_RE.search(text) else "").upper()
    if any(k in cat_str for k in ("AIR", "SHIP", "FLAG")) or any(
        k in uid for k in ("yard", "barracks", "hq", "bunker", "supply", "storage")
    ):
        return None
    side = (SIDE_RE.search(text).group(1) if SIDE_RE.search(text) else "").upper()
    faction = "OTHER"
    for f in ("US", "GER", "RUS", "GBR", "ITA", "JPN", "SWE", "HUN"):
        if f in side or uid.startswith(f.lower()):
            faction = f
            break
    foot = int(FOOT_RE.search(text).group(1)) if FOOT_RE.search(text) else 2
    is_inf = "INFANTRY" in cat_str or foot <= 1 or any(
        k in uid for k in ("rifle", "smg", "mg", "sniper", "bazooka", "schreck", "piat", "grenadier")
    )
    if is_inf and any(k in uid for k in ("bazooka", "schreck", "piat")):
        category = "AT_INF"
    elif is_inf:
        category = "INFANTRY"
    elif any(k in uid for k in ("stug", "jagd", "m10", "su85", "su100", "pak", "firefly", "archer")):
        category = "AT_GUN"
    elif any(k in uid for k in ("halftrack", "scout", "jeep", "kubel", "truck", "armored", "armoured")):
        category = "LIGHT"
    else:
        category = "TANK"

    speed_raw = float(SPEED_RE.search(text).group(1)) if SPEED_RE.search(text) else 1.2
    cost_raw = float(COST_RE.search(text).group(1)) if COST_RE.search(text) else 120.0
    sight_raw = float(SIGHT_RE.search(text).group(1)) if SIGHT_RE.search(text) else 450.0

    ranges = {"INFANTRY": (165, 14, 0.9), "AT_INF": (195, 60, 2.8), "LIGHT": (205, 18, 0.48), "AT_GUN": (305, 88, 2.75), "TANK": (265, 66, 2.35)}
    rng, dmg, cd = ranges[category]
    return {
        "id": uid,
        "name": m_name.group(1).strip(),
        "faction": faction,
        "category": category,
        "maxHp": round(max(70.0, min(720.0, hp_raw * (0.65 if is_inf else 0.22))), 1),
        "speed": round(max(0.85, min(2.2, speed_raw * 0.85)), 2),
        "range": rng,
        "damage": dmg,
        "cooldown": cd,
        "cost": max(35, min(380, int(cost_raw / 6))),
        "sight": round(max(230.0, min(420.0, sight_raw * 0.52)), 1),
        "iconFile": f"icons/{uid}.png",
    }

def main():
    if len(sys.argv) < 2:
        print("Usage: python3 tools/import_s44_assets.py <path-to-spring1944.zip-or-.sdz>")
        sys.exit(1)
    archive = Path(sys.argv[1])
    if not archive.exists():
        print(f"File not found: {archive}")
        sys.exit(1)

    OUT_DIR.mkdir(parents=True, exist_ok=True)
    ICONS_DIR.mkdir(parents=True, exist_ok=True)
    SOUNDS_DIR.mkdir(parents=True, exist_ok=True)

    units = []
    icon_count = 0
    sound_count = 0

    with zipfile.ZipFile(archive, "r") as zf:
        for info in zf.infolist():
            name = info.filename.replace("\\", "/")
            lower = name.lower()
            if info.is_dir():
                continue
            if lower.startswith("units/") and lower.endswith(".lua"):
                text = zf.read(info).decode("utf-8", errors="ignore")
                u = parse_unit(name, text)
                if u:
                    units.append(u)
            elif lower.startswith("unitpics/") and lower.endswith(".png") and icon_count < 200:
                (ICONS_DIR / Path(name).name.lower()).write_bytes(zf.read(info))
                icon_count += 1
            elif lower.startswith("sounds/") and lower.endswith((".wav", ".ogg")) and sound_count < 30:
                base = Path(name).name.lower()
                if any(k in base for k in ("fire", "shot", "gun", "boom", "explo", "cannon", "rifle", "tank")):
                    data = zf.read(info)
                    if 2_000 <= len(data) <= 1_200_000:
                        (SOUNDS_DIR / base).write_bytes(data)
                        sound_count += 1

    (OUT_DIR / "units.json").write_text(
        json.dumps({"source": archive.name, "units": units}, indent=2),
        encoding="utf-8",
    )
    print(f"Done! Extracted {len(units)} units, {icon_count} icons, {sound_count} sounds -> {OUT_DIR}")

if __name__ == "__main__":
    main()
