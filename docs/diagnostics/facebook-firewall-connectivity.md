# Flip7 Facebook / Rethink firewall diagnosis

## Current evidence (2026-12-20)

- Flip7 is on unmetered `VILAGALE` Wi-Fi. Rethink is in `dns-firewall`, VPN active, Proxy Lockdown off, and Pi3 routing is not involved.
- Facebook UID 10713 is `unmetered-only`, allowed, with no app firewall rule. Android reported effective network policy `NONE` while Facebook was foreground.
- Host ADB: Flip7 paired Wi-Fi `10.1.20.72:41235` and USB `R5CY92SPL0K` work; s6 USB `0216028096231403` works. The old `.192` ADB ports are offline.
- Current app logcat repeatedly reports `UnknownHostException` for `www.facebook.com`. `rethinkctl logs --package com.facebook.katana` still returns no rows; a virtual-display launch showed the existing feed, but a fresh fetch was not verified.
- Android marks Wi-Fi `VALIDATED` and `NOT_METERED`. Termux `curl -I https://www.facebook.com/` returned HTTP 200 in Firewall+DNS mode; this is not a Facebook UID test.
- Android Private DNS A/B: global mode and specifier were originally unset (`null`). With DNS+Firewall, Facebook UID 10713 allowed/unmetered-only, and Wi-Fi unchanged, a virtual-display refresh still produced repeated `getaddrinfo(): No address associated with hostname` and Tigon `Connection refused`; the same feed remained visible. Private DNS mode was restored to unset. This does not support Private DNS as the cause.
- Rethink has blocked DNS-UID 1051 attempts to `10.111.222.3:853` under `Private DNS`; the app code intentionally blocks DoT to its VPN resolver, which serves plain DNS. Those records predate the observed Facebook errors, so causality is unproven. No `background data blocked` records were found.
- No Facebook-specific block or destination to allow has been identified. Do not add a guessed rule. Termux’s TCP and HTTP/3 requests to `graph.facebook.com` returned HTTP 400 while `example.com` returned HTTP 200; this only proves Termux connectivity.
- Facebook’s earlier Firewall-mode refreshes stalled, but had no Facebook UID 10713 Rethink records. Do not attribute Instagram UID 10399 or `com.facebook.stella` UID 10409 Meta flows to Facebook.
- Both phones now run `v0.5.8-197-gdc5fc57ac` (backend commit `dc5fc57ac85ae405fa36197314c2220cb88409da`). Only documentation commits followed the app code used in the test above; the failure has not yet been retested after installation.

## Test history

| Test | Result |
| --- | --- |
| DNS-only Facebook view | Feed and stories visible. |
| Firewall / DNS+Firewall earlier refreshes | Stalled or Stories error; no Facebook UID flow records. |
| Cache cleared in Android Settings, then DNS-only | Feed and stories visible; not a controlled uncached request because app data remains. |
| Cache 0 B, DNS+Firewall fresh launch | Feed and stories visible; refresh and new network fetch not verified; CLI log query empty. |
| Termux TCP and HTTP/3 controls | Facebook Graph endpoint returned HTTP 400; generic HTTPS succeeded. Not a Facebook UID test. |
| Latest Termux HTTPS control | `www.facebook.com` returned HTTP 200; Facebook app still reports `UnknownHostException`. Not a Facebook UID test. |
| Android Private DNS off control | Feed content and UID counters changed; no recent resolver exception, but no Rethink Facebook row and a fresh fetch is unproven. Original setting restored. |
| Repeated Private DNS off refresh | A forced virtual-display refresh still logged resolver failures and `Connection refused`; posts stayed unchanged. Rethink had no UID 10713 console or connection record. Original unset setting restored. |
| Facebook DNS logcat | Repeated `UnknownHostException` for `www.facebook.com`; no matching Facebook Rethink flow row. |
| Rethink Private DNS blocks | DNS UID 1051 to `10.111.222.3:853` was blocked; older than current app errors, so causal link remains unverified. |
| Booking.com and Messenger controls | Other UIDs produced allowed Rethink flows; this does not prove Facebook’s path. |

## Next step

Trace why Facebook UID 10713 reports DNS/socket failures while the active VPN includes that UID but Rethink records no Facebook DNS or connection flow. Do not add a guessed allow rule. Keep Facebook progress at 0% until repeated uncached Firewall-mode loads pass; also verify the unmetered-only restriction still blocks metered networks.
