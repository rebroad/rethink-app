# Flip7 Facebook / Rethink diagnosis

## Current state
- Flip7 is in DNS mode with Rethink active; packet capture is off. Both phones have build `dc11fdc84`.
- Facebook is `unmetered-only`; Android VPN lockdown and Rethink Proxy Lockdown are off. Firewall-mode access is unresolved; keep GOAL progress at 0% until uncached content loads with Firewall active.

## Findings
- A fresh virtual-display refresh changed the visible feed in both DNS and DNS+Firewall modes. This could still be cached/preloaded content, so it does not prove uncached access.
- During DNS+Firewall, Android logged repeated Facebook TCP connects to Meta on port 443 with `err=115` (still in progress); `rethinkctl logs --package com.facebook.katana` returned no rows. After restoring DNS, Android recorded a successful Facebook TCP connect (`err=0`). This supports a Firewall-specific failure but needs a controlled uncached-data check.
- In the same settled mode, a Termux HTTPS request completed and appeared as an allowed Rethink flow. Android reported the active Wi-Fi as unmetered. The general VPN/Wi-Fi path works; the failure is specific to Facebook's path.
- Android's live VPN UID range included Facebook, its default-network request was satisfied by the VPN, and no ZeroTier exit network was connected during the capture.
- PCAP `logcat` reported enabled, but neither Rethink's console records nor Android Logcat showed PCAP activation or packet summaries. The CLI currently confirms the saved mode, not that the live tunnel applied it.
- Earlier `SO_ERROR: Connection refused` reports and a historical Facebook exclusion are not proof of the current cause. The app is currently included in the VPN range and has no temporary exclusion.
- Firestack source and AAR were verified against `origin/n2` commit `8c67cc0420fc66836e6bd25c138325bc2f3334de`.

## Next
- Verify whether Facebook's new content is fetched in Firewall mode; then fix why its socket attempts produce no Rethink flow while Termux traffic does.
- Keep Flip7 in DNS mode and preserve `unmetered-only`; use only short Firewall captures and restore DNS afterward.
