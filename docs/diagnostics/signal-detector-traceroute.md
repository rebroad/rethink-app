# Signal Detector traceroute

## Flip7, 2026-12-20

- Host paired ADB works at `10.1.20.72:41235`. Rethink build `f462f975`; Firestack `origin/n2` `46532832`.
- Fix: preserve the TUN ICMP packet's TTL/hop limit through the asynchronous responder and forward router ICMP errors with the original probe quoted.
- DNS mode, VPN active: Signal reached `8.8.8.8` at hop 12 with measured latency.
- DNS+Firewall, VPN active: Signal displayed router hops 4–11, then `*` for hops 12–30. Signal policy is allowed; Rethink ICMP records were not marked blocked. Firestack saw low-TTL probes and router errors, but the app still missed the destination. Not passing yet.
- Firestack `f834c1ee` adds logs for generated ICMP replies and TUN writes. During the next Firewall+DNS trace, the CLI's 200-row console window contained only level-5 records despite log-level 2, so those delivery logs were not available.
- Termux `ping 8.8.8.8` timed out in both DNS and DNS+Firewall; not a useful mode discriminator. ICMP UID attribution is `-1`, so successful Firestack ping records cannot be tied to Signal.
- Proxy Lockdown off; only ZeroTier management network `.192` is enabled. Keep Pi3 routing out of this diagnosis.
- Remaining: find why the destination reply is lost in DNS+Firewall mode. Do not mark complete until Signal displays `8.8.8.8` with DNS+Firewall active.
