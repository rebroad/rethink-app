# Flip7 Facebook / Rethink firewall diagnosis

## Current evidence (2026-12-20)

- Flip7 is on validated, unmetered `VILAGALE`. Rethink DNS+Firewall is active, Proxy Lockdown is off, and Android always-on VPN lockdown is on with an empty exemption list. VPN netId 367 is the default, non-bypassable, and its UID range includes Facebook UID 10713; Wi-Fi is netId 319 and the VPN underlay. No Pi3 route is active. Android OEM deny chain is disabled; Facebook is allowed by it.
- CLI reports Facebook allowed with `unmetered-only` policy and `firewall: none`. Rethink has no Facebook flow or DNS records during repros; Android logs repeated TCP/443 connects to Meta addresses and Facebook Tigon reports `errno=111 (Connection refused)`. DNS result 7 (`NODATA`) lacks query-type context and may be ordinary AAAA misses.
- On virtual display 118, Facebook shows its feed, but two pull-to-refresh gestures produced no visible change. The display is not evidence that fresh data loaded. The latest Rethink package and console queries still have no UID 10713 records.
- Do not infer direct bypass from `TcpMetricsLogger netId=319`: Android reports the same underlay netId for successful Termux HTTPS flows that Rethink records. Socket binding and the point of Facebook's refusal remain unproven; there is no explicit Android lockdown-block event.
- Control: Termux HTTPS to Facebook endpoints succeeded with HTTP 200 while Rethink and lockdown were active. An earlier pinned-IP request also had a matching Rethink allowed flow. This shows the tested endpoint and Rethink egress can work, but does not explain Facebook's app-specific failure.
- Earlier `BLOCKED 10713 ...:40` entries were from Facebook cached/background after a scrcpy crash, not the foreground repro. DNS-only and Rethink-stopped comparisons did not prove fresh feed data, so they are inconclusive.

## Next step

Capture Android-side evidence that identifies why Facebook's socket fails before Rethink records a flow. Do not treat Wi-Fi netId alone as proof of bypass. Keep progress at 0% until repeated uncached Facebook loads succeed in DNS+Firewall mode and the unmetered-only restriction is verified against metered networks.
