#!/usr/bin/env python3
"""Packs the operator's built-in servers into one AES-256-GCM blob for the APK.

usage: seal-builtin.py <dir with .ovpn / .txt files> <out servers.bin>
Prints DANI_BK1=... and DANI_BK2=... (the two key shares) on stdout; the build bakes them
into BuildConfig. Blob layout: 12-byte nonce || ciphertext+tag, AAD "dani-builtin-v1".
Plaintext is JSON: [{"n": display name, "c": config text}, ...].
"""
import base64, json, os, sys
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

src, out = sys.argv[1], sys.argv[2]
items = []
for root, _, files in os.walk(src):
    for f in sorted(files):
        path = os.path.join(root, f)
        if f.lower().endswith('.ovpn'):
            items.append({"n": f[:-5], "c": open(path, encoding='utf-8', errors='replace').read()})
        elif f.lower().endswith('.txt'):
            for line in open(path, encoding='utf-8', errors='replace'):
                line = line.strip()
                if line and not line.startswith('#'):
                    items.append({"n": "", "c": line})
items.sort(key=lambda it: it["n"])
key = AESGCM.generate_key(bit_length=256)
share1 = os.urandom(32)
share2 = bytes(a ^ b for a, b in zip(key, share1))[::-1]
nonce = os.urandom(12)
blob = nonce + AESGCM(key).encrypt(nonce, json.dumps(items, ensure_ascii=False).encode('utf-8'), b"dani-builtin-v1")
open(out, 'wb').write(blob)
print("DANI_BK1=" + base64.b64encode(share1).decode())
print("DANI_BK2=" + base64.b64encode(share2).decode())
print(f"sealed {len(items)} built-in servers", file=sys.stderr)
