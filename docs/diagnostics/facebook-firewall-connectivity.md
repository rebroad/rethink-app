# Flip7 Facebook / Rethink diagnosis

## Current state (2026-12-22)

- Flip7 Rethink `v0.5.8-297-gcca901b57` is active in DNS+Firewall mode. `VILAGALE` is unmetered Wi-Fi; ZeroTier is connected only to `.192` management, not `.194`/Pi3.
- Facebook UID 10713 is allowed by Rethink on `unmetered-only`, has no firewall block, and is included in VPN UID ranges. Android background networking is allowed (matching Chrome); Data Saver is off.
- Facebook is still failing. Keep GOAL progress at 0% until repeated uncached loading works with Firewall active.

## Evidence

- Facebook logs DNS success through VPN netId 155, then TCP attempts to Meta addresses and `SO_ERROR: Connection refused` / `network disconnected`. Rethink has no Facebook UID query or connection record, even during a brief level-0 capture. The matching background-network setting did not help.
- Android's `TRACK_DEFAULT` for Facebook is satisfied by the VPN (netId 155). The VPN is non-bypassable; Facebook's non-VPN Wi-Fi listeners do not prove socket binding. Android lockdown is off.
- Android's `TRACK_DEFAULT`/`NOT_VPN` callback and `TcpMetricsLogger` netId are telemetry, not proof of a socket's egress route; the UID route lookup and Rethink flow records are the route evidence.
- Rethink does log `graph.facebook.com` and connections for Instagram UID 10399. That is not evidence of Facebook UID 10713 traffic.
- Android's TCP logger labels both Facebook and successfully logged Termux connections as netId 154; this does not prove a Wi-Fi bypass. UID route lookup selects `tun0`.
- Facebook and Chrome also match in Android App info (`Manage app if unused` enabled), background app-op, standby bucket, and explicit data-policy state; no Android per-app network-setting difference was found.
- In a live DNS+Firewall run, Android logged successful Facebook DNS requests through VPN netId 155 and repeated TCP connects to `57.144.62.141:443`, while Rethink had no flow or console record for Facebook UID 10713. Its UID route selected `tun0`; other Meta UIDs did appear in Rethink logs. A temporary VPN exclusion changed the UID route to Wi-Fi but did not visibly refresh the feed; exclusion was cleared and DNS mode restored.
- Earlier, Facebook reached `login-success` in DNS-only and succeeded when temporarily excluded from the VPN, but the visible feed may be cached and did not reliably refresh. A temporary allow-all Rethink policy did not fix the normal VPN path.
- A fresh DNS-only virtual-display refresh showed a different feed item, but Facebook still had no Rethink flow record; this is not enough to prove uncached loading. DNS+Firewall was restored afterward.
- Chrome and Termux can connect through Rethink. Pi3 is not involved in the current test.
- Source inspection: Firestack invokes Rethink's flow callback for TCP proxy and error paths; Rethink logs and persists each callback when logging is enabled. Other apps produce those records, but Facebook does not. Its failed connect is therefore not reaching the normal flow callback, or Facebook has an app-specific callback gap.

## Next step

Trace Facebook's packet at the TUN/Firestack callback boundary to distinguish Android delivery from an app-specific Firestack omission. Do not infer bypass from netId 154 alone. Keep the unmetered-only policy and 0% tracker until uncached Facebook data loads repeatedly with Firewall active.
