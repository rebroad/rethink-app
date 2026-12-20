# Flip7 Facebook / Rethink firewall diagnosis

## Current evidence (2026-12-20)

- Flip7 is on validated, unmetered `VILAGALE`; Rethink DNS+Firewall VPN is active, Proxy Lockdown is off, IP version is `auto`, and there is no Pi3 route. Facebook UID 10713 is `unmetered-only`, has no per-app firewall rule, and is included in the non-bypassable VPN. Its stored `allow_bypass` value is `false`.
- Foreground Facebook stays on cached feed content. Android logcat reports resolver `No address associated with hostname` and Tigon TCP `Connection refused`. Rethink has no Facebook DNS/connection logs or console records for UID 10713; its UID byte/packet counters did not move during refresh. Android shows UID 10713 foreground with effective network block `NONE`; global HTTP/PAC proxy settings are empty.
- Android's tracked default for Facebook is the VPN. Its Wi-Fi/`NOT_VPN` callbacks are listeners only; no explicit active network request appears in the current dump, and the listeners do not prove socket bypass.
- Correct virtual-display repro uses logical display 117 (107 is only part of its unique ID). A force-stop/relaunch displayed cached feed; refresh still produced resolver `No address associated with hostname` and Tigon `Connection refused`, without proving new content loaded. Android logs Facebook UID 10713 TCP connects to Meta IPs on Wi-Fi netId 319, but Rethink has no Facebook flow. In the same session Termux gets HTTP/2 200 and Rethink records it; Meta AI also has successful DNS/TCP records. VPN netId 367 is default, non-bypassable, and includes UID 10713. Facebook's `NOT_VPN` requests are listeners, not active requests; Rethink's `allowBypass` preference is off. The netId mismatch needs explanation and does not alone prove payload bypass.
- Earlier `BLOCKED 10713 ...:40` entries were recorded while Facebook was cached/background after a scrcpy crash, not during the foreground repro.
- DNS-only launches also showed resolver errors. The earlier Rethink-stopped attempt was inconclusive: no matching error appeared in 12 seconds, but the visible feed change did not prove a fresh response. Messenger UID 10627 and Instagram UID 10399 produce separate Meta traffic; do not attribute it to Facebook.
- Both phones report Rethink `v0.5.8-197-gdc5fc57ac` (`dc5fc57ac85ae405fa36197314c2220cb88409da`). Current source differs from that revision only in `GOAL.md` and diagnostics docs, so the installed Rethink code is current. Paired-wireless ADB works; the selected ADB server does not expose USB.

## Next step

Identify why foreground Facebook UID 10713's DNS and socket attempts do not appear in Rethink while Termux and Meta AI traffic do, despite the active non-bypassable VPN and effective Android network block `NONE`; resolve the Wi-Fi netId 319 versus VPN netId 367 discrepancy. Keep progress at 0% until repeated uncached Facebook loads succeed in DNS+Firewall mode; then verify the unmetered-only restriction still blocks metered networks.
