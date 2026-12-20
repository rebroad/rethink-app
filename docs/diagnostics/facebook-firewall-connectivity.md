# Flip7 Facebook / Rethink firewall diagnosis

## Current evidence (2026-12-20)

- Flip7 is on validated, unmetered `VILAGALE`. Rethink is in DNS+Firewall mode with VPN active, Proxy Lockdown off, IP version `auto`, and no Pi3 route.
- Facebook UID 10713 is allowed, `unmetered-only`, and has no per-app firewall rule. **Block any app not in use** is off (count 0). Android routes UID 10713 through `tun1`; the VPN is non-bypassable and its UID ranges include both Facebook (10713) and Termux (10486).
- Android's tracked default for Facebook remains Rethink's VPN. The current connectivity dump shows Wi-Fi/`NOT_VPN` listeners but no explicit active network request; the listeners do not prove socket bypass.
- Rethink's stored `allow_bypass` preference is `false`. Restarting the VPN and launching Facebook again did not help: Android logcat reports system DNS `No address associated with hostname` and Tigon TCP `Connection refused` (`errno 111`), while Rethink still records no DNS or connection flow for UID 10713.
- Facebook attempts Meta addresses including `57.144.62.8` on ports 80, 443, and 5222. The Android connectivity dump shows the VPN active as default and Facebook UID 10713 included in its ranges; its Wi-Fi/`NOT_VPN` listeners do not prove socket bypass.
- Positive control after the VPN restart: Termux's `curl -I https://www.facebook.com` returns HTTP/2 200, and Rethink records its DNS and allowed connection. Earlier, Termux also established TCP to `57.144.62.8` on 80, 443, and 5222; HTTP/TLS on `.8` closed without a response, so that proves TCP reachability, not a valid web service there.
- Fresh foreground repro on 20 Dec: Facebook remains on cached feed content; logcat repeatedly reports system resolver `No address associated with hostname` and Tigon `Connection refused`. `rethinkctl logs --package com.facebook.katana` is still empty. Android reports UID 10713 foreground with effective network block `NONE`; the default VPN is active, non-bypassable, and includes the UID.
- During a 12-second very-verbose capture and refresh, no Rethink console record matched UID 10713 and its Android UID byte/packet counters did not change. Android global HTTP/PAC proxy settings are empty and Proxy Lockdown is off. The cause remains unresolved.
- Same-session positive control: Termux resolves `www.facebook.com`, gets HTTP/2 200, and Rethink records its DNS and connection. Meta AI also produces successful DNS/TCP records. Thus Wi-Fi and the shared Rethink DNS+Firewall path work. Earlier Android `BLOCKED 10713 ...:40` records were while Facebook was cached/background after the scrcpy client crash; they do not explain this foreground failure.
- DNS-only fresh launches also showed resolver errors. With Rethink stopped, a fresh Facebook launch showed no matching errors in a 12-second capture; the visible feed changed to older posts, so that did not prove a fresh server response.
- Messenger UID 10627 and Instagram UID 10399 produce their own Meta DNS/flow records. Do not attribute these to Facebook.
- Both phones report Rethink `v0.5.8-197-gdc5fc57ac` (`dc5fc57ac85ae405fa36197314c2220cb88409da`). Current source differs from that revision only in `GOAL.md` and diagnostics docs, so the installed Rethink code is current. Host paired-wireless ADB works; the currently selected ADB server does not expose USB.

## Next step

Identify why foreground Facebook UID 10713's DNS and socket attempts do not appear in Rethink while Termux and Meta AI traffic do, despite the active non-bypassable VPN and effective Android network block `NONE`. Keep progress at 0% until repeated uncached Facebook loads succeed in DNS+Firewall mode; then verify the unmetered-only restriction still blocks metered networks.
