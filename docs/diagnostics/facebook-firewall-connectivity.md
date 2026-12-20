# Flip7 Facebook / Rethink firewall diagnosis

## Current state

- Flip7, 2026-12-20: Rethink `dns-firewall`, VPN active; unmetered `VILAGALE` Wi-Fi. Pi3 routing is not involved.
- Facebook UID 10713 is allowed by `unmetered-only`; its Rethink firewall state is `none`. Proxy Lockdown is off. Android’s VPN includes UID 10713, bypass is false, and its route lookup selects `tun0`.
- A fresh virtual-display session force-stopped and relaunched Facebook, then exercised the feed and Messenger shortcut. Facebook’s feed remained visible, but freshness was unverified. No Facebook UID 10713 connection records appeared and its Android Wi-Fi byte counter did not change across the test.
- Opening Messenger generated current Rethink DNS and allowed TCP/UDP connection records under UID 10627 to Meta domains and CDN addresses. This confirms the active VPN can carry Meta traffic; it does not prove Facebook’s feed loaded.
- The populated Rethink preferences file has no `background_mode` or `screen_state` keys; both default to `false` in source. Background-app and locked-device rules therefore did not suppress the virtual-display test.
- Host wireless ADB is paired and working at `10.1.20.72:41235`; USB remains available as fallback. The temporary virtual display was stopped and Flip7 returned to sleep.
- Installed Rethink: `v0.5.8-164-g57e306401` (`57e306401852af76ff630c3b6c30114e9d3c14ac`); Firestack AAR from `origin/n2` commit `5a24e027`.
- `rethinkctl` still has no Facebook-attributed flow/block records.
- 2026-12-20: Facebook UID 10713 was foreground in DNS+Firewall; Android reported effective network policy `NONE` on unmetered Wi-Fi. A fresh launch initially showed feed/stories, but the next refresh returned to a Stories error and did not visibly refresh the feed. Exact-UID Rethink logs stayed empty at level 0, including with temporary IPv4-only selected (`auto` restored). No uncached load is proven.
- Android's cache-only package clear hung even after force-stop and was cancelled; Facebook's user-data inode was unchanged. Do not count this as an uncached test.
- Android's two-hour UID byte bucket updated asynchronously: it rose after DNS-only had already been restored to Firewall mode. The observed delta cannot be assigned to either mode; do not use short-interval bucket changes as proof.
- In DNS+Firewall, Termux UID 10486 got HTTP 400 from `graph.facebook.com` over both HTTPS/TCP and `curl --http3-only`/UDP; `example.com` returned HTTP 200. This proves those paths work for Termux, not for Facebook UID 10713.
- Do not attribute the repeated TUN tuple `10.111.222.1:51627 -> 57.144.62.145:443` to Facebook UID 10713: the matching flow metadata identifies UID 10409 (`com.facebook.stella`) and an older long-lived UDP flow.
- Session-created virtual displays 78, 79, and 80 were removed; Flip7 is asleep. Pre-existing virtual display 77 was left untouched.

## What the evidence says

- The latest Facebook package log query and console filter for UID 10713 returned no flows. A UDP/443 flow to `graph.facebook.com` was Instagram UID 10399, unblocked with small bidirectional traffic before an I/O timeout; it is not Facebook UID 10713.
- During the 2026-12-20 cold-launch/foreground test, Facebook UID 10713 stayed absent from Rethink connection records and Android network accounting. Messenger UID 10627 produced allowed Meta flows in the same VPN session. No Facebook block was identified.
- `err=115` is `EINPROGRESS`, normal for a nonblocking connect, not a refusal. Wi-Fi 319 is the VPN's underlying network; route lookup for Facebook UID 10713 selects `tun0`, so the TCP metrics alone do not prove VPN bypass. Rethink UID 10723 also logged refused localhost `127.0.0.1:5555` connects; these are unrelated to Facebook.
- Booking.com UID 10413 produced allowed TUN flows and CLI rows under the same sleeping virtual-display/temporary-allowlist setup; this confirms logging works for another app, not that Booking's UI loaded.
- No Facebook firewall denial or destination to allow has been identified. Do not add a guessed allow rule or attribute unrelated Meta-IP records to Facebook.
- Rethink's `block_udp_traffic_other_than_dns` preference is absent from the app's preferences; the current source defaults it to `false`, so the universal UDP/QUIC block is not enabled.
- Rethink’s “background data blocked” rule requires its setting to be on, the accessibility service to be functional, and the app UID not to be tracked as foreground. If the service is nonfunctional, the firewall callback disables this rule. The latest console query found no such block; Android Doze is a separate restriction and does not explain an awake foreground failure.
- A prior filtered logcat had no Facebook UID socket attempts while the phone was dozing; this says nothing about a foreground refresh. Flip7 is now asleep, with both physical displays and the remaining virtual display 56 off. Do not wake it solely to capture.

## Previous tests

| Test | Result |
| --- | --- |
| DNS-only, user refresh | Content loaded (historical comparison). |
| Firewall, earlier refresh / force-stop and relaunch | Stalled; no Facebook-attributed Rethink flow was captured. |
| DNS+Firewall, virtual-display refresh (2026-12-19) | Screenshot showed populated feed/stories; freshness not established, and no Facebook UID 10713 flow appeared in Rethink logs. |
| Reuse old display vs fresh display | Starting Facebook on old display 71 failed with Android `Permission Denial` for `launchDisplayId=71`; `--new-display` with `--start-app` launched Facebook successfully on display 72. |
| Unmetered-only policy; Proxy Lockdown off | Still stalled. |
| Termux request to `graph.facebook.com` | HTTP 400; does not test Facebook's UID or required services. |
| Virtual-display launch while Flip7 asleep (2026-12-19) | Android marked UID 10713 `APP_BACKGROUND`-blocked. A temporary Doze allowlist cleared that reason, but Facebook still failed and Rethink logged no UID 10713 flow. The allowlist was removed; this does not explain awake failures. |
| Booking.com control under the same sleeping conditions | UID 10413 generated allowed Rethink TUN flows and CLI rows; no Facebook-equivalent flow appeared. UI loading was not tested. |
| Facebook cold launch and Messenger comparison (2026-12-20) | Facebook UID 10713 produced no flow or new byte-counter delta. Messenger UID 10627 produced allowed Meta DNS and TCP/UDP flows. Facebook feed freshness remains unverified. |
| Rethink foreground/lock settings (2026-12-20) | Neither preference is stored; both source defaults are false, ruling out these two global firewall rules as the cause of the virtual-display result. |
| Foreground refresh and IPv4-only retry in Firewall mode (2026-12-20) | Android policy was `effective=NONE`; Facebook UI remained stale and exact UID 10713 Rethink rows stayed empty. Netstats timing was too delayed to attribute the later byte increase to either mode. |
| Fresh launch and second refresh in Firewall mode (2026-12-20) | Initial view showed feed/stories; next refresh returned to the Stories error. No UID 10713 rows, and cache-only clearing did not complete, so freshness remains unverified. |
| Termux TCP/HTTP3 controls in DNS+Firewall (2026-12-20) | `graph.facebook.com` returned HTTP 400 over TCP and HTTP/3; `example.com` returned HTTP 200. The generic tunnel and UDP/443 path work for Termux, but this does not verify Facebook UID 10713. |

## Next step

Investigate why Facebook UID 10713 produces no flow records even though Android foreground policy is clear and Termux TCP/HTTP3 controls work. Correlate Facebook’s own request path with TUN/Firestack logs; do not infer bypass from `netId=319` or infer Facebook traffic from Instagram UID 10399. Only add a policy after identifying a relevant blocked Facebook flow. A pass requires repeated uncached loads in Firewall mode on unmetered Wi-Fi and a check that Facebook remains unavailable on mobile/metered networks.
