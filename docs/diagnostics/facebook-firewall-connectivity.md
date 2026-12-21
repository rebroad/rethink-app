# Flip7 Facebook / Rethink firewall diagnosis

## Current state and latest comparison (2026-12-21)

- Flip7 now runs Rethink `v0.5.8-284-g018bc9e99` with Firestack `origin/n2` commit `8c67cc0420fc66836e6bd25c138325bc2f3334de`. It is in DNS mode with VPN and ZeroTier online; only the `.192` management network is joined. Facebook remains `unmetered-only`, and Wi-Fi is validated and unmetered.
- A virtual-display refresh in DNS mode loaded new feed content. With DNS+Firewall, repeated Facebook refreshes stalled. Facebook process logs show Meta IPv6 socket attempts failing `No route to host` and IPv4 attempts failing `Connection refused`; Facebook also logged `getaddrinfo(): No address associated with hostname`.
- Android’s VPN has an IPv4 default route and an explicit `::/0 unreachable` route; the Wi-Fi has an IPv4 default route but no global IPv6 route. Setting Rethink IP selection to IPv4 temporarily did not restore Facebook. It has since been returned to `auto`.
- Termux `curl -4 https://www.facebook.com` returned HTTP 200 while DNS+Firewall was on; IPv6 curl failed because there is no route. Termux reached the same Meta IPv4 `57.144.26.8:443` at TCP level (TLS ended unexpectedly). Rethink recorded this Termux flow as allowed (`No Rule`). Facebook-filtered Rethink records remained empty, including after refresh. This confirms a Facebook UID/app-path problem, but not yet which Rethink or Android decision causes it.
- Proxy Lockdown is off. Do not leave Facebook in an all-networks allow policy; keep its unmetered-only policy.
- Short follow-up: launched Facebook silently on the virtual display in DNS+Firewall; the feed rendered, but fresh uncached content was not proven. The CLI still returned no Facebook flow rows. Repeated `127.0.0.1:7892` refusals were from UID 10486, shared by Termux apps, not Facebook. Restored DNS and the original media volume, then stopped Facebook.
- Current read-only SSH recheck: Flip7 is in DNS mode on Rethink v284, logging is on, and Facebook remains `unmetered-only` with `firewall:none`. The latest 200 rows include allowed DNS responses for Instagram/Messenger domains, including `graph.facebook.com`, but no Meta connection rows and no Facebook UID 10713 row. This sample confirms DNS logging only; it does not diagnose Firewall mode. No Firewall-mode capture was attempted while Flip7 is in use.
- Source audit: connection rows are persisted from Firestack flow callbacks in `TunFlowManager`; an empty package-filtered query alone cannot distinguish no flow from different UID attribution.

## Current evidence (2026-12-20)

- Flip7 has Rethink `3d5d79c95` installed, built with Firestack `origin/n2` commit `8c67cc0420fc66836e6bd25c138325bc2f3334de`. Rethink is running in DNS+Firewall; local logging is on; Facebook UID 10713 is `unmetered-only`. The current Wi-Fi and VPN both report unmetered.
- Android secure settings name Rethink as the always-on VPN and set lockdown to `1`. Live USB ADB reconfirmed this on Dec 20; the VPN was connected, non-bypassable, and included UID 10713. In source, Rethink’s `isLockdown()` reads a cached `isLockDownPrevious` flag, updated by a VPN callback; the builder stats separately expose Android’s `isLockdownEnabled`. Thus an `isLockdown=false` runtime value can be stale and does not disprove Android lockdown. Android’s lockdown-filter dump was empty; effective enforcement remains unresolved. Facebook also has `REJECT_METERED_BACKGROUND`, but the current VPN is unmetered.
- Refreshing Facebook on the scrcpy virtual display changed feed content and showed an image once; another refresh left a video area black. Repeated uncached loading is unproven.
- A short TUN PCAP captured `graph.facebook.com` and Instagram DNS answers plus bidirectional TCP and UDP/443 traffic to Meta `57.144.62.141`. It did not capture packets to `157.240.212.1`. The PCAP has no UID attribution. Rethink logs show allowed Meta AI package `com.facebook.stella` (UID 10409) to `57.144.62.141`, but no rows for Facebook UID 10713. Android logs show Facebook DNS `NODATA` with `isBlocked=false` and TCP connect attempts; they do not prove a Rethink firewall block.
- Packet capture is off again. The new `rethinkctl logging` control is installed and verified on Flip7.
- Live recheck (21:03–21:19 UTC): Rethink stayed active in DNS+Firewall, logging on, Proxy Lockdown off; Facebook was allowed on unmetered Wi-Fi (`firewall:none`). One virtual-display refresh showed a new post/image; the next showed the same post. Android logged Facebook TCP attempts and `Connection refused`; its Wi-Fi netId 368 does not prove VPN bypass because Android uses the physical default netId in secure-VPN socket metrics while VPN routing still applies ([AOSP](https://android.googlesource.com/platform/system/netd/+/refs/heads/main/server/NetworkController.cpp#279)). From Termux, HTTPS to `www.facebook.com` returned 200, Graph API returned 400, and `www.facebook.com` pinned to `157.240.212.1` returned 200. Rethink recorded allowed Termux flows to both Meta IPs; Facebook’s flow query remained empty. This narrows the issue to Facebook’s app/UID path but does not identify the cause.

## s6 comparison (2026-12-21)

- s6 is not a valid Facebook comparison: its `com.facebook.katana` package is `/system/app/Facebook_stub` (`versionName=stub`) with no `MAIN`/`LAUNCHER` activity, so its allow policy and empty flow logs say nothing about the real app.

## Next step

Capture targeted Rethink/Firestack packet and UID decisions during a fresh Facebook request in DNS+Firewall, then correlate them with the socket errors. The CLI currently returns no Facebook flow rows even though Termux traffic is logged. Keep the unmetered-only policy. Facebook remains at 0% until repeated uncached loading works with Firewall active.
