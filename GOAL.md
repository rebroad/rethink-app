GOAL.md is for goals only; do not add status or implementation details here. Put that information in the relevant documentation.

Ensure ssh connectivity to flip7 remains operational, and ssh connectivity from flip7 to here also remains operational via the 192.168.{192,194}.0 subnets. [Progress: 30%]

Configure and verify Flip7 (192.168.194.7) to send all IPv4 traffic through pi3 (192.168.194.3) over the dedicated ZeroTier network, block LAN/private-network access and VPN bypass, and confirm the route and public egress end to end. Pi3's persistent firewall/NAT rules, Flip7's ZeroTier allowDefault setting, and the Central default route are in place. Firestack preserves both TUN and ZeroTier defaults and checks Rethink policy before ZeroTier egress (`ad7be759`); the corrected APK is installed. Remaining: verify Rethink/Android VPN lockdown and LAN blocking, and ensure traceroute replies reach Termux. [Progress: 75%]

The Termux companion CLI (`scripts/rethinkctl`) supports mode changes, reversible ZeroTier network enable/disable, per-app network policies, and recent DNS/connection logs. Remaining: use it on Flip7 in Firewall mode, add persistent per-app policies as needed for SSH and `traceroute 8.8.8.8`, diagnose Facebook access, and resolve Android screencap on the scrcpy virtual display. [Progress: 45%]

Verify SSH over 192.168.192.0/24 rather than the USB ADB-forwarded path; diagnose traceroute and Facebook internet access in Firewall mode, adding persistent policies if required. [Progress: 20%]

Verify the CLI exposes recent blocked DNS and connection logs filterable by app, including Facebook. [Progress: 35%]

Diagnose and fix the failing GitHub Actions checks, including [run 49789177415](https://github.com/rebroad/rethink-app/actions/runs/49789177415). [Progress: 0%]

Fix `zerotier-cli stats` attribution/display so forwarded internet destination IPs are not shown as ZeroTier-network addresses associated with Pi3's peer. [Progress: 0%]
