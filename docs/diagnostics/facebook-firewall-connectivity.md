# Flip7 Facebook / Rethink diagnosis

## Current state
- Latest device check (2026-12-23): Flip7 is on Rethink `c969f1f41` in DNS mode with VPN active. The firewall-mode Facebook result below is a controlled earlier test, not a current-mode verification. Connection logging is on; packet capture and Proxy Lockdown were off during the test. Facebook is allowed with `unmetered-only` policy and no app firewall rule.
- Samsung's Facebook setting is `Mobile data or Wi-Fi`; Android mobile data is globally off. Wi-Fi `VILAGALE` is validated and marked `NOT_METERED`.

## Findings
- Controlled A/B on 2026-12-23: with cellular data disabled and Rethink set to `unmetered-only`, Samsung's Wi-Fi-only setting timed out in Firewall mode and produced no fresh Rethink flow. Changing only Samsung to Mobile data or Wi-Fi returned search results and produced allowed flows. Unique searches returned results under both Firewall and DNS+Firewall; DNS+Firewall logs showed fresh Facebook DNS answers and allowed CDN connections. No Rethink firewall allow rule was needed.
- Android's Block connections without VPN setting also caused a timeout when enabled, even with Samsung set to Mobile data or Wi-Fi. It was turned back off. No matching Rethink deny rule was observed. Android connection telemetry alone did not establish a bypass.
- Final verification: Rethink reports Facebook `unmetered-only`, VPN working, DNS+Firewall, and packet capture off. Android reports mobile data off and Wi-Fi `VILAGALE` `NOT_METERED`; the Samsung app list visibly shows `Mobile data or Wi-Fi` for Facebook. The Rethink CLI policy maps `unmetered-only` to blocking metered traffic, including metered Wi-Fi.

## Conclusion
- Facebook now loads under Firewall and DNS+Firewall while Rethink's `unmetered-only` policy remains active. Samsung's separate Wi-Fi-only preference was the differentiating condition; its exact interaction with Rethink's VPN remains unproven. Keep the Rethink policy as the metered-network restriction.
