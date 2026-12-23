# Flip7 Facebook / Rethink diagnosis

## Current state
- Latest device check (2026-12-23): Flip7 is on Rethink `c969f1f41` in DNS mode with VPN active. After Wi-Fi was reconnected to saved unmetered `VILAGALE` (`10.1.20.72`), Android reported `captive=true`; mobile data remains off. Before reconnecting, Facebook DNS records were unblocked but `SEND_FAIL`, and Rethink's DoH requests reported `network is unreachable`. A bounded HTTPS request after reconnect timed out. Android denied launching CaptivePortalLogin directly (`MAINLINE_NETWORK_STACK`); Flip7 is locked, so no portal credentials were entered and firewall-mode access remains untestable.
- During that A/B, Samsung's Facebook setting was `Mobile data or Wi-Fi`; Android mobile data was globally off, and Wi-Fi `VILAGALE` was validated and marked `NOT_METERED`.

## Findings
- Controlled A/B on 2026-12-23: with cellular data disabled and Rethink set to `unmetered-only`, Samsung's Wi-Fi-only setting timed out in Firewall mode and produced no fresh Rethink flow. Changing only Samsung to Mobile data or Wi-Fi returned search results and produced allowed flows. Unique searches returned results under both Firewall and DNS+Firewall; DNS+Firewall logs showed fresh Facebook DNS answers and allowed CDN connections. No Rethink firewall allow rule was needed.
- Android's Block connections without VPN setting also caused a timeout when enabled, even with Samsung set to Mobile data or Wi-Fi. It was turned back off. No matching Rethink deny rule was observed. Android connection telemetry alone did not establish a bypass.
- Final verification: Rethink reports Facebook `unmetered-only`, VPN working, DNS+Firewall, and packet capture off. Android reports mobile data off and Wi-Fi `VILAGALE` `NOT_METERED`; the Samsung app list visibly shows `Mobile data or Wi-Fi` for Facebook. The Rethink CLI policy maps `unmetered-only` to blocking metered traffic, including metered Wi-Fi.

## Conclusion
- Facebook now loads under Firewall and DNS+Firewall while Rethink's `unmetered-only` policy remains active. Samsung's separate Wi-Fi-only preference was the differentiating condition; its exact interaction with Rethink's VPN remains unproven. Keep the Rethink policy as the metered-network restriction.
- Current failure is at the Wi-Fi portal: Rethink reports the network captive and cannot reach its DoH resolver. Recheck Facebook and Pi3 routing after VILAGALE portal authentication; the historical firewall A/B does not establish current behavior.
