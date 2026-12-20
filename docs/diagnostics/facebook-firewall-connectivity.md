# Flip7 Facebook / Rethink firewall diagnosis

## Current evidence (2026-12-20)

- Flip7 is on validated, unmetered `VILAGALE` Wi-Fi. Rethink is restored to `dns-firewall`, VPN active, Proxy Lockdown off, IP version `auto`, and Pi3 routing is not involved.
- Facebook UID 10713 is allowed with `unmetered-only` policy and no app firewall rule. Android assigns its default network to Rethink’s VPN; the VPN includes UID 10713, reports `bypassable=false`, and has no excluded apps.
- Fresh Facebook launches logged `getaddrinfo(): No address associated with hostname` in both DNS-only/`auto` and DNS+Firewall/IPv4-only modes. A fresh DNS+Firewall/IPv4 launch with Android Private DNS explicitly off produced the same errors and Tigon `Connection refused` to `57.144.62.8` on ports 5222, 443, and 80. Settings were restored.
- On 2026-12-20, a fresh Facebook process with DNS+Firewall active reproduced repeated resolver errors and Tigon `Connection refused`; its feed did not load new content. With Rethink stopped, a fresh launch produced no matching Tigon/resolver errors during the 12-second capture. Pull-to-refresh while stopped changed the visible feed, but the items were hours old, so that alone does not prove an uncached fetch.
- Rethink recorded DNS requests for Facebook domains from Messenger UID 10627 (`com.facebook.orca`) and Instagram UID 10399, but none from Facebook UID 10713. No Facebook UID connection or DNS flow was recorded. Do not attribute other Meta app traffic to Facebook.
- Android routes UID 10713 through `tun1`; its Rethink policy is `unmetered-only`, allowed, with no app rule. The Universal firewall UI confirms **Block any app not in use** is off (count 0), and no background-block event was logged. Background blocking is ruled out; the absent UID 10713 records remain unexplained.
- During a virtual-display pull-to-refresh in DNS+Firewall mode, Facebook logged resolver failures and TCP connection refusals to `57.144.62.1:443` and `163.70.151.41:80`. Rethink still had no UID 10713 connection or DNS records, while the CLI confirmed the app policy and mode. Raising Rethink logging verbosity did not expose a Facebook flow.
- Messenger UID 10627 DNS resolves `chat-e2ee-mini.facebook.com` through Rethink. Its UDP/443 flow is allowed by firewall policy (`No Rule`) but later closes with `connection was refused`; this is Messenger traffic, not proof about Facebook UID 10713.
- Earlier supposed DNS-only refreshes used an upward swipe and only scrolled cached feed items; they are not evidence of fresh access. Fresh app startup itself still fails in DNS-only mode.
- Termux HTTPS to `www.facebook.com` returned HTTP 200 at `57.144.62.1`. A Termux request to `chat-e2ee-mini.facebook.com` pinned to `57.144.62.8` reached that IP but received an empty HTTP reply / TLS EOF. These are not Facebook UID tests.
- Host ADB works over USB (`R5CY92SPL0K`) and paired wireless (`10.1.20.72:41235`). The user reports paired localhost ADB also works on Flip7.
- Flip7 runs `v0.5.8-197-gdc5fc57ac` (backend commit `dc5fc57ac85ae405fa36197314c2220cb88409da`). No guessed allow rule has been added.

## Test history

| Test | Result |
| --- | --- |
| Fresh launch, DNS-only, IP `auto` | Resolver errors persist. |
| Fresh launch, DNS+Firewall, IPv4-only, Private DNS off | Resolver and connection errors persist; no UID 10713 Rethink flow. |
| Fresh launch and pull-to-refresh, DNS+Firewall vs VPN stopped | With VPN active, Facebook resolver/Tigon errors recur and no UID 10713 Rethink record appears. VPN-stopped control had no matching errors in 12 seconds; changed feed content is not enough to prove a fresh server response. |
| Virtual-display refresh, DNS+Firewall, 2026-12-20 | Android logs resolver failures and refused TCP connects to Meta IPs; route lookup is `tun1`, but Rethink records no UID 10713 flow. |
| Messenger / Instagram DNS | Other Meta apps generated DNS records; not proof for Facebook. |
| Termux HTTPS | Generic Facebook site reached; not a Facebook UID test. |

## Next step

Trace why Facebook’s resolver/socket attempts fail before any UID 10713 flow reaches Rethink, even though Android assigns the app to the VPN and the VPN includes the UID. Identify the actual destination/UID path and obtain a direct-Wi-Fi control that proves an uncached response. Keep progress at 0% until repeated uncached Firewall-mode loads pass; then verify the unmetered-only restriction still blocks metered networks.
