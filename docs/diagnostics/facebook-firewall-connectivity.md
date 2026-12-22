# Flip7 Facebook / Rethink firewall diagnosis

## Current evidence (2026-12-22)

- Flip7 now runs Rethink `v0.5.8-297-gcca901b57`, built against Firestack `origin/n2` commit `8c67cc0420fc66836e6bd25c138325bc2f3334de`.
- Flip7 is in DNS+Firewall with Rethink active and logging at debug. Facebook UID 10713 is allowed, `unmetered-only`, and has no app firewall block. Wi-Fi `VILAGALE` is unmetered; Android VPN lockdown and Proxy Lockdown are off.
- Android's active VPN includes UID 10713 and has an IPv4 default route through `tun1`; IPv6 is explicitly unreachable. The Pi3 ZeroTier network advertises `0.0.0.0/0` via `192.168.194.3`.
- A refresh on scrcpy virtual display 34 left the same recent feed item visible, so it did not prove uncached loading. Facebook's process logs report `Connection refused`, `No address associated with hostname`, and `network disconnected`; Android also logged repeated UID 10713 TCP connects to `57.144.62.141:443` and `HQSession` socket-write errors: `No route to host, Operation not permitted`.
- In that same interval, Rethink's PID-filtered flow logs had no UID 10713 flow for that address. Rethink did log and allow similar Meta flows from Meta AI UID 10409 and Instagram UID 10399. No Facebook-specific Rethink firewall denial is evidenced.
- Pi3 saw UDP/443 packets from Flip7 `.194.7` to Meta IPs with replies. Matching Firestack source ports identified those flows as Instagram UID 10399, not Facebook.
- A temporary DNS-only comparison left the same feed item visible and produced no Facebook CLI rows; it was inconclusive. DNS+Firewall was restored, with the VPN active and the Pi3 default route enabled.
- Earlier evidence: Facebook IPv6 fails without an IPv6 route; DNS answers for `graph.facebook.com` were allowed. A stale/uncached distinction remains unresolved.
- Source review found the fallback UID cache key omitted the local socket port, allowing owner-lookup failures to reuse another socket's app UID for the same destination. The key now includes that port; Rethink's internal DNS requests remain excluded from caching. This is a plausible attribution fix, not yet verified as the Facebook connectivity fix.
- Android's `dumpsys connectivity` maps Facebook UID 10713's default request to VPN netId 136, while the system-wide active default is Wi-Fi netId 134. Facebook's `NOT_VPN` entries are `LISTEN` callbacks, not proof of a bound socket. `TcpMetricsLogger` reports Facebook connects on netId 134, but the same metric also appeared for Termux flows that Rethink recorded, so it does not by itself prove underlay bypass. The socket route remains unresolved.
- During repeated connects to `57.144.62.3:443`, a 15-second capture on Pi3's `.194` ZeroTier interface saw zero packets. These Facebook attempts are not traversing the Pi3 exit route.
- A control request to the same IP from hpenvy succeeded, but hpenvy's default route at the time was Flip7's USB tether (`10.250.76.99`), not hpenvy Wi-Fi. It does not establish direct VILAGALE reachability; a host-only Wi-Fi route probe was denied by local `CAP_NET_ADMIN` restrictions and made no route change.
- On 2026-12-22, opening a Facebook notification's Replies page on the virtual display left a loading skeleton. During DNS-only mode, Android logged repeated UID 10713 DNS results as `7 (NODATA)` on VPN netId 136, TCP connect attempts to `57.144.62.141:443` and `57.144.62.3:443`, and `HQSession` socket writes failing with `No route to host, Operation not permitted`. Rethink CLI returned no Facebook DNS or connection rows. This controlled page request also stalled in DNS-only, so it does not isolate Firewall mode or prove a Rethink firewall denial.
- With DNS+Firewall restored and the VPN active, Termux received HTTP 200 from `www.facebook.com` and HTTP 400 from `graph.facebook.com`; Rethink logged allowed DNS and HTTPS rows for both. Facebook remains allowed on unmetered Wi-Fi and is not temporarily VPN-excluded. General endpoint reachability works from Termux; the failure is specific to the Facebook app path or behavior.

## Next step

Identify the exact DNS names and record types behind Facebook's NODATA results, and correlate its netId 134 TCP attempts with a Rethink flow or confirmed socket route. Keep Facebook at 0% until repeated uncached loading succeeds with Firewall active.
