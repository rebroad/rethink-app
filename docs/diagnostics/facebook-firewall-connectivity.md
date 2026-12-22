# Flip7 Facebook / Rethink firewall diagnosis

## Current evidence (2026-12-22)

- Flip7 is in DNS+Firewall with Rethink active and logging at debug. Facebook UID 10713 is allowed, `unmetered-only`, and has no app firewall block. Wi-Fi `VILAGALE` is unmetered; Android VPN lockdown and Proxy Lockdown are off.
- Android's active VPN includes UID 10713 and has an IPv4 default route through `tun1`; IPv6 is explicitly unreachable. The Pi3 ZeroTier network advertises `0.0.0.0/0` via `192.168.194.3`.
- A refresh on scrcpy virtual display 34 left the same recent feed item visible, so it did not prove uncached loading. Facebook's process logs report `Connection refused`, `No address associated with hostname`, and `network disconnected`; Android also logged repeated UID 10713 TCP connects to `57.144.62.141:443` and `HQSession` socket-write errors: `No route to host, Operation not permitted`.
- In that same interval, Rethink's PID-filtered flow logs had no UID 10713 flow for that address. Rethink did log and allow similar Meta flows from Meta AI UID 10409 and Instagram UID 10399. No Facebook-specific Rethink firewall denial is evidenced.
- Pi3 saw UDP/443 packets from Flip7 `.194.7` to Meta IPs with replies. Matching Firestack source ports identified those flows as Instagram UID 10399, not Facebook.
- A temporary DNS-only comparison left the same feed item visible and produced no Facebook CLI rows; it was inconclusive. DNS+Firewall was restored, with the VPN active and the Pi3 default route enabled.
- Earlier evidence: Facebook IPv6 fails without an IPv6 route; DNS answers for `graph.facebook.com` were allowed. A stale/uncached distinction remains unresolved.
- Source review found the fallback UID cache key omitted the local socket port, allowing owner-lookup failures to reuse another socket's app UID for the same destination. The key now includes that port; Rethink's internal DNS requests remain excluded from caching. This is a plausible attribution fix, not yet verified as the Facebook connectivity fix.

## Next step

Build and install the cache-key fix, then capture Facebook UID 10713 flows and correlate them with the `HQSession` socket error. Keep Facebook at 0% until repeated uncached loading succeeds with Firewall active.
