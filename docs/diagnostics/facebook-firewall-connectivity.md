# Flip7 Facebook / Rethink diagnosis

## Current state
- Flip7 is in DNS mode with Rethink active; packet capture is off. Flip7 has build `4acdb7dc4`; s6 has `0f12bbbc6`.
- Facebook is `unmetered-only`; Android VPN lockdown and Rethink Proxy Lockdown are off. Firewall-mode access is unresolved; keep GOAL progress at 0% until uncached content loads with Firewall active.

## Findings
- Fresh virtual-display refreshes changed the visible feed in DNS and DNS+Firewall, but may have shown cached/preloaded content. Uncached Facebook access remains unproven in either mode.
- With DNS+Firewall active, Android logged Facebook UID TCP connects to Meta:443 with `err=115` (pending). Firestack TUN packet summaries showed Meta UDP/TCP packets and some responses; some other UDP flows timed out. `rethinkctl logs --package com.facebook.katana` returned no rows. This proves packets reached the TUN, but not that Facebook received usable responses.
- Under DNS+Firewall, Termux HTTPS requests to `www.facebook.com` succeeded over both HTTP/1.1 and HTTP/3. This verifies general egress, not the Facebook app path.
- Android's live VPN UID range included Facebook, its default-network request was satisfied by the VPN, and no ZeroTier exit network was connected during the capture.
- A live DNS+Firewall connectivity dump showed an IPv4 default route on the Rethink tunnel and Facebook inside its UID range; the missing flow is not explained by a missing default route or excluded UID.
- On Flip7 build `4acdb7dc4`, `rethinkctl pcap logcat` returned `applied:true` and Firestack emitted TUN packet summaries. PCAP is now off. The preference listener also caused a harmless duplicate apply in this capture.
- A later Firewall refresh changed the visible feed and TUN summaries included Meta UDP/TCP traffic, but those packets had no UID attribution. The Facebook-filtered CLI log remained empty. The largest TCP download in the same capture was separately attributed to Termux:Boot accessing Wikipedia, so it is not evidence that Facebook received data.
- A before/after Android netstats check did not update Facebook's foreground counter during another Firewall refresh, so it could not confirm new bytes for the app.
- Earlier `SO_ERROR: Connection refused` reports and a historical Facebook exclusion are not proof of the current cause. The app is currently included in the VPN range and has no temporary exclusion.
- Firestack source and AAR were verified against `origin/n2` commit `8c67cc0420fc66836e6bd25c138325bc2f3334de`.

## Next
- Capture a UID-attributed Facebook flow or other reliable app-received-byte evidence; the current TUN summaries and delayed Android netstats cannot establish whether the Meta traffic belongs to Facebook.
- Keep Flip7 in DNS mode and preserve `unmetered-only`; use only short Firewall captures and restore DNS afterward.
