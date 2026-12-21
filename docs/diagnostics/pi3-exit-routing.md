# Pi3 ZeroTier exit routing

## s6 verification (2026-12-20)

- s6 joined `modest_henry` (`83048a063276395a`) as `192.168.194.6`; Rethink was active in DNS+Firewall mode with the advertised default route via Pi3 `192.168.194.3`.
- Before the fix, HTTPS egress worked through Pi3, but traceroute replies were lost. Pi3 allowed related ICMP only to Flip7 `.194.7`; earlier private-source reject rules caught replies to s6 `.194.6`.
- Widened that related-ICMP exception to `192.168.194.0/24` in `/etc/iptables/rules.v4` and applied it live. Pi3 uses `iptables` v1.8.2 with the nftables backend; `netfilter-persistent` is active and `nftables.service` is disabled. The saved v4 file contains the `.194` SNAT and forwarding/filter rules; matching live nftables rules have nonzero counters.
- Live recheck (2026-12-21): `iptables v1.8.2 (nf_tables)`, `netfilter-persistent` active and enabled, and IPv4 forwarding on. The saved `.194` SNAT, forward allow, and private-range reject rules are present in the active firewall.
- After the fix, s6 traceroute reached `8.8.8.8` in 9 hops in both DNS+Firewall and DNS modes. Hop 1 was Pi3 `.194.3`; later hops included `192.168.0.1` and ISP routers. s6’s HTTPS egress address matched Pi3 (`82.1.79.142`). s6 was restored to DNS+Firewall.
- With `modest_henry` disabled, s6 also reached `8.8.8.8` directly over Wi-Fi in both DNS and DNS+Firewall modes; the first hops were `10.0.0.2` and `10.1.20.1`. Re-enabling the network restored the default route through Pi3 `.194.3`.
- Proxy Lockdown remained off throughout; the ZeroTier exit route works without enabling it.
- With Rethink IP mode `ipv4` and the Pi3 route active, an IPv6-only HTTPS request to `api64.ipify.org` failed to connect (rechecked 2026-12-21). `modest_henry` advertises no IPv6 exit; this s6 result does not verify Flip7.
- Pi3 `wlan0` has only link-local IPv6 and no IPv6 default route; its IPv6-only HTTPS probe also failed. Pi3 cannot provide IPv6 egress on the current uplink.
- Installed s6 over USB with Rethink `v0.5.8-255-g367954028` (`3679540284461cd9f29405ba038eb5ac54abbf3e`) and the Termux CLIs. Rethink logging is enabled; package-filtered and blocked-only log queries returned records.
- Build recipe provenance: Firestack `origin/n2` `8c67cc0420fc66836e6bd25c138325bc2f3334de`; ZeroTierOne `exp3` `44391674f62d2f2cea61e2be5cfa3034b039c1eb`. The app compiled and all 9 `ZeroTierVpnRoutesTest` and 22 `RethinkControlServerTest` tests passed.
- Current `zerotier-cli stats` shows the spider-web marker only for `.192`/`.194` network addresses. Pi3's own public endpoint appears under Pi3; forwarded public destinations checked (Meta and Google) appear under s6.

## s6 recheck after latest Rethink install (2026-12-21)

- Installed Rethink `v0.5.8-259-g1513c26ac` (`1513c26ac1d374ea72ccd1a02657555dea83449c`) built with Firestack `origin/n2` `8c67cc0420fc66836e6bd25c138325bc2f3334de`.
- Source audit at `543a24209`: commits after the installed app commit `1513c26ac` are documentation-only, so s6 remains on the latest Rethink application code in this checkout.
- With DNS+Firewall active and `modest_henry` enabled, s6's default route was via Pi3 `.194.3`; traceroute's first hop was `.194.3`, and HTTPS egress was `82.1.79.142`, matching Pi3.
- From s6 with the exit active, probes to Pi3's LAN gateway `192.168.0.1` and the previously observed Wi-Fi gateway `10.1.20.1` timed out; Pi3's `.194` reject counters for `192.168.0.0/16` and `10.0.0.0/8` increased, confirming these private destinations were blocked at Pi3.
- With the Pi3 exit active, the live Tunnel Settings screen showed Proxy Lockdown greyed out and off, with “Unavailable while a ZeroTier exit route is active.”
- In DNS mode on this build, traceroute also reached `8.8.8.8` through `.194.3` and egress remained `82.1.79.142`; DNS+Firewall was restored afterward.
- With `modest_henry` disabled and DNS mode active, traceroute reached `8.8.8.8` directly via `10.0.0.2` and `10.1.20.1`, and egress changed to `88.157.116.13`. The Pi3 route, DNS+Firewall mode, and Pi3 egress were restored afterward.
- With `modest_henry` temporarily disabled and Rethink in DNS+Firewall mode, traceroute reached `8.8.8.8` directly via `10.0.0.2` and `10.1.20.1`.
- Termux is allowed with `firewall:none`; recent CLI connection logs are allowed as `No Rule`, so s6 needs no extra persistent traceroute policy.
- Live recheck: Rethink remains in DNS+Firewall with the VPN active; `modest_henry` allows `0.0.0.0/0` via `192.168.194.3`. A fresh traceroute again showed `.194.3` as hop 1, and IPv4 HTTPS egress remained Pi3's `82.1.79.142`.

Flip7 route verification remains pending; it is currently in use and was switched to DNS mode.

## S6 current recheck (2026-12-21)

- Installed Rethink `v0.5.8-280-gd2fc8b931` on S6 over USB using `scripts/build-android.sh --install`; the recipe used Firestack `origin/n2` `8c67cc0420fc66836e6bd25c138325bc2f3334de`, and its focused tests passed.
- Rethink is in DNS+Firewall with VPN active; `modest_henry` still allows `0.0.0.0/0` via `192.168.194.3`. However, `zerotier-cli info` reports the S6 node `OFFLINE`, public HTTPS egress fails, and traceroute returns no hops.
- Android reports S6 Wi-Fi `VILAGALE` as `CAPTIVE_PORTAL`, not validated, though `NOT_METERED`. ZeroTier has `allowMeteredWifi=false`, so that policy is not the cause. Reauthenticate S6 on Wi-Fi, then recheck ZeroTier online, traceroute hop 1 `.194.3`, and egress IP.
- Pi3 itself has public egress (`82.1.79.142`); IPv4 forwarding is on, `/etc/iptables/rules.v4` contains the `.194` SNAT/filter rules, and `netfilter-persistent` is enabled and active with `iptables v1.8.2 (nf_tables)`.

## Current verification (2026-12-21)

- S6 Wi-Fi is validated and its ZeroTier node is online. Both phones now run Rethink `v0.5.8-284-g018bc9e99` (`018bc9e995b035f6c7810b2292a2d41de832423b`), built against Firestack `origin/n2` `8c67cc0420fc66836e6bd25c138325bc2f3334de`.
- S6 DNS+Firewall via Pi3: traceroute first hop `.194.3`, egress `82.1.79.142`. S6 DNS via Pi3 produced the same first hop and egress.
- S6 DNS+Firewall with `modest_henry` disabled: traceroute first hops `10.0.0.2`, `10.1.20.1`, reaching `8.8.8.8`; egress `88.157.116.13`. Re-enabled `modest_henry`; S6 returned to first hop `.194.3` and egress `82.1.79.142`.
- Final S6 state is DNS+Firewall, VPN active, ZeroTier online, and `modest_henry` enabled. Flip7 is DNS mode with VPN and ZeroTier online, but only `.192` is joined; its `.194` exit test remains outstanding.
- Fresh S6 recheck: with DNS+Firewall still active, disabling `modest_henry` left the `.192` management network online and `traceroute 8.8.8.8` went directly via `10.0.0.2` and `10.1.20.1` to `8.8.8.8`. Re-enabling `.194` restored hop 1 to Pi3 `192.168.194.3`; final mode and network state are DNS+Firewall with both ZeroTier networks online.
