# Flip7 Facebook connectivity with Rethink firewall

Keep this log current whenever a Facebook connectivity test is run. Record the
phone, Rethink version/mode, VPN state, Wi-Fi policy, routing/ZeroTier state,
the exact test action and time, and the result. Separate observed facts from
hypotheses; do not mark a test successful based only on cached content or
traffic counters.

## Current baseline — 2026-12-19

| Check | Flip7 result |
| --- | --- |
| Installed Rethink | `v0.5.8-161-g2763da99f` (`2763da99fc397795bad464e146f41608dbd94b73`) |
| Mode / VPN | `firewall`; requested and active, state `working` |
| Facebook policy | `unmetered-only`; `allowed: true`; firewall policy `none` |
| Wi-Fi | `VILAGALE`, `10.1.20.72/22`; Android reports active, validated, and not metered |
| ZeroTier | Only management network `insane_puskas` (`192.168.192.7/24`) is joined; the Pi3 exit network is not currently joined |
| Recent Facebook-attributed Rethink logs | Empty (`rethinkctl logs --package com.facebook.katana --limit 30`) |
| User-visible result | Facebook is still not working while Rethink firewall is enabled |
| ADB | Flip7 is available over USB on local ADB server port 15041; SSH access also works |

The empty Rethink log is not evidence that Facebook made no network attempt.
During a user-triggered refresh at about 19:16-19:19 WET, Facebook's Android
process log showed TCP connection failures to `157.240.5.41` on ports 80, 443,
and 5222, with `errno = 111 (Connection refused)`; another socket reported
`No route to host, Operation not permitted`. Android's UID-specific route lookup
for Facebook UID 10713 selected `tun0` via table 1403 (`10.111.222.1`), so the
attempt was routed into Rethink. Rethink's package-filtered traffic log remained
empty, and its process log did not show a matching Facebook flow in the captured
window. This localizes the missing evidence to the path between Android's TUN
routing and Rethink's recorded flow, but does not yet prove which layer rejects
the connection. Facebook's process did resolve one IP via the system resolver.
The user did not separately confirm whether uncached content loaded during this
specific capture.

## Latest controlled refresh — 2026-12-19, about 19:43 WET

Facebook was opened and refreshed by tapping its on-screen retry control on the
scrcpy virtual display. Rethink was in `firewall` mode, the VPN was active and
working, and the Facebook policy remained `unmetered-only` with firewall rule
`none`. The phone was on the same unmetered `VILAGALE` Wi-Fi recorded above;
ZeroTier exit routing was not enabled. The screenshot showed cached feed content
and a persistent “Stories couldn't load” error after the retry.

At 19:43:30, Android logcat for Facebook UID 10713 showed TCP connection attempts
to `157.240.212.1:443`; Facebook's networking library later reported
`SO_ERROR: Connection refused`. The app-filtered
`rethinkctl logs --package com.facebook.katana` query was empty. Firestack's
console log had separate Facebook flow records from 19:41–19:42 through `Exit`
to `157.240.212.16`, `.60`, and `.61` on port 443. Two of those flows received
2.3–3.4 KB before the remote side or an intermediary reset the TCP connection;
the third reset without data. These records predate the tapped retry, so they
show that some Facebook flows traverse Rethink but cannot be attributed to this
specific refresh. No Facebook-specific firewall block or policy denial was
found. The current refresh failure's rejecting layer is still unidentified.

After the capture, the three-hour Android screen timeout was reduced to one
minute and `cmd power sleep` turned off Flip7's physical displays. ADB confirmed
both physical panels OFF. This also put the scrcpy virtual displays to sleep; it
did not alter Rethink mode, Wi-Fi, or app policy.

## Previous experiments and observations

These are reports from interactive sessions; exact timestamps, network
conditions, and complete raw logs were not retained. Treat them as leads, not
reproducible verification.

| Setup / action | Outcome | Interpretation / limitation |
| --- | --- | --- |
| DNS-only; user refreshed Facebook | Uncached content loaded | Strong comparison that the app and upstream service can work without the Rethink firewall; does not isolate a particular firewall rule. |
| DNS+Firewall; user refreshed Facebook | Feed stalled; repeated refresh and force-stop/relaunch did not restore uncached content | Confirms the reported failure is associated with firewall-enabled operation, but no contemporaneous flow record was captured. |
| DNS+Firewall; inspected `rethinkctl logs --package com.facebook.katana` | Empty | Insufficient to identify a blocked destination or protocol. |
| Facebook configured `unmetered-only` on unmetered Wi-Fi; firewall rule shown as `none` | App still stalled | The network policy appears permissive for the reported Wi-Fi; this does not prove all required flows pass. |
| Proxy Lockdown disabled | Failure persisted in later reports | Proxy Lockdown is not established as the cause. Keep it off during diagnosis unless a controlled test explicitly varies it. |
| Android logs inspected during an earlier attempt | Facebook UID DNS lookups included NODATA results (`isBlocked=false`); Tigon reported connection refused/network disconnected | Suggests DNS answers or connection setup may be involved, but without timestamps correlated to a controlled refresh it is not causal proof. |
| Controlled refresh with Firewall mode on 2026-12-19; Android UID route and app logcat captured | Facebook connected toward `157.240.5.41` via the Rethink TUN route, then got connection-refused / no-route errors; Rethink's app-filtered traffic records stayed empty | Confirms an actual socket failure despite correct Wi-Fi classification and permissive app policy. Investigate VPN/TUN flow handling and logging before adding an allow rule: no blocked Rethink rule or destination was identified. |
| Virtual-display refresh with Firewall mode on 2026-12-19 at about 19:43 WET | Android reported `SO_ERROR: Connection refused`; Firestack separately logged Facebook TCP flows that received data before peer resets; app-filtered traffic records remained empty | Shows some flows get through Rethink's app policy and reach remote endpoints. A blanket allow rule is not supported by this evidence; investigate why app-level sockets fail and improve attribution in the app-filtered log. |
| Termux `curl` to `graph.facebook.com` through Rethink | Reached server and received HTTP 400 | Proves only that this Termux request reached that endpoint; it does not verify Facebook app UID policy or the app's required services. |
| Earlier session showed increased Facebook UID network counters and Stories rendered | Some bytes/UI content appeared | Not a pass: cached or partial content can mask the connectivity failure. The user later confirmed Facebook remained unusable. |

## Next controlled experiment

1. Keep Flip7 on its unmetered Wi-Fi; record SSID/network status, Rethink
   version, mode, VPN state, ZeroTier/exit route state, Facebook policy, and
   Proxy Lockdown state. Do not change several variables at once.
2. Record the current time, query the recent Facebook logs, bring Facebook to
   the foreground, and trigger one refresh. Record the time and query Rethink
   logs again immediately, including blocked and allowed flows if supported.
3. If Rethink still records no Facebook flow, capture Android logcat for the
   Facebook UID/process and inspect UID-level byte counters over the same
   interval. Distinguish DNS failure, socket refusal, timeout, and no attempt.
4. Repeat the same refresh in DNS-only as the control, then restore the
   firewall-enabled mode. Change one candidate policy or route at a time and
   record whether uncached content loads.
5. A fix is verified only when uncached Facebook content loads repeatedly in
   firewall-enabled mode on unmetered Wi-Fi, and the test also confirms it
   remains unavailable on mobile or metered Wi-Fi.
