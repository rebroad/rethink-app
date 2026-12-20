# Flip7 Facebook / Rethink firewall diagnosis

## Current evidence (2026-12-20)

- Flip7 is on unmetered `VILAGALE` Wi-Fi. Rethink is in `dns-firewall`, VPN active, Proxy Lockdown off, and Pi3 routing is not involved.
- Facebook UID 10713 is `unmetered-only`, allowed, with no app firewall rule. Android reported effective network policy `NONE` while Facebook was foreground.
- Host ADB is paired at `10.1.20.72:41235`; `.192.7:5555` is offline. Use the paired endpoint; USB remains fallback.
- Android Settings showed Facebook cache at 0 B with app data retained at 0.95 GB. A DNS-only view showed feed and stories. After restoring DNS+Firewall, a fresh Facebook launch also showed feed and stories. This does not prove a network refresh: app data remains, the refresh gesture was not verified, and `rethinkctl logs --package com.facebook.katana` returned no rows.
- No Facebook-specific block or destination to allow has been identified. Do not add a guessed rule. Termux’s TCP and HTTP/3 requests to `graph.facebook.com` returned HTTP 400 while `example.com` returned HTTP 200; this only proves Termux connectivity.
- Facebook’s earlier Firewall-mode refreshes stalled, but had no Facebook UID 10713 Rethink records. Do not attribute Instagram UID 10399 or `com.facebook.stella` UID 10409 Meta flows to Facebook.
- Installed Rethink: `v0.5.8-164-g57e306401`; Firestack AAR source: `origin/n2` commit `5a24e027`.

## Test history

| Test | Result |
| --- | --- |
| DNS-only Facebook view | Feed and stories visible. |
| Firewall / DNS+Firewall earlier refreshes | Stalled or Stories error; no Facebook UID flow records. |
| Cache cleared in Android Settings, then DNS-only | Feed and stories visible; not a controlled uncached request because app data remains. |
| Cache 0 B, DNS+Firewall fresh launch | Feed and stories visible; refresh and new network fetch not verified; CLI log query empty. |
| Termux TCP and HTTP/3 controls | Facebook Graph endpoint returned HTTP 400; generic HTTPS succeeded. Not a Facebook UID test. |
| Booking.com and Messenger controls | Other UIDs produced allowed Rethink flows; this does not prove Facebook’s path. |

## Next step

Capture a verified Facebook refresh with DNS+Firewall active and correlate its UID 10713 requests against Rethink/Firestack records. Keep Facebook progress at 0% until repeated uncached Firewall-mode loads pass; also verify the unmetered-only restriction still blocks metered networks.
