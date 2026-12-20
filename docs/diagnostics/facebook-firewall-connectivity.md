# Flip7 Facebook / Rethink firewall diagnosis

## Current evidence (2026-12-20)

- Flip7 has Rethink `3d5d79c95` installed, built with Firestack `origin/n2` commit `8c67cc0420fc66836e6bd25c138325bc2f3334de`. Rethink is running in DNS+Firewall; local logging is on; Facebook UID 10713 is `unmetered-only`. The current Wi-Fi and VPN both report unmetered.
- Android secure settings name Rethink as the always-on VPN and set lockdown to `1`. Live USB ADB reconfirmed this on Dec 20; the VPN was connected, non-bypassable, and included UID 10713. In source, Rethink’s `isLockdown()` reads a cached `isLockDownPrevious` flag, updated by a VPN callback; the builder stats separately expose Android’s `isLockdownEnabled`. Thus an `isLockdown=false` runtime value can be stale and does not disprove Android lockdown. Android’s lockdown-filter dump was empty; effective enforcement remains unresolved. Facebook also has `REJECT_METERED_BACKGROUND`, but the current VPN is unmetered.
- Refreshing Facebook on the scrcpy virtual display changed feed content and showed an image once; another refresh left a video area black. Repeated uncached loading is unproven.
- A short TUN PCAP captured `graph.facebook.com` and Instagram DNS answers plus bidirectional TCP and UDP/443 traffic to Meta `57.144.62.141`. It did not capture packets to `157.240.212.1`. The PCAP has no UID attribution. Rethink logs show allowed Meta AI package `com.facebook.stella` (UID 10409) to `57.144.62.141`, but no rows for Facebook UID 10713. Android logs show Facebook DNS `NODATA` with `isBlocked=false` and TCP connect attempts; they do not prove a Rethink firewall block.
- Packet capture is off again. The new `rethinkctl logging` control is installed and verified on Flip7.
- Live recheck (21:03 UTC): over management SSH, Rethink was active in DNS+Firewall, logging on, Proxy Lockdown off, and Facebook allowed on unmetered Wi-Fi (`firewall:none`). A virtual-display refresh loaded a new feed post and image; a second showed the same post, so repeated uncached loading remains unproven. Android logged UID 10713 TCP attempts to Meta on Wi-Fi netId 368 while Rethink VPN netId 371 was active, followed by Facebook `Connection refused` errors. Rethink’s Facebook flow query was empty; its matching console entries were only for Meta AI UID 10409. This suggests a path gap but does not prove bypass or a Rethink block.

## Next step

Capture Facebook UID 10713’s TCP attempt on `tun1` alongside Android’s socket errors. Keep DNS+Firewall and unmetered-only unchanged. Facebook remains at 0% until repeated uncached loading works in that state.
