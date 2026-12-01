# VPN Gate Android Client

A lightweight, high-performance multi-protocol Android VPN client powered by [VPN Gate](https://www.vpngate.net/en/) (`vpngate.net`).

## Features

- **Multi-Protocol Support**:
  - **OpenVPN (TCP & UDP)** via embedded `ai.bongotech:bongovpn` (`ics-openvpn`) with on-demand `.ovpn` retrieval from `vpngate.net`
  - **MS-SSTP & SSL-VPN** via integrated pure-Kotlin TLS + PPP + MS-CHAPv2/PAP/CHAP/EAP `VpnService` engine (adapted from MIT-licensed `Open-SSTP-Client`)
  - **IKEv2/IPsec** (Android 11+ `VpnManager`) & **L2TP/IPsec** configuration + bridging support
- **Manual Crawling & State Preservation**:
  - Crawling VPN Gate (`api/iphone/` CSV + `vpngate.net/en/` HTML table + mirror sites) is strictly manual via **Fetch VPN Gate**.
  - Last crawled & custom/edited configurations, active/last connected server, last 5 successful connection history entries, baseline/benchmark metrics, public IP info, and DNS/SNI settings persist across launches.
- **Manual Connect / Disconnect & Persistent Notification Controls**:
  - Connect and disconnect manually from both the app UI and the persistent Android notification actions.
  - Unexpected/automatic drops trigger automatic reconnection with bounded backoff until you manually tap **Disconnect** / **Stop Reconnect**.
- **Auth Failed Recovery & Default Credentials**:
  - Pre-configured with VPN Gate's default `vpn` / `vpn` credentials (editable globally or per configuration).
  - Automatic multi-stage recovery on `"Auth Failed"` responses (credential trimming, `auth-nocache` neutralization, `auth-user-pass` directive fallback, and MS-SSTP protocol fallback).
- **Real Public IP & Geographic Location Card**:
  - Automatically queries IP geolocation APIs after connecting to verify and display the real exit IP, country/city/region, and ISP in a dedicated card.
- **Last 5 Successful Connections History**:
  - Always displays the 5 most recently used configurations that connected successfully for one-tap reconnect or editing.
- **Full Configuration Editor & Manual Multi-Protocol Creation**:
  - Edit any crawled or custom configuration, or manually create configurations across protocols (including `.ovpn` file import).
- **Custom DNS & SNI Spoofing**:
  - Global and per-configuration custom DNS servers (with Cloudflare/Google/Quad9/AdGuard presets) and TLS ClientHello SNI spoofing.
- **Automated Quality Sorting & Benchmarking**:
  - Ranks servers by active VPN sessions and line quality, and benchmarks reachability/latency/retention against your current internet baseline.

## Automated CI/CD APK Builds & Releases

The GitHub Actions workflow (`.github/workflows/build-and-release.yml`) runs unit tests, builds signed Release & Debug APKs, and publishes them to GitHub Releases:
- Checks for `ANDROID_KEYSTORE_BASE64` (along with `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`) in GitHub Actions secrets.
- When present, decodes the Base64 keystore to sign the release `.apk` and enables R8 minification, obfuscation, and resource shrinking.
- When absent, generates a CI signing keystore so builds remain installable and verifiable.
