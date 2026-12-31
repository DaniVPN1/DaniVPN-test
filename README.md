<p align="center">
  <img src="docs/assets/icon.png" width="104" alt="Dani VPN">
</p>

<h1 align="center">Dani VPN</h1>

<p align="center">A fast, simple VPN client for Android, built for users in Iran.</p>

<p align="center"><b>English</b> · <a href="README.fa.md">فارسی</a></p>

## What is Dani VPN?

Dani VPN is an Android VPN / proxy client. It ships with the operator's **Dani VPN** server group
built in (one tap to connect, the fastest server is picked automatically), and it also imports your
own configs: VLESS, VMess, Trojan, Shadowsocks, Hysteria2, WireGuard and OpenVPN (`.ovpn`), plus
subscription links.

## Features

- Built-in, locked **Dani VPN** server group with automatic ping and fastest-server selection
- Import share links, subscriptions, Xray / sing-box JSON, multiple `.ovpn` files at once, and QR codes
- Subscription status on the home screen: days and data left (from the `subscription-userinfo` header),
  turning yellow and red as the plan runs out, with one tap to renew, get support or open the channel
- Expiry reminder notification (at most once a day) when 3 days or less, or under 10% of data, remain
- In-app announcements from the operator
- Protocol filter in the server list
- Iranian sites go direct by default (split routing)
- Noir design by default, with Glass, Bento, Pixel and Classic styles; English and Persian

## Download

Download the APK for your phone from [Releases](https://github.com/DaniVPN1/DaniVPN-test/releases):

| File | For |
|---|---|
| `DaniVPN-<version>-arm64-v8a.apk` | almost every phone from the last ~8 years |
| `DaniVPN-<version>-armeabi-v7a.apk` | older 32-bit phones |
| `DaniVPN-<version>-universal-arm.apk` | if you are not sure |

Android 7.0 or newer. APKs are signed with APK Signature Scheme v1 and v2.

## Support

- Renew / support: [Telegram bot](https://t.me/Dani_VP1N_bot)
- News: [Telegram channel](https://t.me/V2RayConfing7)

## Building

Builds run in GitHub Actions (`.github/workflows/android-release.yml`): push a `v*` tag or run the
workflow manually. Signing keys and the built-in server list are provided as repository secrets and
are never committed.

## Credits and license

Dani VPN is a fork of **[ZedSecure](https://github.com/CluvexStudio/ZedSecure)** by **CluvexStudio**,
and is distributed under the same license, the **GNU Affero General Public License v3.0**
(see [LICENSE](LICENSE)). The original copyright and third-party notices are kept in
[COPYRIGHT](COPYRIGHT) and [NOTICE](NOTICE). The complete source code of this fork is available in
this repository.
