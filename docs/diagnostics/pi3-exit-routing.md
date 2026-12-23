# Pi3 ZeroTier exit routing

## Verified state (2026-12-23)

- Both phones run Rethink `v0.5.8-349-g006aa0352` (source commit `006aa03524046b9f3e37b995b8a5693d648fed6e`) with the Firestack AAR verified from `origin/n2` commit `8c67cc0420fc66836e6bd25c138325bc2f3334de`. Both are in DNS+Firewall with active VPNs; ZeroTier CLI is `1.16.2` (commit `44391674f62d2f2cea61e2be5cfa3034b039c1eb`).
- Both phones are `OK` on `modest_henry` (`192.168.194.6` and `.7`) with the advertised `0.0.0.0/0` route via Pi3 `.194.3` allowed. Traceroute on both starts at `.194.3`; IPv4 public egress is `82.1.79.142`. Flip7's network was absent at the start of the check; `zerotier-cli join` restored it and configuration arrived within seconds.
- Pi3 has IPv4 forwarding enabled. Live rules and `/etc/iptables/rules.v4` both contain the `.194` SNAT and forwarding policy; `iptables` v1.8.2 uses the nftables backend and `netfilter-persistent` is enabled. Pi3 has no IPv6 default route, so IPv6-only egress fails.
- Proxy Lockdown is off; the ZeroTier exit route works without it. The public destinations checked are attributed to the phone peers, not shown as ZeroTier addresses.

## Other checks

- Facebook now loads with Firewall and DNS+Firewall while Rethink's `unmetered-only` policy is retained; see [Facebook diagnosis](facebook-firewall-connectivity.md).
- Current SSH verification is in [management SSH notes](management-ssh.md); other device checks remain tracked in `GOAL.md`.

## Latest route recheck (2026-12-23)

- s6 is on Rethink `c969f1f41`, DNS+Firewall, with both ZeroTier networks `OK`. Traceroute to `8.8.8.8` starts at Pi3 `192.168.194.3`; HTTPS egress reports `82.1.79.142`.
- On s6 with Pi3 disabled, DNS and DNS+Firewall both reached `8.8.8.8` directly over Wi-Fi (`10.0.0.2`, then `10.1.20.1`). With `modest_henry` re-enabled but Rethink in DNS mode, traffic still went directly over Wi-Fi and egress was `88.157.116.13`, not Pi3. DNS+Firewall via Pi3 was restored and reverified afterward.
- Flip7 is on Rethink `c969f1f41`, DNS mode, with both ZeroTier networks `OK`. Its first five traceroute hops timed out and the public-egress request returned no result. Pi3 exit routing is not currently verified on Flip7; see the remaining route goal.

## DNS-mode exit-route fix in progress

- Source review found DNS-only mode calls Android `VpnService.Builder.allowFamily()` even when an authorized ZeroTier default route is configured. This bypasses the intended Pi3 route. `BraveVPNService` now skips underlay-family allowance while a configured ZeroTier exit route exists; runtime validation remains pending.
