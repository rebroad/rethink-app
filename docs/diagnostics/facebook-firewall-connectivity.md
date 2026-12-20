# Flip7 Facebook / Rethink firewall diagnosis

## Evidence (2026-12-20)

- Flip7 is on validated, unmetered `VILAGALE`, with Rethink in `dns-firewall`, Proxy Lockdown off, and Android Always-on VPN lockdown on. `vpn_management` confirms Rethink is active and non-bypassable; Facebook UID 10713 is included. CLI reports Facebook allowed with `unmetered-only` policy. `rethinkctl logs --package com.facebook.katana` returns `[]` during the failure.
- Controlled A/B with airplane mode on and only Wi-Fi active, leaving lockdown and app policy unchanged: DNS-only loaded story images; DNS+Firewall reproduced Facebook Tigon `errno=111 (Connection refused)`. DNS-only has no IPv4 default route and may let traffic use the underlay, so this does not prove a VPN-routed success.
- Controls work through DNS+Firewall: Chrome loads Facebook's `robots.txt`; Termux gets HTTP 200 over TCP to `157.240.212.1`, with an allowed Rethink flow. Facebook repeatedly connects to Meta IPs but Rethink records no matching flow. The failure appears app-specific and before Rethink's flow callback; exact cause remains unproven.
- Brief verbose Firestack capture found no new Facebook flow; logger was restored to debug (level 2). Older console hits for `graph.facebook.com` / `57.144.62.141` are UID 10399 (`com.instagram.android`), not Facebook UID 10713. Do not treat those as Facebook successes.
- Android logs Facebook TCP attempts on Wi-Fi netId 319 with `err=115` (in progress). Termux successes also show netId 319, so this alone does not prove bypass. Connectivity shows Facebook listening for non-VPN/Wi-Fi networks, but no active request. `cmd connectivity` reports OEM deny chain disabled, Facebook allowed by that chain, and background networking allowed. Samsung exposes no per-socket lockdown decision.
- Android NetStats has Wi-Fi (`type=1`) records for Facebook UID 10713 but no VPN (`type=17`) records; Termux UID 10486 and Instagram UID 10399 do have VPN records. This supports Facebook traffic not entering the VPN, but NetStats uses two-hour buckets and cannot attribute those counters to a single refresh. [Android network types](https://developer.android.com/reference/android/net/ConnectivityManager#TYPE_VPN)
- Source review: Rethink reads Android lockdown state and skips `Builder.allowBypass()` while it is active; its VPN setup does not enable Android lockdown. Earlier `BLOCKED 10713 ...:40` records came from cached/background traffic, not the foreground repro.

## Next step

Determine whether Android lockdown rejects Facebook's socket before it reaches Rethink. A controlled refresh with lockdown temporarily off would discriminate this, but may permit Wi-Fi traffic outside the VPN. The user has been asked for approval; leave lockdown unchanged until approved. Keep Facebook progress at 0% until repeated uncached loads work in DNS+Firewall and its unmetered-only restriction is verified.
