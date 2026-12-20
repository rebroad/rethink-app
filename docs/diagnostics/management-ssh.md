# Management SSH over ZeroTier

- Both phones are in Rethink DNS+Firewall mode with the VPN active and `insane_puskas` online: s6 `.192.6`, Flip7 `.192.7`. The host is `.192.5`; its route to both addresses uses `ztr2qtj67m`.
- Direct SSH handshakes to both phones on port 8022 succeed. Rethink records host-to-phone flows as unblocked (`No Rule`). Both phones also SSH to hpenvy over `.192` (`.6 -> .5:22`, `.7 -> .5:22`).
- Host aliases use `s6-ssh-proxy` / `flip7-ssh-proxy`: each tries a real SSH handshake over `.192` first, then uses USB ADB forwarding if that handshake fails.
- After s6's latest Rethink install, direct SSH both ways over `.192` succeeded; one host alias call used USB fallback, and a later alias call used `.192`.
- s6's USB ADB fallback was exercised via ADB server `15040` when the `.192` SSH handshake temporarily failed. Flip7 USB fallback remains untested; its paired wireless ADB is separate.
- From s6, `ssh hpenvy` succeeds over `.192` using its configured `id_mldsa44_ed25519_hpenvy` identity. A diagnostic with `-F /dev/null` bypassed that config and failed authentication; no key change was needed.
- After s6's current boot at `2026-12-18T22:32:41Z`, the Termux:Boot log recorded startup at `22:34:41Z`; `runsv sshd` and listeners on `0.0.0.0:8022` and `[::]:8022` are active.
- Over USB-forwarded SSH, s6's CLI remained responsive after stopping the VPN (`version`, `mode`, and Proxy Lockdown queries worked); `vpn start` returned to working and the Pi3 traceroute still reached `8.8.8.8`.
