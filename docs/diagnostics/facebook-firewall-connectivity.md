# Flip7 Facebook / Rethink diagnosis

## Current state
- Flip7 is back in DNS mode with Rethink active. Packet capture and Proxy Lockdown are off; Facebook remains allowed with `unmetered-only` policy and no app firewall rule.
- Facebook Firewall access is unresolved; keep GOAL progress at 0% until fresh content loads in Firewall mode.

## Findings
- Controlled A/B on 2026-12-23: with mobile data disabled and Rethink set to `unmetered-only`, a unique search timed out in DNS+Firewall with Samsung set to Wi-Fi only. Changing only Samsung to Mobile data or Wi-Fi returned results and produced allowed TCP/UDP 443 flows with Facebook sockets on Rethink's `10.111.222.1` TUN address. Restoring Wi-Fi only reproduced the timeout.
- A fresh unique search in pure Firewall mode also timed out. Android repeatedly logged Facebook UID `10713` connecting to Meta `157.240.212.16:443`; Rethink's latest Facebook flow row was about 25 minutes older, with no matching Meta packet in the captured TUN logs. A subsequent live DNS-mode dump showed VPN netId `161` includes UID `10713`, has Wi-Fi netId `154` as its underlay, and is Facebook's tracked default network; Android reported no background-data block. The `netId=154` connect telemetry may reflect the VPN underlay, so it does not by itself prove a bypass. No Rethink deny rule was observed.
- The A/B implicates Samsung's Wi-Fi-only setting, but the path discrepancy remains unresolved. Do not add a firewall allow rule without a matching Rethink block.

## Next
- Compare packet/flow evidence in Firewall mode under Samsung Wi-Fi-only versus Mobile data or Wi-Fi, with cellular data disabled and Rethink's unmetered-only policy retained; identify why the Wi-Fi-only case does not complete and preserve the safe policy.
