#!/usr/bin/env python3
"""Builds app/src/main/assets/lang/<code>.json from BookStack's translations and the app's own.

Usage: build_lang.py <dir with BookStack's flattened <code>.json (see dump_bookstack_lang.php)>
Keys are found in the Kotlin sources: BookStack's own (entities.books, ...) come from BookStack,
app.* from tools/lang/<code>.json, which may also fill or correct a BookStack key. Only keys the app uses are written.
"""
import json
import pathlib
import re
import sys

root = pathlib.Path(__file__).resolve().parent.parent
bookstack = pathlib.Path(sys.argv[1])
src = root / "app/src/main/java"
out = root / "app/src/main/assets/lang"
own = root / "tools/lang"
PREFIXES = "app|common|entities|editor|errors|settings|auth|preferences"

keys = set()
for f in src.rglob("*.kt"):
    keys.update(re.findall(rf'"((?:{PREFIXES})\.[A-Za-z0-9_.]+)"', f.read_text()))
# Built at runtime: settings.language_select.<code>.
codes = sorted(p.stem for p in bookstack.glob("*.json"))
keys.update(f"settings.language_select.{c}" for c in codes)
keys = sorted(k for k in keys if not k.endswith("."))

en_bs = json.loads((bookstack / "en.json").read_text())
en_app = json.loads((own / "en.json").read_text())
missing = [k for k in keys if k not in en_app and (k.startswith("app.") or k not in en_bs)]
if missing:
    sys.exit("No English text for: " + " ".join(missing))

out.mkdir(parents=True, exist_ok=True)
for code in codes:
    bs = json.loads((bookstack / f"{code}.json").read_text())
    app_file = own / f"{code}.json"
    app = json.loads(app_file.read_text()) if app_file.exists() else {}
    data = {}
    for k in keys:
        # tools/lang wins: it fills what BookStack lacks and corrects what it gets wrong.
        v = app.get(k) if k.startswith("app.") else app.get(k) or bs.get(k)
        # Language names stay in their own language everywhere; a few are missing in BookStack.
        if k.startswith("settings.language_select."):
            v = en_bs.get(k) or en_app.get(k)
        if isinstance(v, str) and v.strip():
            data[k] = v
    (out / f"{code}.json").write_text(json.dumps(data, ensure_ascii=False, indent=0, sort_keys=True) + "\n")
print(f"{len(codes)} languages, {len(keys)} keys")
