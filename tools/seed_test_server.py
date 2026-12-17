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


linux = call("POST", "books", {"name": "Linux Servers", "description_html": "<p>Guides for the <strong>Debian</strong> VMs.</p>", "tags": [{"name": "Area", "value": "Homelab"}]})
net = call("POST", "books", {"name": "Networking", "description": "VLANs, DNS and WireGuard."})
recipes = call("POST", "books", {"name": "Recipes", "description": "What gets cooked at home."})
loose = call("POST", "books", {"name": "Loose Notes"})
call("POST", "shelves", {"name": "Homelab", "description": "Everything around the servers.", "books": [linux["id"], net["id"]]})
call("POST", "shelves", {"name": "Personal", "books": [recipes["id"]]})

guides = call("POST", "chapters", {"book_id": linux["id"], "name": "Guides", "description": "Step by step."})
snippets = call("POST", "chapters", {"book_id": linux["id"], "name": "Snippets"})

call("POST", "pages", {"chapter_id": snippets["id"], "name": "A Long Article", "html": "".join(f"<h2>Section {i}</h2>" + "".join(f"<p>Paragraph {i}.{j}: Lorem ipsum dolor sit amet, consectetur adipiscing elit, sed do eiusmod tempor.</p>" for j in range(6)) for i in range(1, 16))})
call("POST", "pages", {"book_id": recipes["id"], "name": "Pancakes", "html": "<ul><li>250 g flour</li><li>3 eggs</li><li>500 ml milk</li></ul><p>Whisk everything and fry in a hot pan.</p>"})
call("POST", "pages", {"book_id": loose["id"], "name": "Alone", "markdown": "Just one page."})
call("POST", "pages", {"book_id": net["id"], "name": "WireGuard", "markdown": "## Add a peer\n\n```ini\n[Peer]\nPublicKey = abc\nAllowedIPs = 10.0.0.2/32\n```\n"})

md = call("POST", "pages", {"chapter_id": guides["id"], "name": "Install Docker", "markdown": """# Install Docker

A short guide for **Debian 13**. See also [Networking](%s/books/networking).

## Requirements

- A user with `sudo`
- Internet access
  - a proxy works too

1. Update the package lists
2. Install Docker
3. Test it

```bash
sudo apt update
sudo apt install docker.io
docker run --rm hello-world
```

| Service | Port | Public |
|---|---|---|
| BookStack | 6875 | no |
| Keycloak | 8080 | yes |

> Read first, then type.

<p class="callout info">The daemon starts on its own after the install.</p>

<p class="callout warning">Do not work as root.</p>

- [x] Installed
- [ ] Tested

Text with ~~strikethrough~~ and *italics*.
""" % BASE, "tags": [{"name": "OS", "value": "Debian"}, {"name": "Status", "value": "done"}]})

img = call("POST", "image-gallery", {"type": "gallery", "uploaded_to": md["id"], "name": "diagram.png"}, {"image": ("diagram.png", png(640, 360, (32, 110, 167)), "image/png")})
call("PUT", f"pages/{md['id']}", {"markdown": call("GET", f"pages/{md['id']}")["markdown"] + "\n\n## Diagram\n\n" + img["content"]["markdown"] + "\n"})

wys = call("POST", "pages", {"chapter_id": guides["id"], "name": "Set Up Backups", "html": """
<h2>Overview</h2>
<p>Every service gets a <strong>daily</strong> backup. The details are in <a href="%s/books/linux-servers/page/install-docker">Install Docker</a>.</p>
<p class="callout success">Vaultwarden is already set up.</p>
<p class="callout danger">Never copy a running database's data directory.</p>
<h3>Databases</h3>
<ol><li>Create a dump</li><li>Copy it to the NAS</li><li>Delete old dumps</li></ol>
<pre><code class="language-bash">mysqldump --single-transaction bookstack &gt; bookstack.sql</code></pre>
<details><summary>Why not just copy?</summary><p>Because the files may be in the middle of a write.</p></details>
<table><thead><tr><th>Service</th><th>Method</th></tr></thead><tbody><tr><td>Gitea</td><td>gitea dump</td></tr><tr><td>Keycloak</td><td>pg_dump</td></tr></tbody></table>
<blockquote><p>A backup that was never restored is no backup.</p></blockquote>
<p>Inline <code>code</code>, <em>italics</em>, <u>underlined</u>, <s>struck</s>, H<sub>2</sub>O and x<sup>2</sup>.</p>
<hr>
<ul><li>Point one<ul><li>Sub point</li></ul></li><li>Point two</li></ul>
""" % BASE})

call("POST", "pages", {"book_id": linux["id"], "name": "Page Without a Chapter", "markdown": "A page directly in the book.\n\nA link to the [backups](%s/link/%d)." % (BASE, wys["id"])})

call("POST", "attachments", {"name": "Notes.txt", "uploaded_to": md["id"]}, {"file": ("notes.txt", "A text file.\n".encode(), "text/plain")})
call("POST", "attachments", {"name": "Docker docs", "uploaded_to": md["id"], "link": "https://docs.docker.com"})
c = call("POST", "comments", {"page_id": md["id"], "html": "<p>Still needs testing.</p>"})
call("POST", "comments", {"page_id": md["id"], "reply_to": c["local_id"], "html": "<p>Tested now.</p>"})

if EXTRA:
    bulk = call("POST", "books", {"name": "Bulk Test", "description": f"{EXTRA} pages for the sync."})
    chap = None
    for i in range(EXTRA):
        if i % 20 == 0:
            chap = call("POST", "chapters", {"book_id": bulk["id"], "name": f"Part {i // 20 + 1}"})
        call("POST", "pages", {"chapter_id": chap["id"], "name": f"Page {i + 1}", "markdown": f"# Page {i + 1}\n\nContent number {i + 1} with the search word zebra{i}."})
print("seeded")
