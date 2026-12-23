# Flip7 Facebook / Rethink diagnosis

## Current state
- Flip7 is in DNS mode with Rethink active; packet capture is off. Both phones have build `dc11fdc84`.
- Facebook is `unmetered-only`; Android VPN lockdown and Rethink Proxy Lockdown are off. Firewall-mode access is unresolved; keep GOAL progress at 0% until uncached content loads with Firewall active.

## Findings
- A controlled DNS+Firewall refresh blanked Facebook's feed. Android logged repeated TCP connects to Meta on port 443 with `err=115` (still in progress); Rethink recorded no Facebook flow.
- In the same settled mode, a Termux HTTPS request completed and appeared as an allowed Rethink flow. Android reported the active Wi-Fi as unmetered. The general VPN/Wi-Fi path works; the failure is specific to Facebook's path.
- Rethink reported PCAP `logcat` during the capture, but no packet summaries appeared. Verify that PCAP is applied to the live tunnel before relying on it.
- Earlier `SO_ERROR: Connection refused` reports and a historical Facebook exclusion are not proof of the current cause. The app is currently included in the VPN range and has no temporary exclusion.
- Firestack source and AAR were verified against `origin/n2` commit `8c67cc0420fc66836e6bd25c138325bc2f3334de`.

## Next
- Find why Facebook's traffic produces no Rethink flow while Termux traffic does; first verify live PCAP activation and then inspect the Facebook socket/route path.
- Keep Flip7 in DNS mode and preserve `unmetered-only`; use only short Firewall captures and restore DNS afterward.
