# Flip7 Facebook / Rethink firewall diagnosis

## Current state

- Flip7, 2026-12-19: Rethink `dns-firewall`, VPN working; unmetered `VILAGALE` Wi-Fi.
- Facebook UID 10713 is allowed by its `unmetered-only` policy; Proxy Lockdown is off. Pi3 exit routing is not involved.
- VPN network 353 routes the default through `tun1` and includes UID 10713; Facebook is not excluded by the VPN UID ranges.
- Latest CLI check: VPN active; Facebook remains allowed on unmetered Wi-Fi; no Facebook-attributed connection rows. VPN builder logs do not show `allowBypass` enabled.
- Wireless debugging is paired to `localhost` on Flip7 and is available both from Termux on Flip7 and from this host. Separately, the host ADB server on port `15038` exposes serial `R5CY92SPL0K` over USB; the default host ADB server misses it. Android assigns Facebook UID 10713 to VPN 353; both VPN 353 and Wi-Fi 319 report `NOT_METERED`, and VPN bypass is false. Android shows Facebook cached/background with `APP_BACKGROUND`; its separate per-UID `REJECT_METERED_BACKGROUND` policy is not applicable to these unmetered networks.
- A DNS+Firewall refresh on scrcpy display 71 showed a populated feed and stories, but this may have been cached; uncached loading remains unverified. DNS-only previously loaded content.
- Installed Rethink: `v0.5.8-164-g57e306401` (`57e306401852af76ff630c3b6c30114e9d3c14ac`); Firestack AAR from `origin/n2` commit `5a24e027`.
- `rethinkctl` still has no Facebook-attributed flow/block records.

## What the evidence says

- The latest Facebook package log query and console filter for UID 10713 returned no flows. Console matches for `facebook` were Instagram UID 10399 (`com.instagram.android`) requesting Facebook/Instagram domains, not Facebook UID 10713. Do not treat those entries as Facebook traffic.
- The prior claim that Facebook UID 10713 had app-level `Connection refused` errors is unverified and should not be used as evidence; errno 115 in the earlier TCP metrics is `EINPROGRESS`, not a refusal.
- Booking.com UID 10413 produced allowed TUN flows and CLI rows under the same sleeping virtual-display/temporary-allowlist setup; this confirms logging works for another app, not that Booking's UI loaded.
- No Facebook firewall denial or destination to allow has been identified. Do not add a guessed allow rule or attribute unrelated Meta-IP records to Facebook.
- Rethink's `block_udp_traffic_other_than_dns` preference is absent from the app's preferences; the current source defaults it to `false`, so the universal UDP/QUIC block is not enabled.
- Rethink’s “background data blocked” rule is separate from Android Doze. Live logs have no such block for Facebook; instead, repeated accessibility-service failure warnings appear, and the failure handler disables Rethink’s background-block setting. Neither background mechanism explains the missing Facebook flow so far.
- The latest filtered logcat had no Facebook UID socket attempts while the phone was dozing; this says nothing about a foreground refresh. The phone is dozing, built-in displays are off, and virtual display 56 has no content; do not wake it to capture.
- One virtual-display retry changed the feed and cleared the Stories error, but uncached content was not confirmed; treat it as inconclusive.

## Previous tests

| Test | Result |
| --- | --- |
| DNS-only, user refresh | Content loaded (historical comparison). |
| Firewall, earlier refresh / force-stop and relaunch | Stalled; no Facebook-attributed Rethink flow was captured. |
| DNS+Firewall, virtual-display refresh (2026-12-19) | Screenshot showed populated feed/stories; freshness not established, and no Facebook UID 10713 flow appeared in Rethink logs. |
| Unmetered-only policy; Proxy Lockdown off | Still stalled. |
| Termux request to `graph.facebook.com` | HTTP 400; does not test Facebook's UID or required services. |
| Virtual-display launch while Flip7 asleep (2026-12-19) | Android marked UID 10713 `APP_BACKGROUND`-blocked. A temporary Doze allowlist cleared that reason, but Facebook still failed and Rethink logged no UID 10713 flow. The allowlist was removed; this does not explain awake failures. |
| Booking.com control under the same sleeping conditions | UID 10413 generated allowed Rethink TUN flows and CLI rows; no Facebook-equivalent flow appeared. UI loading was not tested. |

## Next step

Capture a controlled foreground refresh while Flip7 is already awake, and correlate the screenshot with Facebook UID 10713 socket/TCP metrics and Rethink logs; do not infer Facebook traffic from Instagram UID 10399. A populated screen alone does not prove a fresh load. All checked displays share power group 0, so a targeted wake can light the cover; never wake Flip7 just to capture. Only add a policy after identifying a relevant blocked Facebook flow. A pass requires repeated uncached loads in Firewall mode on unmetered Wi-Fi and a check that Facebook remains unavailable on mobile/metered networks.
