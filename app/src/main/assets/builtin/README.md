# Built-in "Dani VPN" servers

Files in this folder are imported on every launch into the locked **Dani VPN** group
(users cannot edit, delete, share or export them).

* `*.ovpn` – OpenVPN profiles. The display name is the file name without `.ovpn`
  (or the name given in `names.txt`). Inline `<auth-user-pass>` credentials are used
  automatically, so the user is never asked for a username/password.
* `builtin_configs.txt` – share links (vless://, vmess://, trojan://, ss://, hy2://, …), one per line.
* `names.txt` (optional, written by CI) – `file.ovpn<TAB>Display name` per line.

**Never commit real .ovpn files here** (the repository is public). CI fills this folder from the
`BUILTIN_OVPN_ZIP_B64` Actions secret (base64 of a .tar.xz or .zip of the .ovpn files).
Operator subscription links go in `BrandConfig.BUILTIN_SUBSCRIPTIONS`.
