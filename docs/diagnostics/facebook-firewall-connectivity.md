# Flip7 Facebook / Rethink firewall diagnosis

## Current evidence (2026-12-20)

- Flip7 is on validated, unmetered `VILAGALE` Wi-Fi. Rethink is restored to `dns-firewall`, VPN active, Proxy Lockdown off, IP version `auto`, and Pi3 routing is not involved.
- Facebook UID 10713 is allowed with `unmetered-only` policy and no app firewall rule. Android assigns its default network to Rethink’s VPN; the VPN includes UID 10713, reports `bypassable=false`, and has no excluded apps.
- Fresh Facebook launches logged `getaddrinfo(): No address associated with hostname` in both DNS-only/`auto` and DNS+Firewall/IPv4-only modes. A fresh DNS+Firewall/IPv4 launch with Android Private DNS explicitly off produced the same errors and Tigon `Connection refused` to `57.144.62.8` on ports 5222, 443, and 80. Settings were restored.
- Rethink recorded DNS requests for Facebook domains from Messenger UID 10627 (`com.facebook.orca`) and Instagram UID 10399, but none from Facebook UID 10713. No Facebook UID connection or DNS flow was recorded. Do not attribute other Meta app traffic to Facebook.
- Earlier supposed DNS-only refreshes used an upward swipe and only scrolled cached feed items; they are not evidence of fresh access. Fresh app startup itself still fails in DNS-only mode.
- Termux HTTPS to `www.facebook.com` returned HTTP 200 at `57.144.62.1`. A Termux request to `chat-e2ee-mini.facebook.com` pinned to `57.144.62.8` reached that IP but received an empty HTTP reply / TLS EOF. These are not Facebook UID tests.
- Host ADB works over USB (`R5CY92SPL0K`) and paired wireless (`10.1.20.72:41235`). The user reports paired localhost ADB also works on Flip7.
- Flip7 runs `v0.5.8-197-gdc5fc57ac` (backend commit `dc5fc57ac85ae405fa36197314c2220cb88409da`). No guessed allow rule has been added.

## Test history

| Test | Result |
| --- | --- |
| Fresh launch, DNS-only, IP `auto` | Resolver errors persist. |
| Fresh launch, DNS+Firewall, IPv4-only, Private DNS off | Resolver and connection errors persist; no UID 10713 Rethink flow. |
| Messenger / Instagram DNS | Other Meta apps generated DNS records; not proof for Facebook. |
| Termux HTTPS | Generic Facebook site reached; not a Facebook UID test. |

## Next step

Trace why Facebook’s resolver/socket attempts fail before any UID 10713 flow reaches Rethink, even though Android assigns the app to the VPN and the VPN includes the UID. Compare a truly fresh DNS-only and DNS+Firewall request after confirming the UI action, and inspect the app’s actual destination connection path. Keep progress at 0% until repeated uncached Firewall-mode loads pass; then verify the unmetered-only restriction still blocks metered networks.
