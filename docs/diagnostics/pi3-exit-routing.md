# Pi3 ZeroTier exit routing

## Live verification (2026-12-23)

- Both phones run Rethink `v0.5.8-375-gdc9338d0b` with the VPN active. Firestack `origin/n2` is `8c67cc0420fc66836e6bd25c138325bc2f3334de`. `modest_henry` (`83048a063276395a`) is `OK` at `192.168.194.6` on s6 and `.7` on Flip7.
- With the exit network enabled, traceroute's first hop was Pi3 (`192.168.194.3`) in DNS and DNS+Firewall on both phones. Both reported public IPv4 egress `82.1.79.142`.
- With `modest_henry` disabled, traceroute's first hops were Wi-Fi (`10.0.0.2`, `10.1.20.1`) in DNS and DNS+Firewall on both phones; public IPv4 egress was `88.157.116.13`. The original mode and ZeroTier state were restored afterward.
- IPv6 had no usable egress during the Pi3 route checks: s6 selected IPv4; Flip7 was set to auto but IPv6 traceroute and HTTPS failed with no route. No IPv6 underlay egress was observed.
- Pi3 has `net.ipv4.ip_forward=1` in the live sysctl and `/etc/sysctl.conf`; `netfilter-persistent` is enabled. Live rules and `/etc/iptables/rules.v4` contain `.194` SNAT and forwarding policy, including rejects for private destinations. `iptables v1.8.2` uses the nftables backend. IPv6 has no default route on Pi3.

## Current device modes

- s6: DNS+Firewall, VPN active, both ZeroTier networks `OK`.
- Flip7: DNS, VPN active, both ZeroTier networks `OK`.

Facebook's current firewall-mode check is recorded in [Facebook diagnosis](facebook-firewall-connectivity.md). SSH verification remains in [management SSH notes](management-ssh.md).
