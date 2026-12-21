# Flip7 Facebook / Rethink firewall diagnosis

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

Current hold: Flip7 was switched to DNS-only while the user needed Facebook. Treat the firewall diagnosis as pending until DNS+Firewall is restored for a controlled capture.

Capture a Facebook refresh on `tun1` and correlate packets with Android’s socket errors. Keep DNS+Firewall and unmetered-only unchanged. Facebook remains at 0% until repeated uncached loading works in that state.
