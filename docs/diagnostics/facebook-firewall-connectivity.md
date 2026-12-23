# Flip7 Facebook / Rethink diagnosis

## Current state
- Flip7 is back in DNS mode with Rethink active; packet capture and Proxy Lockdown are off. Facebook is allowed on the current unmetered Wi-Fi (`unmetered-only`, firewall `none`).
- Firewall-mode access remains unresolved; keep GOAL progress at 0% until fresh Facebook data loads with Firewall active.

## Findings
- On 2026-12-23, unique Facebook searches returned results in DNS mode (`codexprobe202612230247`) and timed out in DNS+Firewall (`codexprobe202612230251`). A cold-start Firewall attempt (`codexprobe202612230300`) also showed “Request timed out. Retry.”
- Pure Firewall mode also timed out on a cold-start unique search (`codexpurefirewall20261223`), so the DNS component is not required for the failure.
- During DNS+Firewall, Rethink had an IPv4 default route on `tun0`; its UID range included Facebook UID `10713` and isolated browser UIDs `90236` and `90237`. Yet CLI and DEBUG logs contained no flow for those UIDs during the search. Recent Meta AI (`10409`) and Muse (`10382`) traffic was allowed, but belongs to other apps.
- ADB shell `ss` showed Facebook UID `10713` with established Meta:443 TCP sockets in DNS mode, but no matching sockets after the cold-start Firewall query. Because `ss` also reported a netlink permission error, treat that absence as suggestive, not conclusive.
- On 2026-12-23, a foreground unique search (`codexprobe202612230351`) timed out in DNS+Firewall. Facebook UID `10713` was `TOP` with effective Android background restriction `NONE`; no UID-matched TCP sockets or Rethink allowed/blocked log rows appeared. DNS mode was restored immediately, with Facebook's unmetered-only policy unchanged.
- Forcing Rethink to IPv4-only did not change the cold-start Firewall result: a fresh Facebook query still timed out and no Facebook UID flow appeared. IPv6 preference alone is not the cause.
- Recent blocked rows include system DNS UID `1051` trying TCP/853 to the local Rethink DNS address. Explicitly disabling Android Private DNS stopped new such rows, but Facebook still timed out in pure Firewall mode; these blocks are not the cause.
- No Rethink block has been observed for Facebook, so adding an allow rule has no evidence-based target yet. The missing Facebook UID flow remains the key lead.
- Earlier tests verified general IPv4 egress from Termux in DNS+Firewall, but that does not verify Facebook’s app path. IPv6 failed in both DNS and DNS+Firewall, so it does not explain the mode difference by itself.
- Android background-data restriction was off in prior checks. Proxy Lockdown is off now, and Facebook is currently allowed on the unmetered Wi-Fi.
- Controlled A/B on 2026-12-23: with mobile data disabled, Rethink's Facebook policy `unmetered-only`, and DNS+Firewall active, a fresh unique search timed out with Samsung set to Wi-Fi only. Changing only Samsung's app network setting to Mobile data or Wi-Fi returned results and produced allowed TCP/UDP 443 flows plus established Facebook sockets on Rethink's `10.111.222.1` TUN address. Restoring Wi-Fi only reproduced the timeout. This implicates Samsung's per-app network restriction, but the platform interaction and a safe durable fix remain unresolved. The failed run still had some allowed Facebook startup flows; the unique search itself had no corresponding new flow.
- At 03:48 UTC on 2026-12-23, Android showed Facebook UID `10713` in `CREATED` with `APP_BACKGROUND` effective; this was an idle snapshot, not a foreground retry, so its empty live flow log is inconclusive.
- A live DNS-mode snapshot on 2026-12-23 showed Rethink's VPN as `WIFI|VPN`, `NOT_METERED`, underlying Wi-Fi network `154`; Facebook UID `10713` was inside the VPN UID range and Android reported no effective background-data block while it was foreground. This confirms current DNS-mode association only; it does not prove Firewall-mode capture works.
- Firestack source and AAR were verified against `origin/n2` commit `8c67cc0420fc66836e6bd25c138325bc2f3334de`.

## Next
- Determine how Samsung's Wi-Fi-only app restriction interacts with Android VPN network selection, then fix Facebook while preserving the unmetered-only constraint. Keep Flip7 in DNS mode between short captures.
