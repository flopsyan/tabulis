#!/usr/bin/env python3
"""Turn BookStack's icons (resources/icons, MIT) into Android vector drawables named bs_<name>.xml.

Usage: bookstack_icons.py <bookstack-icons-dir> <res/drawable dir> [name prefix, default bs_]
Icons with clip paths, groups or circles are skipped; none of them is used by the app.
"""
import pathlib
import re
import sys
import xml.etree.ElementTree as ET

src, out = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2])
prefix = sys.argv[3] if len(sys.argv) > 3 else "bs_"
out.mkdir(parents=True, exist_ok=True)
NS = "{http://www.w3.org/2000/svg}"
done, skipped = 0, []
for svg in sorted(src.glob("*.svg")):
    root = ET.parse(svg).getroot()
    tags = {el.tag.replace(NS, "") for el in root.iter()} - {"svg", "path"}
    if tags or any("transform" in el.attrib or "clip-rule" in el.attrib for el in root.iter()):
        skipped.append(svg.stem)
        continue
    x, y, w, h = (float(v) for v in (root.get("viewBox") or root.get("viewbox") or "0 0 24 24").split())
    paths = [p.get("d") for p in root.iter() if p.tag in (NS + "path", "path") and p.get("fill") != "none"]
    body = "".join(f'\n        <path android:fillColor="#FF000000" android:pathData="{d}" />' for d in paths)
    name = prefix + re.sub(r"[^a-z0-9]", "_", svg.stem)
    (out / f"{name}.xml").write_text(
        f'<?xml version="1.0" encoding="utf-8"?>\n<!-- From BookStack (MIT), resources/icons/{svg.parent.name + "/" if svg.parent.name != "icons" else ""}{svg.name} -->\n'
        f'<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    android:width="24dp" android:height="24dp"\n'
        f'    android:viewportWidth="{w:g}" android:viewportHeight="{h:g}">\n'
        f'    <group android:translateX="{-x:g}" android:translateY="{-y:g}">{body}\n    </group>\n</vector>\n'
    )
    done += 1
print(f"{done} icons, skipped: {' '.join(skipped)}")
