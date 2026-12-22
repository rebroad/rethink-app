# Flip7 Facebook / Rethink diagnosis

## Current state

- Flip7 Rethink is running in DNS mode. `VILAGALE` is unmetered; Facebook UID 10713 remains allowed on `unmetered-only`, with no temporary VPN exclusion. Last checked 2026-12-22.
- Facebook remains unresolved. Keep GOAL progress at 0% until repeated uncached loading succeeds with Firewall active.

## Findings

- A fresh virtual-display launch showed the Facebook feed in DNS mode; `ip route get 57.144.62.141 uid 10713` selected Wi-Fi and Rethink had no Facebook flow records. This does not prove a new uncached response or explain Firewall mode.
- In a brief DNS+Firewall run, the same UID route selected `tun0` and the VPN UID range included 10713. Android logged repeated TCP connects to `57.144.62.141:443` followed by Meta's `network disconnected`; Rethink had no fresh Facebook flow or Firestack `ns: tcp` record.
- As a control, Termux received HTTP 200 from the same Meta IP through `tun0`, and Rethink recorded the UID 10486 connection. Facebook's persisted `METERED` status is the internal block-metered setting that implements `unmetered-only`, so it should allow the current Wi-Fi.
- A later foreground refresh failed with `SO_ERROR: Connection refused` for Meta IPs `57.144.62.3` and `157.240.212.23`. Termux received HTTP 200 from both exact IPs in Firewall mode. Facebook's cumulative UID byte counters did not change across the refresh and no current Facebook flow was recorded.
- Android NetPolicy showed Facebook as `TOP` with `effective=NONE`; only background traffic was blocked. This does not explain the foreground failure. Firestack's local AAR sidecar matches `origin/n2` commit `8c67cc0420fc66836e6bd25c138325bc2f3334de`; recent commits there are ICMP-only.
- Android reports Facebook's Wi-Fi `LISTEN` and `TRACK_DEFAULT` network callbacks. These monitor network availability and do not prove which network its sockets use.
- The CLI currently reports Facebook firewall status `none` and no temporary VPN exclusion. Rethink's console still contains an earlier VPN-builder message excluding `com.facebook.katana`; current VPN UID ranges include UID 10713. Treat the old message as a possible stale/configuration mismatch, not proof of the current route.
- Facebook and Chrome match on Android background-data/app-op state, standby bucket, and `Manage app if unused`; Data Saver is off. Changing Facebook's background-data allowance did not fix it.
- In DNS+Firewall, Android logged Facebook DNS success and repeated TCP connect attempts to `57.144.62.141:443`; Rethink logged no flow or raw console event for UID 10713. Other Meta UIDs did appear. Facebook's UID route lookup selected `tun0`.
- Temporarily excluding Facebook changed its route to direct Wi-Fi, but the feed did not visibly refresh. The exclusion was cleared and DNS mode restored. Earlier apparent loads in DNS mode or while excluded may have shown cached content; a temporary allow-all policy also did not fix Firewall mode.
- `TRACK_DEFAULT`/`NOT_VPN` callbacks and TCP logger netIds do not prove socket egress. Use UID route lookup and Rethink flow records; do not infer bypass from netId 154.
- Firestack TCP proxy/error paths invoke Rethink's flow callback, and Rethink persists callback records when logging is enabled. The missing Facebook UID record leaves packet delivery to the TUN/Firestack boundary unresolved.

## Next step

Trace one Facebook TCP attempt before TUN ingress to determine why Android reports refusal without a UID byte increase or Firestack callback. Keep `unmetered-only`; do not mark progress until uncached Facebook data repeatedly loads with Firewall active.
