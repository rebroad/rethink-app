# Flip7 Facebook / Rethink firewall diagnosis

## Current state

- Flip7, 2026-12-19: Rethink `dns-firewall`, VPN working; unmetered `VILAGALE` Wi-Fi.
- Facebook UID 10713 is allowed by its `unmetered-only` policy; Proxy Lockdown is off. Pi3 exit routing is not involved.
- VPN network 353 routes the default through `tun1` and includes UID 10713; Facebook is not excluded by the VPN UID ranges.
- Latest CLI check: VPN active; Facebook remains allowed on unmetered Wi-Fi; no app-attributed connection rows. VPN builder logs do not show `allowBypass` enabled.
- Facebook still stalls in Firewall mode. DNS-only previously loaded content.
- Installed Rethink: `v0.5.8-164-g57e306401` (`57e306401852af76ff630c3b6c30114e9d3c14ac`); Firestack AAR from `origin/n2` commit `5a24e027`.
- `rethinkctl` still has no Facebook-attributed flow/block records.

## What the evidence says

- Android logged Facebook UID 10713 socket attempts to Meta IPs and app-level `Connection refused`; Rethink captured no matching flow despite UID 10713 being in the VPN range.
- Booking.com UID 10413 produced allowed TUN flows and CLI rows under the same sleeping virtual-display/temporary-allowlist setup; this confirms logging works for another app, not that Booking's UI loaded.
- No Facebook firewall denial or destination to allow has been identified. Do not add a guessed allow rule or attribute unrelated Meta-IP records to Facebook.
- Rethink’s “background data blocked” rule is separate from Android Doze. Live logs have no such block for Facebook; instead, repeated accessibility-service failure warnings appear, and the failure handler disables Rethink’s background-block setting. Neither background mechanism explains the missing Facebook flow so far.
- Termux SSH cannot read Android `dumpsys netpolicy` or `dumpsys connectivity` (`DUMP` permission denied). Flip7 reports `adbd` running but TCP ADB port 0; host ADB has no Flip7 transport and mDNS advertises none. Android per-UID policy therefore remains unverified.
- One virtual-display retry changed the feed and cleared the Stories error, but uncached content was not confirmed; treat it as inconclusive.

## Previous tests

| Test | Result |
| --- | --- |
| DNS-only, user refresh | Content loaded (historical comparison). |
| Firewall, refresh / force-stop and relaunch | Stalled; later Android logs showed socket failures. |
| Unmetered-only policy; Proxy Lockdown off | Still stalled. |
| Termux request to `graph.facebook.com` | HTTP 400; does not test Facebook's UID or required services. |
| Virtual-display launch while Flip7 asleep (2026-12-19) | Android marked UID 10713 `APP_BACKGROUND`-blocked. A temporary Doze allowlist cleared that reason, but Facebook still failed and Rethink logged no UID 10713 flow. The allowlist was removed; this does not explain awake failures. |
| Booking.com control under the same sleeping conditions | UID 10413 generated allowed Rethink TUN flows and CLI rows; no Facebook-equivalent flow appeared. UI loading was not tested. |

## Next step

Investigate why Facebook UID 10713 socket attempts do not enter or appear in the TUN logs despite VPN inclusion; compare its network/socket behavior with Booking.com's captured UID 10413 flows. Then capture a controlled foreground Firewall-mode refresh while Flip7 is already awake. All checked displays share power group 0, so a targeted wake also lights the cover; never wake Flip7 just to capture. Only consider a policy change once a blocked Facebook flow is identified. A pass requires repeated uncached loads in Firewall mode on unmetered Wi-Fi and a check that Facebook remains unavailable on mobile/metered networks.
