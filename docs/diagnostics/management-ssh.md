# Management SSH over ZeroTier

- Both phones are in Rethink DNS+Firewall mode with the VPN active and `insane_puskas` online: s6 `.192.6`, Flip7 `.192.7`. The host is `.192.5`; its route to both addresses uses `ztr2qtj67m`.
- Direct SSH handshakes to both phones on port 8022 succeed. Rethink records host-to-phone flows as unblocked (`No Rule`). Both phones also SSH to hpenvy over `.192` (`.6 -> .5:22`, `.7 -> .5:22`).
- Host aliases use `s6-ssh-proxy` / `flip7-ssh-proxy`: each tries a real SSH handshake over `.192` first, then uses USB ADB forwarding if that handshake fails.
- USB ADB fallback has not been exercised; no USB ADB device is currently connected. Flip7's paired wireless ADB works separately and is not the USB fallback.
