# Flip7 Facebook / Rethink diagnosis

## Current state
- Flip7 is in DNS mode with Rethink active; packet capture is off. Both phones have build `dc11fdc84`.
- Facebook is `unmetered-only`; Android VPN lockdown and Rethink Proxy Lockdown are off. Firewall-mode access is unresolved; keep GOAL progress at 0% until uncached content loads with Firewall active.

## Findings
- A fresh virtual-display refresh changed the visible feed in both DNS and DNS+Firewall modes. This could still be cached/preloaded content, so it does not prove uncached access.
- During DNS+Firewall, Android logged repeated Facebook TCP connects to Meta on port 443 with `err=115` (still in progress); `rethinkctl logs --package com.facebook.katana` returned no rows. After restoring DNS, Android recorded a successful Facebook TCP connect (`err=0`). This supports a Firewall-specific failure but needs a controlled uncached-data check.
- In the same settled mode, a Termux HTTPS request completed and appeared as an allowed Rethink flow. Android reported the active Wi-Fi as unmetered. The general VPN/Wi-Fi path works; the failure is specific to Facebook's path.
- Android's live VPN UID range included Facebook, its default-network request was satisfied by the VPN, and no ZeroTier exit network was connected during the capture.
- A live DNS+Firewall connectivity dump showed an IPv4 default route on the Rethink tunnel and Facebook inside its UID range; the missing flow is not explained by a missing default route or excluded UID.
- PCAP `logcat` previously reported enabled without packet summaries because the CLI only confirmed the saved mode. The current source change applies PCAP synchronously and returns whether the active adapter accepted it; device verification is still pending.
- Earlier `SO_ERROR: Connection refused` reports and a historical Facebook exclusion are not proof of the current cause. The app is currently included in the VPN range and has no temporary exclusion.
- Firestack source and AAR were verified against `origin/n2` commit `8c67cc0420fc66836e6bd25c138325bc2f3334de`.

## Next
- Build/install the synchronous PCAP control change, verify packet capture on the active tunnel, then trace Facebook's pending socket attempts.
- Keep Flip7 in DNS mode and preserve `unmetered-only`; use only short Firewall captures and restore DNS afterward.
