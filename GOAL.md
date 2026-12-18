GOAL.md is for goals only; do not add status or implementation details here. Put that information in the relevant documentation.

Make Proxy Lockdown transport-neutral, allow eligible ZeroTier exit routes, and explain blocked traffic generically. [Progress: 75%]

Install the latest Rethink version on both s6 and Flip7. [Progress: 100%]

Keep USB ADB able to install Rethink and provision the Termux CLIs and token when SSH is unavailable. [Progress: 75%]

Route internet traffic from both s6 and Flip7 through Pi3 over the dedicated 192.168.194.0/24 ZeroTier exit network, with no direct underlay egress and Pi3 forwarding rules persisted in `/etc/iptables/rules.v{4,6}` or the nftables configuration. [Progress: 50%]

Ensure ssh connectivity to flip7 and s6 remains operational, and ssh connectivity from flip7 and s6 to here also remains operational via the 192.168.192.0/24 subnet. [Progress: 50%]

The Termux companion CLI (`scripts/rethinkctl`) supports mode changes, reversible ZeroTier network enable/disable, per-app network policies, recent DNS/connection logs, and version queries that identify the CLI and Rethink backend source commits. Remaining: verify version reporting, use it in Firewall mode, keep persistent SSH/traceroute policies as needed, diagnose Facebook access, and resolve Android screencap on the scrcpy virtual display. [Progress: 80%]

Verify SSH over 192.168.192.0/24 rather than the USB ADB-forwarded path; on both s6 and Flip7, verify `traceroute 8.8.8.8` directly over Wi-Fi and via Pi3 in DNS mode and DNS+Firewall mode, including DNS+Firewall with Pi3 routing disabled (`modest_henry` disconnected); diagnose Facebook internet access and add persistent SSH/traceroute policies if required. [Progress: 50%]

Verify the CLI exposes recent blocked DNS and connection logs filterable by app, including Facebook. [Progress: 100%]

Diagnose and fix the failing GitHub Actions checks, including [run 49789177415](https://github.com/rebroad/rethink-app/actions/runs/49789177415). [Progress: 100%]

Fix `zerotier-cli stats` attribution/display so forwarded internet destination IPs are not shown as ZeroTier-network addresses associated with Pi3's peer. [Progress: 100%]
