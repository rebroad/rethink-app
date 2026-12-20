# Pi3 ZeroTier exit routing

## s6 verification (2026-12-20)

- s6 joined `modest_henry` (`83048a063276395a`) as `192.168.194.6`; Rethink was active in DNS+Firewall mode with the advertised default route via Pi3 `192.168.194.3`.
- Before the fix, HTTPS egress worked through Pi3, but traceroute replies were lost. Pi3 allowed related ICMP only to Flip7 `.194.7`; earlier private-source reject rules caught replies to s6 `.194.6`.
- Widened that related-ICMP exception to `192.168.194.0/24` in `/etc/iptables/rules.v4` and applied it live. `iptables` uses the nftables backend and `netfilter-persistent` is active. The `.194` SNAT and forwarding rules are also persisted there.
- After the fix, s6 traceroute reached `8.8.8.8` in 9 hops in both DNS+Firewall and DNS modes. Hop 1 was Pi3 `.194.3`; later hops included `192.168.0.1` and ISP routers. s6’s HTTPS egress address matched Pi3 (`82.1.79.142`). s6 was restored to DNS+Firewall.
- With `modest_henry` disabled, s6 also reached `8.8.8.8` directly over Wi-Fi in both DNS and DNS+Firewall modes; the first hops were `10.0.0.2` and `10.1.20.1`. Re-enabling the network restored the default route through Pi3 `.194.3`.
- Proxy Lockdown remained off throughout; the ZeroTier exit route works without enabling it.
- After reinstall, s6 reported Rethink IP mode `ipv4`; an IPv6 HTTPS egress check failed to connect while the Pi3 route was active. This check is s6-only.
- Updated s6 over USB with Rethink `v0.5.8-244-ga712dbf42` and the Termux CLIs. Build provenance is Firestack `origin/n2` `8c67cc0420fc66836e6bd25c138325bc2f3334de`; ZeroTier CLI reports commit `44391674f62d2f2cea61e2be5cfa3034b039c1eb`. Rethink logging is enabled; package-filtered and blocked-only CLI log queries returned records.
- The current build recipe compiled successfully with Firestack `origin/n2` `8c67cc0420fc66836e6bd25c138325bc2f3334de` and ZeroTierOne `exp3` `44391674f62d2f2cea61e2be5cfa3034b039c1eb`; all 9 `ZeroTierVpnRoutesTest` and 22 `RethinkControlServerTest` tests passed. This host build was not installed on s6.
- Current `zerotier-cli stats` shows the spider-web marker only for `.192`/`.194` network addresses. Pi3's own public endpoint appears under Pi3; forwarded public destinations checked (Meta and Google) appear under s6.

Flip7 route verification remains pending; it is currently in use and was switched to DNS mode.
