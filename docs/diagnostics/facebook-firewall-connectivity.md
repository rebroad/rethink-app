# Flip7 Facebook / Rethink firewall diagnosis

## Current evidence (2026-12-20)

- Flip7 is on unmetered `VILAGALE` Wi-Fi. Rethink is in `dns-firewall`, VPN active, Proxy Lockdown off, and Pi3 routing is not involved.
- Facebook UID 10713 is `unmetered-only`, allowed, with no app firewall rule. Android reported effective network policy `NONE` while Facebook was foreground.
- Host ADB is paired at `10.1.20.72:41235`; `.192.7:5555` is offline. Use the paired endpoint; USB remains fallback.
- Current app logcat repeatedly reports `UnknownHostException` for `www.facebook.com`. `rethinkctl logs --package com.facebook.katana` still returns no rows; a virtual-display launch showed the existing feed, but a fresh fetch was not verified.
- Android marks Wi-Fi `VALIDATED` and `NOT_METERED`. Termux `curl -I https://www.facebook.com/` returned HTTP 200 in Firewall+DNS mode; this is not a Facebook UID test.
- Reversible Android Private DNS control: the original global value was unset (`null`); it was set to `off` briefly with Firewall+DNS and the Facebook unmetered-only policy unchanged. The feed showed different content and UID netstats rose from 2268 to 2322 bytes; no recent `UnknownHostException` appeared, but the fetch may still be cached and Rethink logged no Facebook row. The original setting was restored.
- Rethink has blocked DNS-UID 1051 attempts to `10.111.222.3:853` under `Private DNS`; the app code intentionally blocks DoT to its VPN resolver, which serves plain DNS. Those records predate the observed Facebook errors, so causality is unproven. No `background data blocked` records were found.
- No Facebook-specific block or destination to allow has been identified. Do not add a guessed rule. Termux’s TCP and HTTP/3 requests to `graph.facebook.com` returned HTTP 400 while `example.com` returned HTTP 200; this only proves Termux connectivity.
- Facebook’s earlier Firewall-mode refreshes stalled, but had no Facebook UID 10713 Rethink records. Do not attribute Instagram UID 10399 or `com.facebook.stella` UID 10409 Meta flows to Facebook.
- Installed Rethink: Flip7 `v0.5.8-192-g1d93000e4`; s6 `v0.5.8-161-g2763da99f`. Flip7’s app source is current; the source HEAD is one documentation commit ahead. s6 remains behind.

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
| Facebook DNS logcat | Repeated `UnknownHostException` for `www.facebook.com`; no matching Facebook Rethink flow row. |
| Rethink Private DNS blocks | DNS UID 1051 to `10.111.222.3:853` was blocked; older than current app errors, so causal link remains unverified. |
| Booking.com and Messenger controls | Other UIDs produced allowed Rethink flows; this does not prove Facebook’s path. |

## Next step

Capture a verified Facebook refresh with DNS+Firewall active and correlate its UID 10713 requests against Rethink/Firestack records. Keep Facebook progress at 0% until repeated uncached Firewall-mode loads pass; also verify the unmetered-only restriction still blocks metered networks.
