# Flip7 Facebook / Rethink firewall diagnosis

## Current evidence (2026-12-22)

- Flip7 runs Rethink `v0.5.8-284-g018bc9e99` with Firestack `origin/n2` `8c67cc0420fc66836e6bd25c138325bc2f3334de`. VPN is active in DNS+Firewall; logging is on. Facebook UID 10713 is `unmetered-only` with no app firewall block. Its ZeroTier default route points to Pi3 `.194.3`.
- A refresh on scrcpy display 32 changed the visible feed. A brief Pi3 capture saw HTTPS from Flip7 `.194.7`, but headers did not identify Facebook or its UID. Rethink returned no Facebook DNS or connection rows. This neither proves uncached content loaded nor identifies a firewall block.
- Android names Rethink as the always-on VPN; `always_on_vpn_lockdown=0`. Proxy Lockdown is off. Keep Facebook unmetered-only.
- Earlier tests found Facebook IPv6 attempts fail with no IPv6 route, while Termux can reach Facebook over IPv4 with DNS+Firewall active. Neither result proves the firewall is blocking Facebook.
- Source audit: Rethink stores connection rows from Firestack flow callbacks in `TunFlowManager`. We still need a UID-attributed decision for Facebook’s actual request; Pi3 packet headers cannot provide it.

## Earlier useful evidence

- Facebook process logs showed IPv6 `No route to host`, IPv4 `Connection refused`, and DNS NODATA events marked `isBlocked=false`.
- A prior TUN capture saw `graph.facebook.com` DNS and Meta TCP/UDP traffic, but no UID attribution. Rethink logged Meta AI UID 10409, not Facebook UID 10713.
- S6 is not a valid comparison: its Facebook package is a stub with no launcher activity.

## Next step

Capture a Facebook request with Rethink/Firestack UID decisions and correlate them with the app’s socket errors. Facebook remains at 0% until repeated uncached loading works with Firewall active.
