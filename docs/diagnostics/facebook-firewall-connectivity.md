# Flip7 Facebook / Rethink diagnosis

## Current state (2026-12-22)

- Flip7 has Rethink `v0.5.8-297-gcca901b57` (`cca901b575eaefc1cd4ae5d83dcf5bef23ecf023`), active in DNS mode. Wi-Fi `VILAGALE` is connected and unmetered (netId 154); the VPN is netId 155.
- Facebook UID 10713 is allowed, `unmetered-only`, and has no Rethink firewall block. The VPN UID range includes Facebook. Rethink logs are enabled at level 2; Facebook package flow logs are empty.
- Facebook's checked Android settings match Booking.com and Chrome: background data allowed, `RUN_IN_BACKGROUND=default`, battery `Optimised`, and “Manage app if unused” on. Data Saver is off. Matching these settings did not resolve or prove Facebook access.

## Findings

- Facebook's feed sometimes shows a different post after refresh, but cache state is unknown, so this is not proof of uncached loading. Its UID 10713 logs show `getaddrinfo(): No address associated with hostname`, `SO_ERROR: Connection refused`, and `network disconnected`.
- Rethink logging is enabled, but Facebook-filtered flow logs and UID 10713 console searches are empty. Rethink does resolve `graph.facebook.com` and records UDP/443 flows for other Meta apps, including Instagram UID 10399, Meta AI UID 10409, and Aura UID 10382. These records do not identify Facebook traffic.
- After aligning Android settings, a `graph.facebook.com` connection was logged as `com.duolingo` UID 10386, while Facebook UID 10713 logs remained empty. Do not treat that shared-domain flow or the visible cached feed as proof Facebook loaded fresh data.
- After force-stopping/reopening Facebook with DNS+Firewall active, Android logged repeated DNS `NODATA` results (`isBlocked=false`) for UID 10713 on VPN netId 145; Facebook logged `getaddrinfo(): No address associated with hostname`. TCP metrics named Wi-Fi underlay netId 142 for Meta IPs with `err=115` (`EINPROGRESS`). The UID route lookup still selects `tun0`, while Rethink records no Facebook flows; this does not yet prove whether sockets bypass the tunnel or Rethink misses attribution.
- A 20-second Pi3 capture during a Facebook refresh, filtered to Flip7 `.194.7` and Meta TCP/UDP 443, saw one UDP packet to `57.144.62.141` and no TCP packet. The UDP packet's app UID is unknown. A broader earlier capture also saw Meta UDP/443 but no matching Facebook TCP. No evidence currently shows a Facebook flow reaching Rethink or Pi3.
- Termux/Bionic `getaddrinfo("graph.facebook.com", 443)` succeeds and returns A+AAAA; a current HTTPS request returned HTTP 400 with Rethink records for Termux UID 10486. This proves general resolver/endpoint reachability for Termux, not for Facebook UID 10713. `getent` is absent in Termux and adds no useful comparison.
- Facebook stalled in DNS-only as well as DNS+Firewall, so Firewall mode alone is not the cause. A temporary VPN-exclude comparison on unmetered Wi-Fi succeeded: Facebook logged DNS success and `login-success`, and TCP connects completed. The exclusion was reverted. A temporary Rethink allow-all policy did not fix the VPN-path failure and was reverted.
- The app requests IPv4 endpoints despite IPv6 being unreachable through the VPN, so IPv6 failure alone does not explain the observed IPv4 socket errors.
- A later live check found Wi-Fi disconnected, with Rethink having no underlay; its DoH requests failed `network is unreachable`. Reconnecting to VILAGALE restored a validated unmetered IPv4 underlay (netId 154). After a Rethink restart, a controlled DNS+Firewall test showed the VPN on netId 155 with the IPv4 default route on `tun0`, and `ip route get 57.144.62.141 uid 10713` selected `tun0`. Facebook's UID still generated quick, unblocked `NODATA` events and repeated Meta TCP connects with `err=115` (in progress); Rethink had no Facebook flow records.
- In that same DNS+Firewall mode, a Termux HTTPS request returned HTTP 200 and Rethink recorded its allowed connection. Android's TCP logger reported netId 154 for both Termux and Facebook, so this field does not distinguish a tunneled connection from a bypass. The NODATA records lack query name/type, so they do not establish which lookup failed.
- Android shows Facebook registering listeners for non-VPN Wi-Fi networks, but that does not prove socket binding. The VPN reports `bypassable=false`; explicit Wi-Fi bypass remains unproven.
- A fresh headless-display launch showed the feed in DNS mode, but cached content cannot be ruled out. A brief DNS+Firewall refresh still produced no flow record for Facebook UID 10713; the only new Meta-domain flow was `com.facebook.stella` UID 10409. DNS mode was restored.
- UID-filtered Android logs provide a useful mode comparison: Facebook UID 10713 reached `login-success` in DNS mode, while in DNS+Firewall it resolved addresses then repeatedly got `SO_ERROR: Connection refused`. Rethink recorded no UID 10713 flows during the latter; Facebook was covered by the active VPN and not temporarily excluded. DNS mode is restored.

## Next step

Identify why Facebook's DNS and TCP attempts do not produce Rethink flow records despite its UID being covered and its default route selecting `tun0`. Capture the exact qname and type, and establish whether the packets reach TUN. Keep Facebook at 0% until repeated uncached loading succeeds with Firewall active.
