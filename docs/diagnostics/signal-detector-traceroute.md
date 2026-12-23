# Signal Detector traceroute

## Flip7, 2026-12-20

- DNS-only with Rethink VPN active: `8.8.8.8` reached at hop 12.
- DNS+Firewall with Rethink VPN active: passed twice at hop 12 with latency (46.8 ms and 67.7 ms).
- Root cause: Firestack reused the app's ICMP buffer for its separate probe socket. The socket reply could replace the app's ICMP identifier/sequence, so Android discarded the injected reply. Copying the probe buffer preserves the app's original identifier/sequence.
- Firestack `origin/n2` fix: `8c67cc04`; regression test covers the identifier mismatch. Rethink backend commit: `8a9c441ef`.
- At test time, Flip7 was in DNS+Firewall with VPN active, Proxy Lockdown off, and only the `.192` management ZeroTier network enabled.
- 2026-12-23: Signal Detector is allowed with `firewall=none` on both phones; no persistent app exception is needed for its traceroute.
