# Flip7 Facebook / Rethink firewall diagnosis

## Current evidence (2026-12-20)

- Flip7 is on validated, unmetered `VILAGALE`. Rethink is in DNS+Firewall mode with VPN active, Proxy Lockdown off, IP version `auto`, and no Pi3 route.
- Facebook UID 10713 is allowed, `unmetered-only`, and has no per-app firewall rule. **Block any app not in use** is off (count 0). Android routes UID 10713 through `tun1`; the VPN is non-bypassable and its UID ranges include both Facebook (10713) and Termux (10486).
- Android's tracked default for Facebook remains Rethink's VPN. Facebook also registers Wi-Fi/`NOT_VPN` listeners, but those listener records do not prove its sockets bypass the VPN.
- A fresh virtual-display launch resumes Facebook's `LoginActivity`; Android logcat reports Tigon TCP `Connection refused` (`errno 111`). The app attempts Meta addresses including `57.144.62.8` on ports 80, 443, and 5222, but Rethink records no DNS or connection flow for UID 10713.
- Positive control: Android routes both Facebook UID 10713 and Termux UID 10486 through `tun1`. Termux reaches pinned `www.facebook.com` at `57.144.62.1:443` with HTTP/2 200. It also establishes TCP to `57.144.62.8` on 80, 443, and 5222; Rethink logs those as allowed (`No Rule`). HTTP/TLS on `.8` closes without a response, so this proves TCP reachability, not a valid web service there.
- DNS-only fresh launches also showed resolver errors. With Rethink stopped, a fresh Facebook launch showed no matching errors in a 12-second capture; the visible feed changed to older posts, so that did not prove a fresh server response.
- Messenger UID 10627 and Instagram UID 10399 produce their own Meta DNS/flow records. Do not attribute these to Facebook.
- Current Rethink is `v0.5.8-197-gdc5fc57ac` (`dc5fc57ac85ae405fa36197314c2220cb88409da`). Host ADB works over USB and paired wireless; paired localhost ADB also works on Flip7.

## Next step

Find why Facebook UID 10713’s socket attempts do not appear in Rethink while Termux UID 10486 traffic to the same destinations does. Determine whether Facebook selects or binds a different Android network despite its default UID route going through `tun1`. Keep progress at 0% until repeated uncached Facebook loads succeed in DNS+Firewall mode; then verify the unmetered-only restriction still blocks metered networks.
