# Flip7 Facebook / Rethink firewall diagnosis

## Current evidence (2026-12-20)

- Flip7 is on validated, unmetered `VILAGALE` Wi-Fi. Rethink is in `dns-firewall`, VPN active, Proxy Lockdown off, and Pi3 routing is not involved.
- Facebook UID 10713 is allowed with `unmetered-only` policy and no app firewall rule. The active VPN UID range includes 10713.
- In a fresh DNS+Firewall refresh, Android reported `getaddrinfo(): No address associated with hostname` and Tigon `Connection refused`. `rethinkctl logs --package com.facebook.katana` returned no rows.
- Setting Android Private DNS to `off` removed `UsePrivateDns` from Wi-Fi state, but the same DNS+Firewall refresh still failed. The original unset mode and specifier were restored.
- Same-session DNS-only control on unchanged Wi-Fi showed additional feed content and no new resolver/socket errors in the captured log window. Cached content remains possible, so a successful fresh fetch is unproven. DNS+Firewall was restored.
- Host ADB works over USB (`R5CY92SPL0K`) and paired wireless (`10.1.20.72:41235`). The user reports paired localhost ADB also works on Flip7.
- Rethink has older blocked DNS-UID 1051 attempts to `10.111.222.3:853` under `Private DNS`; these predate the Facebook failures, so causality is unproven. No Facebook-specific blocked destination or justified allow rule has been identified.
- Termux HTTPS to `www.facebook.com` returned HTTP 200 in Firewall+DNS mode; this is not a Facebook UID test. Do not attribute Instagram UID 10399 or `com.facebook.stella` UID 10409 flows to Facebook.
- Flip7 runs `v0.5.8-197-gdc5fc57ac` (backend commit `dc5fc57ac85ae405fa36197314c2220cb88409da`); the failure was reproduced on this build.

## Test history

| Test | Result |
| --- | --- |
| DNS-only view | Feed/stories visible; earlier access reported working. Fresh fetch not established. |
| Firewall / DNS+Firewall refreshes | Stalled; latest test logged resolver failure and refused sockets, with no Facebook Rethink flow row. |
| Private DNS forced off, DNS+Firewall | Same failure; original unset setting restored. |
| Same-session DNS-only control | Additional feed content appeared with no new resolver/socket errors; cache may explain it. |
| Termux HTTPS control | Facebook site HTTP 200; not an app UID test. |
| Booking.com and Messenger | Other UIDs had allowed flows; not proof of Facebook’s path. |

## Next step

Trace why DNS+Firewall fails while the same-session DNS-only control did not show resolver errors, and why no Facebook DNS or connection flow is recorded despite UID 10713 being included in the active VPN. Do not add a guessed rule. Keep Facebook progress at 0% until repeated uncached Firewall-mode loads pass; then verify the unmetered-only restriction still blocks metered networks.
