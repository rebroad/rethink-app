# Flip7 Facebook / Rethink diagnosis

## Current state (2026-12-22)

- Flip7 has Rethink `v0.5.8-297-gcca901b57`, built with Firestack `origin/n2` commit `8c67cc0420fc66836e6bd25c138325bc2f3334de`. Rethink is active in DNS+Firewall; `modest_henry` advertises the Pi3 default route. Wi-Fi `VILAGALE` is unmetered.
- Facebook UID 10713 is allowed, `unmetered-only`, and has no Rethink firewall block. Android VPN lockdown and Rethink Proxy Lockdown are off. VPN netId 140 covers UID 10713 and has an IPv4 default route on `tun0`; Wi-Fi netId 134 is underneath. `ip route get 157.240.212.1 uid 10713` and the same lookup for Termux UID 10486 both select `tun0` (table 1133). This confirms the kernel's default UID route, but not a socket explicitly bound to another network.
- Facebook's Android settings now match Booking.com for the checked controls: background data allowed, `RUN_IN_BACKGROUND=default`, battery `Optimised`, and “Manage app if unused” on. Data Saver is off. Rethink remains `unmetered-only`; this Android settings alignment has not fixed or proven Facebook access.

## Findings

- Facebook's feed sometimes shows a different post after refresh, but cache state is unknown, so this is not proof of uncached loading. Its UID 10713 logs show `getaddrinfo(): No address associated with hostname`, `SO_ERROR: Connection refused`, and `network disconnected`.
- Rethink logging is enabled, but Facebook-filtered flow logs and UID 10713 console searches are empty. Rethink does resolve `graph.facebook.com` and records UDP/443 flows for other Meta apps, including Instagram UID 10399, Meta AI UID 10409, and Aura UID 10382. These records do not identify Facebook traffic.
- After aligning Android settings, a `graph.facebook.com` connection was logged as `com.duolingo` UID 10386, while Facebook UID 10713 logs remained empty. Do not treat that shared-domain flow or the visible cached feed as proof Facebook loaded fresh data.
- After force-stopping/reopening Facebook with DNS+Firewall active, Android logged repeated DNS `NODATA` results (`isBlocked=false`) for UID 10713 on VPN netId 145; Facebook logged `getaddrinfo(): No address associated with hostname`. TCP metrics named Wi-Fi underlay netId 142 for Meta IPs with `err=115` (`EINPROGRESS`). The UID route lookup still selects `tun0`, while Rethink records no Facebook flows; this does not yet prove whether sockets bypass the tunnel or Rethink misses attribution.
- A 20-second Pi3 capture during a Facebook refresh, filtered to Flip7 `.194.7` and Meta TCP/UDP 443, saw one UDP packet to `57.144.62.141` and no TCP packet. The UDP packet's app UID is unknown. A broader earlier capture also saw Meta UDP/443 but no matching Facebook TCP. No evidence currently shows a Facebook flow reaching Rethink or Pi3.
- Termux/Bionic `getaddrinfo("graph.facebook.com", 443)` succeeds and returns A+AAAA; a current HTTPS request returned HTTP 400 with Rethink records for Termux UID 10486. This proves general resolver/endpoint reachability for Termux, not for Facebook UID 10713. `getent` is absent in Termux and adds no useful comparison.
- Facebook also stalled during earlier DNS-only checks, so DNS+Firewall alone is not the cause. A temporary VPN-exclude comparison was inconclusive and was reverted. The Firestack UID-cache-key fix (now including local socket port) remains plausible but unverified as a fix.
- The app requests IPv4 endpoints despite IPv6 being unreachable through the VPN, so IPv6 failure alone does not explain the observed IPv4 socket errors.

## Next step

Find why Facebook UID 10713's resolver and TCP attempts produce no Rethink records while the same Android resolver works for Termux UID 10486. Capture the exact hostname, selected socket network, and any Android resolver/firewall rejection. Keep Facebook at 0% until repeated uncached loading succeeds with Firewall active.
