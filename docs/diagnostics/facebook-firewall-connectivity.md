# Flip7 Facebook / Rethink diagnosis

## Current state (2026-12-22)

- Flip7 Rethink `v0.5.8-297-gcca901b57` is active in DNS+Firewall mode. `VILAGALE` is unmetered Wi-Fi; ZeroTier is connected only to `.192` management, not `.194`/Pi3.
- Facebook UID 10713 is allowed by Rethink on `unmetered-only`, has no firewall block, and is included in VPN UID ranges. Android background networking is allowed (matching Chrome); Data Saver is off.
- Facebook is still failing. Keep GOAL progress at 0% until repeated uncached loading works with Firewall active.

## Evidence

- Facebook logs DNS success through VPN netId 155, then TCP attempts to Meta addresses and `SO_ERROR: Connection refused` / `network disconnected`. Rethink has no Facebook UID query or connection record, even during a brief level-0 capture. The matching background-network setting did not help.
- Android's `TRACK_DEFAULT` for Facebook is satisfied by the VPN (netId 155). Facebook also listens for non-VPN Wi-Fi changes, but that does not prove a socket is bound to Wi-Fi. Android lockdown is off.
- Rethink does log `graph.facebook.com` and connections for Instagram UID 10399. That is not evidence of Facebook UID 10713 traffic.
- Android's TCP logger labels both Facebook and successfully logged Termux connections as netId 154; this does not prove a Wi-Fi bypass. UID route lookup selects `tun0`.
- Earlier, Facebook reached `login-success` in DNS-only and succeeded when temporarily excluded from the VPN, but the visible feed may be cached and did not reliably refresh. A temporary allow-all Rethink policy did not fix the normal VPN path.
- A fresh DNS-only virtual-display refresh showed a different feed item, but Facebook still had no Rethink flow record; this is not enough to prove uncached loading. DNS+Firewall was restored afterward.
- Chrome and Termux can connect through Rethink. Pi3 is not involved in the current test.

## Next step

Find why Facebook's VPN-path TCP attempts fail after DNS succeeds, and why Rethink records no UID 10713 flow. Obtain direct socket-route evidence; do not infer bypass from netId 154 alone. Keep the unmetered-only policy and 0% tracker until uncached Facebook data loads repeatedly with Firewall active.
