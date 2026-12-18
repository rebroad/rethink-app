GOAL.md is for goals only; do not add status or implementation details here. Put that information in the relevant documentation.

Make Proxy Lockdown transport-neutral, allow eligible ZeroTier exit routes, and explain blocked traffic generically. [Progress: 75%]

Route Flip7 internet traffic through Pi3 over the dedicated 192.168.194.0/24 ZeroTier exit network, with no direct underlay egress and Pi3 forwarding rules persisted in `/etc/iptables/rules.v{4,6}` or the nftables configuration. [Progress: 0%]

Ensure ssh connectivity to flip7 remains operational, and ssh connectivity from flip7 to here also remains operational via the 192.168.192.0/24 subnet. [Progress: 100%]

The Termux companion CLI (`scripts/rethinkctl`) supports mode changes, reversible ZeroTier network enable/disable, per-app network policies, recent DNS/connection logs, and version queries that identify the CLI and Rethink backend source commits. Remaining: verify version reporting, use it in Firewall mode, keep persistent SSH/traceroute policies as needed, diagnose Facebook access, and resolve Android screencap on the scrcpy virtual display. [Progress: 80%]

Verify SSH over 192.168.192.0/24 rather than the USB ADB-forwarded path; verify `traceroute 8.8.8.8` in DNS mode both via Pi3 and directly, and in DNS+Firewall mode both via Pi3 and with Pi3 routing disabled (`modest_henry` disconnected); diagnose Facebook internet access and add persistent SSH/traceroute policies if required. [Progress: 75%]

Verify the CLI exposes recent blocked DNS and connection logs filterable by app, including Facebook. [Progress: 100%]

Diagnose and fix the failing GitHub Actions checks, including [run 49789177415](https://github.com/rebroad/rethink-app/actions/runs/49789177415). [Progress: 100%]

Fix `zerotier-cli stats` attribution/display so forwarded internet destination IPs are not shown as ZeroTier-network addresses associated with Pi3's peer. [Progress: 100%]
