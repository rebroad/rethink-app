# Flip7 Facebook / Rethink firewall diagnosis

## Current evidence (2026-12-20)

- Flip7 is on validated, unmetered `VILAGALE`; Rethink is active in `dns-firewall`, Proxy Lockdown is off, and Facebook UID 10713 is allowed by its `unmetered-only` policy. Android's active, non-bypassable VPN has an IPv4 default route and includes UID 10713. Wi-Fi netId 319 is the VPN's underlying network, so TCP metrics naming 319 do not prove bypass.
- DNS-only loaded Facebook story images; DNS+Firewall reproduces the stall. Chrome and a pinned Termux request to Facebook work in DNS+Firewall. A fresh Facebook refresh continues to show cached content and Tigon `errno=111 (Connection refused)` / `getaddrinfo(): No address associated with hostname`.
- Android logs Facebook UID 10713 DNS results as unblocked `NODATA` on VPN netId 367. Rethink has no Facebook DNS or connection rows. Its `onQuery` logger is live (it records Termux UID 10486 resolving `example.com`), but no Facebook query entry appears, even during a brief level-0 capture. The query hostname/type is unknown; cached resolver results remain possible.
- Android Always-on VPN lockdown is enabled with an empty allowlist. It is separate from Rethink Proxy Lockdown. No evidence currently ties Android lockdown to the Facebook failure.

## Next step

Capture the Facebook DNS hostname/type and first failing packet layer. Use a short targeted capture through Rethink's TUN or Android resolver diagnostics; keep mode and app policy unchanged. Facebook remains at 0% until uncached content repeatedly loads in DNS+Firewall and its unmetered-only policy is verified.
