# Management SSH over ZeroTier

- Both phones are in Rethink DNS+Firewall mode with the VPN active and `insane_puskas` online: s6 `.192.6`, Flip7 `.192.7`. The host is `.192.5`; its route to both addresses uses `ztr2qtj67m`.
- Direct SSH handshakes to both phones on port 8022 succeed. Rethink records host-to-phone flows as unblocked (`No Rule`). Both phones also SSH to hpenvy over `.192` (`.6 -> .5:22`, `.7 -> .5:22`).
- Host aliases use `s6-ssh-proxy` / `flip7-ssh-proxy`: each tries a real SSH handshake over `.192` first, then uses USB ADB forwarding if that handshake fails.
- With Rethink `1513c26ac` active, host-to-s6 and s6-to-host authenticated SSH both succeed over `.192`. After restarting s6's VPN, one early host alias call used USB fallback while ZeroTier came back; the next alias used `.192`.
- Live recheck (2026-12-21): while s6's VPN was active, `ssh s6 hostname` authenticated to `192.168.192.6`; from s6, `ssh hpenvy hostname` connected to `192.168.192.5` and authenticated. A later transient key-scan failure selected USB fallback; the fallback succeeded, then a direct SSH probe and the normal alias succeeded over `.192` again.
- s6's USB ADB fallback was exercised via ADB server `15040` both after a transient `.192` failure and while the VPN was stopped. Flip7 USB fallback remains untested; its paired wireless ADB is separate.
- Live fallback recheck (2026-12-21): forced the proxy's SSH key-scan probe to fail while selecting ADB server `15040`; `ssh s6 hostname` used the USB ADB forward and returned `s6`.
- From s6, `ssh hpenvy` succeeds over `.192` using its configured `id_mldsa44_ed25519_hpenvy` identity. A diagnostic with `-F /dev/null` bypassed that config and failed authentication; no key change was needed.
- After s6's current boot at `2026-12-18T22:32:41Z`, the Termux:Boot log recorded startup at `22:34:41Z`; `runsv sshd` and listeners on `0.0.0.0:8022` and `[::]:8022` are active.
- With s6's VPN stopped, USB-forwarded SSH still reached the CLI (`version`, `mode`, and VPN status). `vpn start` restored active DNS+Firewall and the Pi3 default route.
