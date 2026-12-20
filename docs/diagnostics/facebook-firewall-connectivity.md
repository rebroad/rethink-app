# Flip7 Facebook / Rethink firewall diagnosis

## Current evidence (2026-12-20)

- Flip7 has Rethink `3d5d79c95` installed, built with Firestack `origin/n2` commit `8c67cc0420fc66836e6bd25c138325bc2f3334de`. Rethink is running in DNS+Firewall; local logging is on; Facebook UID 10713 is `unmetered-only`. The current Wi-Fi and VPN both report unmetered.
- Android Always-on VPN and lockdown are currently unset/off. Rethink's active VPN is non-bypassable and includes UID 10713. Android also has `REJECT_METERED_BACKGROUND` for Facebook, but the current VPN is unmetered.
- Refreshing Facebook on the scrcpy virtual display changed feed content and showed an image once; another refresh left a video area black. Repeated uncached loading is unproven.
- A short TUN PCAP captured `graph.facebook.com` and Instagram DNS answers plus bidirectional TCP and UDP/443 traffic to Meta `57.144.62.141`. It did not capture packets to `157.240.212.1`. The PCAP has no UID attribution. Rethink logs show allowed Meta AI package `com.facebook.stella` (UID 10409) to `57.144.62.141`, but no rows for Facebook UID 10713. Android logs show Facebook DNS `NODATA` with `isBlocked=false` and TCP connect attempts; they do not prove a Rethink firewall block.
- Packet capture is off again. The new `rethinkctl logging` control is installed and verified on Flip7.

## Next step

Correlate a fresh, uncached Facebook request from UID 10713 with the first failing packet layer; determine why that UID has no Rethink log rows and why its TCP attempts are absent from the TUN capture. Keep DNS+Firewall and the unmetered-only policy unchanged. Facebook remains at 0% until repeated uncached loading works in that state.
