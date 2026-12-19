# Flip7 Facebook / Rethink firewall diagnosis

## Current state

- Flip7, 2026-12-19: Rethink `firewall`, VPN working; unmetered `VILAGALE` Wi-Fi.
- Facebook UID 10713 is allowed by its `unmetered-only` policy; Proxy Lockdown is off. Pi3 exit routing is not involved.
- Facebook still stalls in Firewall mode. DNS-only previously loaded content.
- `rethinkctl` has no Facebook-attributed flow/block records.

## What the evidence says

- During Firewall-mode refreshes, Android logged successful DNS and Facebook TCP connection failures (`Connection refused` / `EINPROGRESS`).
- Firestack logged TCP/443 packets queued from the TUN, but no matching Facebook flow callback or Rethink connection row. Existing tuple logs omit IPs, so packets cannot yet be correlated with Facebook's UID-tagged sockets.
- No Facebook firewall denial or destination to allow has been identified. Do not add a guessed allow rule or attribute unrelated Meta-IP records to Facebook.
- One virtual-display retry changed the feed and cleared the Stories error, but uncached content was not confirmed; treat it as inconclusive.

## Previous tests

| Test | Result |
| --- | --- |
| DNS-only, user refresh | Content loaded (historical comparison). |
| Firewall, refresh / force-stop and relaunch | Stalled; later Android logs showed socket failures. |
| Unmetered-only policy; Proxy Lockdown off | Still stalled. |
| Termux request to `graph.facebook.com` | HTTP 400; does not test Facebook's UID or required services. |

## Next step

Build and install Firestack with IPs in verbose TUN tuple logs, then capture one Firewall-mode refresh and correlate destination IPs with Android UID 10713 socket logs. Restore normal logging and keep the physical cover display off afterward. Only consider a policy change once a blocked Facebook flow is identified. A pass requires repeated uncached loads in Firewall mode on unmetered Wi-Fi and a check that Facebook remains unavailable on mobile/metered networks.
