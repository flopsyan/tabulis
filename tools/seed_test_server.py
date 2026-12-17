#!/usr/bin/env python3
"""Fill an empty local BookStack with test content for Tabulis.

Usage: seed_test_server.py <base-url> <token-id> <token-secret> [extra-pages]
Never point this at a real wiki.
"""
import json
import struct
import sys
import time
import urllib.request
import uuid
import zlib

BASE, TID, TSECRET = sys.argv[1].rstrip("/"), sys.argv[2], sys.argv[3]
EXTRA = int(sys.argv[4]) if len(sys.argv) > 4 else 60


def call(method, path, body=None, files=None):
    headers = {"Authorization": f"Token {TID}:{TSECRET}", "Accept": "application/json"}
    data = None
    if files is not None:
        boundary = uuid.uuid4().hex
        parts = []
        for k, v in (body or {}).items():
            parts.append(f'--{boundary}\r\nContent-Disposition: form-data; name="{k}"\r\n\r\n{v}\r\n'.encode())
        for k, (name, content, mime) in files.items():
            parts.append(f'--{boundary}\r\nContent-Disposition: form-data; name="{k}"; filename="{name}"\r\nContent-Type: {mime}\r\n\r\n'.encode() + content + b"\r\n")
        parts.append(f"--{boundary}--\r\n".encode())
        data = b"".join(parts)
        headers["Content-Type"] = f"multipart/form-data; boundary={boundary}"
    elif body is not None:
        data = json.dumps(body).encode()
        headers["Content-Type"] = "application/json"
    for attempt in range(5):
        req = urllib.request.Request(BASE + "/api/" + path, data=data, method=method, headers=headers)
        try:
            with urllib.request.urlopen(req) as r:
                raw = r.read()
                return json.loads(raw) if raw else None
        except urllib.error.HTTPError as e:
            if e.code == 429:
                time.sleep(int(e.headers.get("Retry-After", "10")) + 1)
                continue
            sys.exit(f"{method} {path}: {e.code} {e.read()[:500]!r}")
    sys.exit(f"{method} {path}: still rate limited")


def png(w, h, rgb):
    raw = b"".join(b"\x00" + bytes(rgb) * w for _ in range(h))
    chunk = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d))
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b"")


linux = call("POST", "books", {"name": "Linux Server", "description_html": "<p>Anleitungen für die <strong>Debian</strong>-VMs.</p>", "tags": [{"name": "Bereich", "value": "Homelab"}]})
netz = call("POST", "books", {"name": "Netzwerk", "description": "VLANs, DNS und WireGuard."})
rezepte = call("POST", "books", {"name": "Rezepte", "description": "Was gekocht wird."})
lose = call("POST", "books", {"name": "Buch ohne Regal"})
call("POST", "shelves", {"name": "Server", "description": "Alles rund um den Server.", "books": [linux["id"], netz["id"]]})
call("POST", "shelves", {"name": "Persönlich", "books": [rezepte["id"]]})

anl = call("POST", "chapters", {"book_id": linux["id"], "name": "Anleitungen", "description": "Schritt für Schritt."})
klein = call("POST", "chapters", {"book_id": linux["id"], "name": "Kleinigkeiten"})

md = call("POST", "pages", {"chapter_id": anl["id"], "name": "Docker installieren", "markdown": """# Docker installieren

Kurze Anleitung für **Debian 13**. Siehe auch [Netzwerk](%s/books/netzwerk).

## Voraussetzungen

- Ein Benutzer mit `sudo`
- Internetzugang
  - auch über einen Proxy

1. Paketquellen aktualisieren
2. Docker installieren
3. Testen

```bash
sudo apt update
sudo apt install docker.io
docker run --rm hello-world
```

| Dienst | Port | Öffentlich |
|---|---|---|
| BookStack | 6875 | nein |
| Keycloak | 8080 | ja |

> Zitat: Erst lesen, dann tippen.

<p class="callout info">Der Daemon startet nach der Installation von selbst.</p>

<p class="callout warning">Nicht als root arbeiten.</p>

- [x] Installiert
- [ ] Getestet

Text mit ~~durchgestrichen~~ und *kursiv*.
""" % BASE, "tags": [{"name": "OS", "value": "Debian"}, {"name": "Status", "value": "fertig"}]})

img = call("POST", "image-gallery", {"type": "gallery", "uploaded_to": md["id"], "name": "diagramm.png"}, {"image": ("diagramm.png", png(640, 360, (32, 110, 167)), "image/png")})
call("PUT", f"pages/{md['id']}", {"markdown": call("GET", f"pages/{md['id']}")["markdown"] + "\n\n## Bild\n\n" + img["content"]["markdown"] + "\n"})

wys = call("POST", "pages", {"chapter_id": anl["id"], "name": "Backups einrichten", "html": """
<h2>Überblick</h2>
<p>Jeder Dienst bekommt ein <strong>tägliches</strong> Backup. Details stehen in <a href="%s/books/linux-server/page/docker-installieren">Docker installieren</a>.</p>
<p class="callout success">Vaultwarden ist schon eingerichtet.</p>
<p class="callout danger">Nie das laufende Datenverzeichnis einer Datenbank kopieren.</p>
<h3>Datenbanken</h3>
<ol><li>Dump erstellen</li><li>Auf das NAS kopieren</li><li>Alte Dumps löschen</li></ol>
<pre><code class="language-bash">mysqldump --single-transaction bookstack &gt; bookstack.sql</code></pre>
<details><summary>Warum kein Kopieren?</summary><p>Weil die Dateien mitten im Schreiben sein können.</p></details>
<table><thead><tr><th>Dienst</th><th>Methode</th></tr></thead><tbody><tr><td>Gitea</td><td>gitea dump</td></tr><tr><td>Keycloak</td><td>pg_dump</td></tr></tbody></table>
<blockquote><p>Ein Backup, das nie zurückgespielt wurde, ist keins.</p></blockquote>
<p>Inline <code>code</code>, <em>kursiv</em>, <u>unterstrichen</u>, <s>durch</s>, H<sub>2</sub>O und x<sup>2</sup>.</p>
<hr>
<ul><li>Punkt eins<ul><li>Unterpunkt</li></ul></li><li>Punkt zwei</li></ul>
""" % BASE})

call("POST", "pages", {"chapter_id": klein["id"], "name": "Langer Artikel", "html": "".join(f"<h2>Abschnitt {i}</h2>" + "".join(f"<p>Absatz {i}.{j}: Lorem ipsum dolor sit amet, consectetur adipiscing elit, sed do eiusmod tempor.</p>" for j in range(6)) for i in range(1, 16))})
call("POST", "pages", {"book_id": linux["id"], "name": "Seite ohne Kapitel", "markdown": "Eine Seite direkt im Buch.\n\nLink auf die [Backups](%s/link/%d)." % (BASE, wys["id"])})
call("POST", "pages", {"book_id": netz["id"], "name": "WireGuard", "markdown": "## Peer anlegen\n\n```ini\n[Peer]\nPublicKey = abc\nAllowedIPs = 10.0.0.2/32\n```\n"})
call("POST", "pages", {"book_id": rezepte["id"], "name": "Pfannkuchen", "html": "<ul><li>250 g Mehl</li><li>3 Eier</li><li>500 ml Milch</li></ul><p>Alles verrühren und ausbacken.</p>"})
call("POST", "pages", {"book_id": lose["id"], "name": "Allein", "markdown": "Nur eine Seite."})

call("POST", "attachments", {"name": "Notizen.txt", "uploaded_to": md["id"]}, {"file": ("notizen.txt", "Eine Textdatei.\n".encode(), "text/plain")})
call("POST", "attachments", {"name": "Docker-Doku", "uploaded_to": md["id"], "link": "https://docs.docker.com"})
c = call("POST", "comments", {"page_id": md["id"], "html": "<p>Muss ich noch testen.</p>"})
call("POST", "comments", {"page_id": md["id"], "reply_to": c["local_id"], "html": "<p>Ist getestet.</p>"})

if EXTRA:
    bulk = call("POST", "books", {"name": "Massentest", "description": f"{EXTRA} Seiten für den Sync."})
    chap = None
    for i in range(EXTRA):
        if i % 20 == 0:
            chap = call("POST", "chapters", {"book_id": bulk["id"], "name": f"Teil {i // 20 + 1}"})
        call("POST", "pages", {"chapter_id": chap["id"], "name": f"Seite {i + 1}", "markdown": f"# Seite {i + 1}\n\nInhalt Nummer {i + 1} mit dem Suchwort zebra{i}."})
print("seeded")
