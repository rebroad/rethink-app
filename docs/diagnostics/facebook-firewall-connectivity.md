# Flip7 Facebook / Rethink diagnosis

## Current state
- Flip7 is in DNS mode with Rethink active; Wi-Fi VILAGALE is unmetered.
- Facebook UID 10713 is `unmetered-only`, firewall status `none`, with no temporary exclusion.
- Firewall-mode Facebook access remains unresolved. Keep its GOAL progress at 0% until uncached content loads with Firewall active.
- Fresh virtual-display refreshes in both DNS and DNS+Firewall changed visible feed content, but Rethink returned no Facebook flow records and Android logged no TCP connect for UID 10713. The displayed change does not prove uncached data; raw TUN ingress remains unobserved.

## Findings
- In DNS+Firewall, UID 10713 was routed to `tun0` and included in VPN UID ranges. Foreground Facebook attempts logged `SO_ERROR: Connection refused` for Meta IPs including `57.144.62.3` and `157.240.212.23`. No fresh Facebook flow appeared in Rethink/Firestack, and the observed UID byte total did not change during refresh.
- Termux through the same VPN received HTTP 200 from those IPs, and Rethink logged its flow. The `METERED` internal policy implements unmetered-only access; Android's foreground network policy was effective `NONE`.
- Historical clue: Facebook was `EXCLUDE` around 21:57, and Rethink logged it bypassing the VPN while Android lockdown was off; it became `NONE` around 21:58. Rethink ignores excluded apps when Android VPN lockdown is on. This could explain the earlier lockdown toggle only if Facebook was excluded then; no lockdown-on event is recorded. Current `NONE` status does not explain the present failure.
- Android's secure VPN captures sockets even when their connect-time netId is the physical default, so `TcpMetricsLogger netId=154` does not prove Wi-Fi bypass. [AOSP NetworkController.cpp](https://android.googlesource.com/platform/system/netd.git/%2B/cc860bb658f685b2be99e7539924ea1293ad5d3e/server/NetworkController.cpp)
- Firestack source and AAR match `origin/n2` commit `8c67cc0420fc66836e6bd25c138325bc2f3334de`; recent commits are ICMP-only.

## Next
- Use Rethink's existing external-file PCAP for one short foreground refresh, then correlate Meta-destination packets with the Firestack callback. PCAP captures all TUN traffic: stop it immediately and discard the file after inspection. Keep unmetered-only; do not mark progress until Firewall-mode uncached loading succeeds.
