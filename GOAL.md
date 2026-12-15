Configure and verify Flip7 (192.168.194.7) to send all IPv4 traffic through pi3 (192.168.194.3) over the dedicated ZeroTier network, block LAN/private-network access and VPN bypass, and confirm the route and public egress end to end. Pi3's persistent firewall/NAT rules and Flip7's ZeroTier allowDefault setting are already in place; remaining work includes advertising the default route in ZeroTier Central, checking Rethink/Android routing and lockdown settings, then validating internet egress through pi3 and LAN blocking.

Also, I want to be able to configure rethink from the termux command-line, can we create a companion CLI for this purpose? Then I want to use that CLI to enable the firewall, and create rules (if needed) to allow `ssh flip7` from here to continue working, and to enable the `traceroute 8.8.8.8` on flip7 to continue working. Also, why isn't android screencap working on the scrcpy display? This usually works.

Verify SSH over 192.168.192.0/24 rather than the USB ADB-forwarded path, and use the CLI to diagnose traceroute and Facebook internet access in Firewall mode, adding narrow persistent rules if required.

Expose recent blocked DNS and connection logs through the CLI for app-level diagnosis, including Facebook.
