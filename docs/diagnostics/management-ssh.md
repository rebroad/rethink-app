# Management SSH over ZeroTier

- Earlier paired check: both phones were in DNS+Firewall with `insane_puskas` online at s6 `.192.6` and Flip7 `.192.7`; the host was `.192.5`. Direct SSH handshakes to both phones on port 8022 succeeded, and both phones SSHed to hpenvy over `.192`.
- Host aliases use `/home/rebroad/bin/ssh-device-proxy` with `s6` and `flip7` profiles. It probes SSH over `.192` first, then uses USB ADB forwarding if the handshake fails.
- With Rethink `1513c26ac` active, host-to-s6 and s6-to-host authenticated SSH both succeed over `.192`. After restarting s6's VPN, one early host alias call used USB fallback while ZeroTier came back; the next alias used `.192`.
- Live recheck (2026-12-21): while s6's VPN was active, `ssh s6 hostname` authenticated to `192.168.192.6`; from s6, `ssh hpenvy hostname` connected to `192.168.192.5` and authenticated. A later transient key-scan failure selected USB fallback; the fallback succeeded, then a direct SSH probe and the normal alias succeeded over `.192` again.
- s6's USB ADB fallback was exercised via ADB server `15040` both after a transient `.192` failure and while the VPN was stopped. Flip7 also has a separate paired wireless ADB transport.
- Live fallback recheck (2026-12-21): forced the proxy's SSH key-scan probe to fail while selecting ADB server `15040`; `ssh s6 hostname` used the USB ADB forward and returned `s6`.
- From s6, `ssh hpenvy` succeeds over `.192` using its configured `id_mldsa44_ed25519_hpenvy` identity. A diagnostic with `-F /dev/null` bypassed that config and failed authentication; no key change was needed.
- After s6's current boot at `2026-12-18T22:32:41Z`, the Termux:Boot log recorded startup at `22:34:41Z`; `runsv sshd` and listeners on `0.0.0.0:8022` and `[::]:8022` are active.
- With s6's VPN stopped, USB-forwarded SSH still reached the CLI (`version`, `mode`, and VPN status). `vpn start` restored active DNS+Firewall and the Pi3 default route.
- At the earlier s6-focused check, Flip7 was in DNS-only mode while the user needed Facebook; see the current recheck below for its updated SSH status.

## Latest recheck (2026-12-23)

- With both phones in DNS+Firewall and ZeroTier online, host-to-phone aliases authenticated to `192.168.192.6:8022` and `.7:8022` through the merged proxy; the proxy confirmed it tried the `.192` SSH path. From both phones, `ssh hpenvy hostname` authenticated to `192.168.192.5` and returned `HP-ENVY-x360`.
- S6's host-to-phone and phone-to-host SSH were rechecked after installing the current Rethink build over USB. Flip7's host-to-phone and phone-to-host SSH were rechecked with the Pi3 exit network active.
- The merged proxy still tries `.192` first and falls back to USB ADB after an SSH handshake failure. S6 USB ADB was present and used for install.
- 2026-12-23: `com.termux` is allowed with `firewall=none` on both phones. SSH succeeds without a persistent app firewall exception.
- 2026-12-23: Forced the network SSH probe to fail for Flip7 while USB ADB was online. The proxy selected USB ADB server `15040`, forwarded the phone's SSH port, and `ssh flip7 hostname` returned `flip7`. A normal `.192` SSH command succeeded afterward; the temporary forward was removed.
- 2026-12-23: With Flip7's network SSH handshake failing, the configured `ssh flip7` alias fell back through USB ADB server `15040`. Rethink CLI mode, VPN, captive-portal, and recent DNS-log queries succeeded over that fallback.
- 2026-12-23: Added `scripts/provision-termux-cli-token-adb.py` to read Rethink's token through `run-as` and send it over the temporary USB-forwarded Termux SSH connection without printing it. Live Flip7 verification provisioned the token and authenticated `rethinkctl version` and `zerotier-cli listnetworks` successfully.
- After installing Rethink `v0.5.8-374-g727b74098` on s6, the separate CLI control notification was absent with the VPN active. Stopping the VPN via CLI kept `rethinkctl vpn`, `mode`, and `version` responsive over USB ADB fallback and restored the notification; restarting the VPN removed it again.
- If Termux sshd is unavailable as well, the debug-only Rethink relay still depends on Termux's `SYSTEM_ALERT_WINDOW` app-op; it is `default`/rejected on Flip7, so that no-sshd fallback remains unverified.

## Latest installed-build check (2026-12-23)

- Both phones report Rethink `v0.5.8-380-g6bc7ae3d5`. Host aliases authenticated directly over `.192` (`ssh s6 hostname` and `ssh flip7 hostname`); both phones authenticated back to hpenvy. No USB ADB forwards remained after the dual-device install.
- The install recipe provisioned and verified both Termux CLIs and Rethink tokens over each phone's USB-forwarded SSH path; per-device SSH aliases no longer carry over from one install target to the next.
