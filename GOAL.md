GOAL.md is for goals only; do not add status or implementation details here. Put that information in the relevant documentation.

Make Proxy Lockdown transport-neutral, allow eligible ZeroTier exit routes, and explain blocked traffic generically. [Progress: 100%]

Install the latest Rethink version on both s6 and Flip7. [Progress: 50%]

Keep USB ADB able to install Rethink and provision the Termux CLIs and token when network SSH is unavailable. [Progress: 100%]

Route internet traffic from both s6 and Flip7 through Pi3 over the dedicated 192.168.194.0/24 ZeroTier exit network, with no direct underlay egress and Pi3 forwarding rules persisted in `/etc/iptables/rules.v{4,6}` or the nftables configuration. [Progress: 50%]

Verify SSH access both directions over 192.168.192.0/24 while Rethink's ZeroTier node is online, with host-to-phone connections trying that subnet first and falling back to USB ADB. [Progress: 100%]

Verify Termux:Boot starts sshd automatically on s6 after reboot without manually opening Termux. [Progress: 100%]

The Termux companion CLI (`scripts/rethinkctl`) supports mode changes, reversible ZeroTier network enable/disable, per-app network policies, recent DNS/connection logs, and version queries that identify the CLI and Rethink backend source commits. Verify CLI/backend version and source-commit reporting on s6 and Flip7. [Progress: 100%]

Use the Termux CLI to control Rethink in Firewall mode. [Progress: 100%]

Diagnose and fix Facebook access on unmetered Wi-Fi using CLI policy and traffic logs. [Progress: 0%]

Keep Flip7's cover display off or mostly black during idle periods to reduce battery drain; show a centered battery indicator only if it can be done without materially increasing display power use. [Progress: 100%]

Resolve Android screencap on the scrcpy virtual display. [Progress: 100%]

Keep the Termux control endpoint responsive while the Rethink VPN is stopped, so CLI queries and VPN start/stop commands remain available. [Progress: 100%]

Show the separate Rethink CLI control notification only while the VPN is stopped; keep CLI control available in both states. [Progress: 50%]

On both s6 and Flip7, with Rethink running in DNS mode, verify `traceroute 8.8.8.8` directly over Wi-Fi. [Progress: 50%]

On both s6 and Flip7, with Rethink running in DNS+Firewall mode and Pi3 routing disabled (`modest_henry` disconnected), verify `traceroute 8.8.8.8` directly over Wi-Fi. [Progress: 50%]

On both s6 and Flip7, with Rethink running in DNS and DNS+Firewall modes, verify `traceroute 8.8.8.8` via Pi3. [Progress: 50%]

Verify Signal Detector's built-in traceroute on Flip7 with Rethink in DNS mode. [Progress: 100%]

Verify Signal Detector's built-in traceroute on Flip7 with Rethink in DNS+Firewall mode. [Progress: 100%]

Add persistent SSH or traceroute policies if required. [Progress: 100%]

Verify the CLI exposes recent blocked DNS and connection logs filterable by app. [Progress: 100%]

Diagnose and fix the failing GitHub Actions checks, including [run 49789177415](https://github.com/rebroad/rethink-app/actions/runs/49789177415). [Progress: 100%]

Fix `zerotier-cli stats` attribution/display so forwarded internet destination IPs are not shown as ZeroTier-network addresses associated with Pi3's peer. [Progress: 100%]
