# Pi3 ZeroTier exit routing

## Verified state (2026-12-23)

- Pi3 has IPv4 forwarding enabled. Live rules and `/etc/iptables/rules.v4` both contain the `.194` SNAT and forwarding policy; `iptables` v1.8.2 uses the nftables backend and `netfilter-persistent` is enabled. Pi3 has no IPv6 default route, so IPv6-only egress fails.
- s6 runs Rethink `v0.5.8-369-ga6b9111f2` (source commit `a6b9111f216e9d41be53bbf90ca75eb11685d217`) with an AAR verified from Firestack `origin/n2` commit `8c67cc0420fc66836e6bd25c138325bc2f3334de`. Its ZeroTier CLI is `1.16.2` (commit `44391674f62d2f2cea61e2be5cfa3034b039c1eb`).
- s6 is `OK` on `modest_henry` (`192.168.194.6`) and accepts the advertised `0.0.0.0/0` route via Pi3 `.194.3`. In DNS mode with Pi3 disabled, traceroute used Wi-Fi (`10.0.0.2`, then `10.1.20.1`). In DNS+Firewall with Pi3 disabled, traceroute also used Wi-Fi and public IPv4 egress was `88.157.116.13`. With Pi3 enabled, DNS and DNS+Firewall both started at `.194.3` and returned public egress `82.1.79.142`.
- Proxy Lockdown is off; the ZeroTier exit route works without it. The public destinations checked are attributed to the phone peers, not shown as ZeroTier addresses.

## Other checks

- An earlier controlled A/B loaded Facebook with Firewall and DNS+Firewall while Rethink's `unmetered-only` policy was retained. Current access remains unverified after the captive Wi-Fi failure; see [Facebook diagnosis](facebook-firewall-connectivity.md).
- Current SSH verification is in [management SSH notes](management-ssh.md); other device checks remain tracked in `GOAL.md`.

## Latest route recheck (2026-12-23)

- s6 is in DNS+Firewall with VPN active and both ZeroTier networks `OK`. The direct Wi-Fi and Pi3 route comparison above was rerun after installing the DNS-mode route fix. `modest_henry` was restored and confirmed `OK` after the test.
- The source fix in `BraveVPNService` skips Android `VpnService.Builder.allowFamily()` while an authorized ZeroTier default route exists, which otherwise bypassed the route in DNS mode. The fix is installed on s6; DNS-mode traceroute via Pi3 was previously verified there after installation.
- Flip7 was last confirmed on older Rethink `c969f1f41`; the user later reported switching it to DNS mode. The current SSH alias could not reach `192.168.192.7:8022`, and no ADB transport for its serial was available, so its installed version, current network state, and exit route could not be rechecked. Do not treat prior Flip7 route observations as proof of the current build.
