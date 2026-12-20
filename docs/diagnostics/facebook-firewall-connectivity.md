# Flip7 Facebook / Rethink firewall diagnosis

## Current evidence (2026-12-20)

- Flip7 has Rethink `3d5d79c95` installed, built with Firestack `origin/n2` commit `8c67cc0420fc66836e6bd25c138325bc2f3334de`. Rethink is running in DNS+Firewall; local logging is on; Facebook UID 10713 is `unmetered-only`. The current Wi-Fi and VPN both report unmetered.
- Android secure settings name Rethink as the always-on VPN and set lockdown to `1`. Live USB ADB reconfirmed this on Dec 20; the VPN was connected, non-bypassable, and included UID 10713. In source, Rethink’s `isLockdown()` reads a cached `isLockDownPrevious` flag, updated by a VPN callback; the builder stats separately expose Android’s `isLockdownEnabled`. Thus an `isLockdown=false` runtime value can be stale and does not disprove Android lockdown. Android’s lockdown-filter dump was empty; effective enforcement remains unresolved. Facebook also has `REJECT_METERED_BACKGROUND`, but the current VPN is unmetered.
- Refreshing Facebook on the scrcpy virtual display changed feed content and showed an image once; another refresh left a video area black. Repeated uncached loading is unproven.
- A short TUN PCAP captured `graph.facebook.com` and Instagram DNS answers plus bidirectional TCP and UDP/443 traffic to Meta `57.144.62.141`. It did not capture packets to `157.240.212.1`. The PCAP has no UID attribution. Rethink logs show allowed Meta AI package `com.facebook.stella` (UID 10409) to `57.144.62.141`, but no rows for Facebook UID 10713. Android logs show Facebook DNS `NODATA` with `isBlocked=false` and TCP connect attempts; they do not prove a Rethink firewall block.
- Packet capture is off again. The new `rethinkctl logging` control is installed and verified on Flip7.
- Live recheck: Rethink is active in DNS+Firewall, Proxy Lockdown is off, and Facebook is allowed on unmetered Wi-Fi. A 20:23–20:27 TUN capture overlapped a Facebook search that ended with “Request timed out”; it contained no packets to Facebook’s logged Meta IPs. The Facebook-filtered Rethink log query was empty. Android later logged UID 10713 DNS `NODATA` (`isBlocked=false`) and TCP attempts to `57.144.62.141:443` and `157.240.212.1:443` on Wi-Fi netId 368, after that capture had ended. The VPN was netId 371. This points to a packet-path gap but does not yet prove bypass.

## Next step

Capture Facebook UID 10713’s TCP attempt on `tun1` alongside Android’s live lockdown property and Rethink’s cached flag. Keep DNS+Firewall and unmetered-only unchanged. Facebook remains at 0% until repeated uncached loading works in that state.
