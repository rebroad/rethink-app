# Flip7 Facebook / Rethink firewall diagnosis

## Current evidence (2026-12-20)

- At the start of the retest Rethink was stopped. `rethinkctl vpn start` restored active DNS+Firewall. Facebook remains allowed on unmetered Wi-Fi; Flip7's connected Wi-Fi reports `NOT_METERED`, and VPN UID ranges include Facebook UID 10713. Proxy Lockdown is off.
- On the same Wi-Fi, DNS-only refresh updated a story row. After restoring DNS+Firewall, a refresh advanced the feed and a clean app relaunch displayed post images; a second refresh left the same post. That shows partial data, but repeated fresh loading is unproven.
- Rethink's local DNS/connection logging was off and has now been enabled. A short TUN PCAP captured DNS for `graph.facebook.com` resolving to `57.144.62.141` and bidirectional Meta UDP/443 packets. The capture proves some Meta traffic reaches the Rethink TUN; it does not identify the UID. CLI logs show Termux traffic but no Facebook UID 10713 rows.
- Android reports Facebook UID 10713 DNS `NODATA` with `isBlocked=false`; TCP metrics and Tigon still report connection failures. These events do not identify a Rethink firewall rule, so the exact failing Facebook request remains unknown.

## Next step

Capture the Facebook DNS hostname/type and first failing packet layer. Use a short targeted capture through Rethink's TUN or Android resolver diagnostics; keep mode and app policy unchanged. Facebook remains at 0% until uncached content repeatedly loads in DNS+Firewall and its unmetered-only policy is verified.
