# Pi3 ZeroTier exit routing

## Verified state (2026-12-22)

- Both phones run Rethink `v0.5.8-284-g018bc9e99` with Firestack `origin/n2` `8c67cc0420fc66836e6bd25c138325bc2f3334de`. Both are currently in DNS+Firewall with active VPNs and both ZeroTier networks online.
- In DNS and DNS+Firewall, both phones route `traceroute 8.8.8.8` through Pi3 `.194.3`; IPv4 egress is `82.1.79.142`. With `modest_henry` disabled, both reach `8.8.8.8` directly via `10.0.0.2` and `10.1.20.1`, with egress `88.157.116.13`.
- Pi3 forwards `.194` traffic through its saved `/etc/iptables/rules.v4` rules (`iptables` v1.8.2 using the nftables backend); `netfilter-persistent` is enabled. Pi3 has no IPv6 default route, so IPv6-only egress fails.
- Proxy Lockdown is off; the ZeroTier exit route works without it. `zerotier-cli stats` attributes the checked public destinations to the phone peers, not as ZeroTier addresses.

## Remaining

- Facebook still fails to load reliably in Firewall modes; see [Facebook diagnosis](facebook-firewall-connectivity.md).
- Signal Detector traceroute, SSH verification, and other remaining device checks are tracked in `GOAL.md` and [management SSH notes](management-ssh.md).
