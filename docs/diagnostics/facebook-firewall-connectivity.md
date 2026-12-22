# Flip7 Facebook / Rethink diagnosis

## Current state

- Flip7 Rethink is running in DNS mode. `VILAGALE` is unmetered; Facebook UID 10713 remains allowed on `unmetered-only`, with no temporary VPN exclusion. Last checked 2026-12-22.
- Facebook remains unresolved. Keep GOAL progress at 0% until repeated uncached loading succeeds with Firewall active.

## Findings

- Facebook and Chrome match on Android background-data/app-op state, standby bucket, and `Manage app if unused`; Data Saver is off. Changing Facebook's background-data allowance did not fix it.
- In DNS+Firewall, Android logged Facebook DNS success and repeated TCP connect attempts to `57.144.62.141:443`; Rethink logged no flow or raw console event for UID 10713. Other Meta UIDs did appear. Facebook's UID route lookup selected `tun0`.
- Temporarily excluding Facebook changed its route to direct Wi-Fi, but the feed did not visibly refresh. The exclusion was cleared and DNS mode restored. Earlier apparent loads in DNS mode or while excluded may have shown cached content; a temporary allow-all policy also did not fix Firewall mode.
- `TRACK_DEFAULT`/`NOT_VPN` callbacks and TCP logger netIds do not prove socket egress. Use UID route lookup and Rethink flow records; do not infer bypass from netId 154.
- Firestack TCP proxy/error paths invoke Rethink's flow callback, and Rethink persists callback records when logging is enabled. The missing Facebook UID record leaves packet delivery to the TUN/Firestack boundary unresolved.

## Next step

Trace one Facebook TCP attempt at TUN ingress and the Firestack callback boundary. Keep `unmetered-only`; do not mark progress until uncached Facebook data repeatedly loads with Firewall active.
