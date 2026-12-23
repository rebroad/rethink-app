# Flip7 Facebook / Rethink diagnosis

## Current state
- Flip7 is back in DNS mode with Rethink active. Packet capture and Proxy Lockdown are off; Facebook remains allowed with `unmetered-only` policy and no app firewall rule.
- Facebook Firewall access is unresolved; keep GOAL progress at 0% until fresh content loads in Firewall mode.

## Findings
- Controlled A/B on 2026-12-23 in Firewall mode: with cellular data disabled and Rethink set to `unmetered-only`, Facebook timed out with Samsung set to Wi-Fi only and produced no fresh Rethink Facebook flow. Changing only Samsung to Mobile data or Wi-Fi returned search results and produced allowed TCP/UDP 443 flows. Restoring Wi-Fi only reproduced the timeout. This implicates Samsung's per-app Wi-Fi-only setting, but the path discrepancy remains unresolved.
- With Samsung set to Mobile data or Wi-Fi, enabling Android's Block connections without VPN setting also caused a timeout and no fresh Rethink flow; the setting was turned back off. Android UID `10713` connection telemetry to Meta `157.240.212.16:443` does not itself prove a bypass. No matching Rethink deny rule was observed, so do not add a firewall allow rule yet.
- A separate DNS-mode dump showed VPN netId `161` includes UID `10713`, uses Wi-Fi netId `154` as its underlay, and is Facebook's tracked default network; Android reported no background-data block.

## Next
- Compare packet/flow evidence in Firewall mode under Samsung Wi-Fi-only versus Mobile data or Wi-Fi, with cellular data disabled and Rethink's unmetered-only policy retained; identify why the Wi-Fi-only case does not complete and preserve the safe policy.
