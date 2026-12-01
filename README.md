# VPN Gate Android Client

An Android OpenVPN client built with Jetpack Compose and Material 3 that operates directly from live server data published on the [VPN Gate](https://www.vpngate.net/en/) website.

## Features

1. **Live VPN Gate Configuration Retrieval**
   - Fetches the live CSV feed (`https://www.vpngate.net/api/iphone/`), with automatic fallback to HTTP and VPN Gate mirror sites parsed from `https://www.vpngate.net/en/sites.aspx`.
   - Parses all 15 server fields via an RFC-4180 CSV parser and decodes each server's embedded Base64 `.ovpn` profile (`OpenVPN_ConfigData_Base64`).
2. **Site-Derived Default Credentials**
   - Automatically retrieves/sets the default VPN Gate username and password (`vpn` / `vpn`) per the instructions on `vpngate.net`, while allowing optional user customization and one-tap reset to site defaults.
3. **Initial Sorting by Active VPN Sessions & Line Quality**
   - Immediately ranks retrieved relays by active VPN session count (`NumVpnSessions`) and line quality (`Speed`, `Ping`, and `Score`).
4. **Baseline & Server Benchmarking Against Your Connection**
   - Measures the user's current internet connection quality (median latency, jitter, download throughput in Mbps, packet success rate, and network transport type).
   - Concurrently probes top relay endpoints from the user's device and benchmarks each server against the baseline (latency overhead vs. user baseline, jitter, packet loss, estimated effective throughput, and speed retention %).
   - Also supports benchmarking an active connected VPN tunnel directly against the pre-VPN baseline.
5. **Interactive Selection & One-Tap OpenVPN Connection**
   - Presents the ranked list with search, protocol (`TCP`/`UDP`), country, reachability filters, and multiple sort modes (`Best Benchmark`, `Sessions & Quality`, `Lowest Ping`, `Fastest Speed`, `Most Sessions`).
   - Connects directly to any selected configuration via Android `VpnService` powered by `ai.bongotech:bongovpn` (built on `ics-openvpn`).

## Build & GitHub Releases CI/CD

The GitHub Actions workflow at `.github/workflows/build-and-release.yml`:
- Runs unit tests (`gradle testDebugUnitTest`)
- Builds and signs the release and debug `.apk` files (`gradle assembleRelease assembleDebug`)
- Uploads APK artifacts and publishes the `.apk` files (with `SHA256SUMS.txt`) to **GitHub Releases** on version tags (`v*`), pushes to `main`, or manual `workflow_dispatch`.
