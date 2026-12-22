# Flip7 Facebook / Rethink diagnosis

## Current state (2026-12-22)

- Flip7 has Rethink `v0.5.8-297-gcca901b57` (`cca901b575eaefc1cd4ae5d83dcf5bef23ecf023`), active in DNS mode. Wi-Fi `VILAGALE` is connected and unmetered (netId 154); the VPN is netId 155.
- Facebook UID 10713 is allowed, `unmetered-only`, and has no Rethink firewall block. The VPN UID range includes Facebook. Rethink logs are enabled at level 2; Facebook package flow logs are empty.
- Facebook's checked Android settings match Booking.com: background data allowed, `RUN_IN_BACKGROUND=default`, battery `Optimised`, and “Manage app if unused” on. Data Saver is off. Matching these settings did not resolve or prove Facebook access.

## Findings

- Facebook's feed sometimes shows a different post after refresh, but cache state is unknown, so this is not proof of uncached loading. Its UID 10713 logs show `getaddrinfo(): No address associated with hostname`, `SO_ERROR: Connection refused`, and `network disconnected`.
- Rethink logging is enabled, but Facebook-filtered flow logs and UID 10713 console searches are empty. Rethink does resolve `graph.facebook.com` and records UDP/443 flows for other Meta apps, including Instagram UID 10399, Meta AI UID 10409, and Aura UID 10382. These records do not identify Facebook traffic.
- After aligning Android settings, a `graph.facebook.com` connection was logged as `com.duolingo` UID 10386, while Facebook UID 10713 logs remained empty. Do not treat that shared-domain flow or the visible cached feed as proof Facebook loaded fresh data.
- After force-stopping/reopening Facebook with DNS+Firewall active, Android logged repeated DNS `NODATA` results (`isBlocked=false`) for UID 10713 on VPN netId 145; Facebook logged `getaddrinfo(): No address associated with hostname`. TCP metrics named Wi-Fi underlay netId 142 for Meta IPs with `err=115` (`EINPROGRESS`). The UID route lookup still selects `tun0`, while Rethink records no Facebook flows; this does not yet prove whether sockets bypass the tunnel or Rethink misses attribution.
- A 20-second Pi3 capture during a Facebook refresh, filtered to Flip7 `.194.7` and Meta TCP/UDP 443, saw one UDP packet to `57.144.62.141` and no TCP packet. The UDP packet's app UID is unknown. A broader earlier capture also saw Meta UDP/443 but no matching Facebook TCP. No evidence currently shows a Facebook flow reaching Rethink or Pi3.
- Termux/Bionic `getaddrinfo("graph.facebook.com", 443)` succeeds and returns A+AAAA; a current HTTPS request returned HTTP 400 with Rethink records for Termux UID 10486. This proves general resolver/endpoint reachability for Termux, not for Facebook UID 10713. `getent` is absent in Termux and adds no useful comparison.
- Facebook stalled in DNS-only as well as DNS+Firewall, so Firewall mode alone is not the cause. A temporary VPN-exclude comparison on unmetered Wi-Fi succeeded: Facebook logged DNS success and `login-success`, and TCP connects completed. The exclusion was reverted. A temporary Rethink allow-all policy did not fix the VPN-path failure and was reverted.
- The app requests IPv4 endpoints despite IPv6 being unreachable through the VPN, so IPv6 failure alone does not explain the observed IPv4 socket errors.
- A later live check found Wi-Fi disconnected, with Rethink having no underlay; its DoH requests failed `network is unreachable`. Reconnecting to VILAGALE restored a validated unmetered IPv4 underlay (netId 154), and restarting Rethink kept the CLI usable over USB. Afterward, Facebook UID 10713 still generated quick, unblocked `NODATA` results on VPN netId 155. Android also logged a successful Facebook TCP connect to `57.144.62.141:443` on netId 154 (`err=0`), while Rethink recorded no Facebook flow. The NODATA records lack query name/type, and the TCP netId does not yet prove whether that socket bypassed the VPN or used its Wi-Fi underlay.
- Android shows Facebook registering listeners for non-VPN Wi-Fi networks. This and the successful Wi-Fi TCP event make explicit socket network selection a lead, not a confirmed cause.

## Next step

Correlate a fresh Facebook request's hostname, DNS type/result, and selected socket network with Rethink records; establish whether sockets bind to Wi-Fi or traverse the VPN. Keep Facebook at 0% until repeated uncached loading succeeds with Firewall active.
