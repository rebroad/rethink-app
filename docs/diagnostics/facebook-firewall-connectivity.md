# Flip7 Facebook / Rethink diagnosis

## Current state
- Flip7 is in DNS mode with Rethink active; the latest build on both phones is `dc11fdc84`.
- Facebook UID 10713 is `unmetered-only`, firewall status `none`, with no temporary exclusion.
- Android VPN lockdown is off; Rethink's `allow_bypass` is false. UID 10713 is inside the VPN UID range.
- Firewall-mode Facebook access remains unresolved. Keep its GOAL progress at 0% until uncached content loads with Firewall active.
- Virtual-display feed content changed in DNS and DNS+Firewall, but screenshots do not prove uncached data. DNS mode logged a Facebook UID 10713 TCP connect; Firewall mode logged repeated pending connects but no Facebook flow record in Rethink.

## Findings
- In DNS+Firewall, UID 10713 was routed to `tun0` and included in VPN UID ranges. Foreground Facebook attempts logged `SO_ERROR: Connection refused` for Meta IPs including `57.144.62.3` and `157.240.212.23`. No fresh Facebook flow appeared in Rethink/Firestack, and the observed UID byte total did not change during refresh.
- Termux through the same VPN received HTTP 200 from those IPs, and Rethink logged its flow. The `METERED` internal policy implements unmetered-only access; Android's foreground network policy was effective `NONE`.
- Historical clue: Facebook was `EXCLUDE` around 21:57, and Rethink logged it bypassing the VPN while Android lockdown was off; it became `NONE` around 21:58. Rethink ignores excluded apps when Android VPN lockdown is on. This could explain the earlier lockdown toggle only if Facebook was excluded then; no lockdown-on event is recorded. Current `NONE` status does not explain the present failure.
- Android's secure VPN captures sockets even when their connect-time netId is the physical default, so `TcpMetricsLogger netId=154` does not prove Wi-Fi bypass. [AOSP NetworkController.cpp](https://android.googlesource.com/platform/system/netd.git/%2B/cc860bb658f685b2be99e7539924ea1293ad5d3e/server/NetworkController.cpp)
- Firestack source and AAR match `origin/n2` commit `8c67cc0420fc66836e6bd25c138325bc2f3334de`; recent commits are ICMP-only.

## Next
- In a settled DNS+Firewall session, `tun0` has `0.0.0.0/0` and includes UID 10713. Rethink recorded no `com.facebook.katana` flow; Android logged repeated connects to Meta IPv4 addresses with `err=115` (still in progress). The Meta flows Rethink did record belonged to `com.facebook.aura` (Muse, UID 10382) and `com.facebook.stella` (Meta AI, UID 10409), allowed as unmetered. Do not treat these as Facebook-feed flows or infer a block from `err=115`.
- Identify why Facebook UID 10713 produces no Rethink flow while Firewall is active. Keep unmetered-only and DNS mode as the user-facing state; only restore Firewall briefly for a controlled capture. PCAP logcat is global TUN metadata, so turn it off immediately after capture.
