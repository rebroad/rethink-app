# Flip7 Facebook / Rethink diagnosis

## Latest check (2026-12-23)

- Flip7 runs Rethink `v0.5.8-375-gdc9338d0b`; VPN working; Wi-Fi was not captive. Facebook remained `unmetered-only` throughout.
- Refreshed Facebook in DNS+Firewall and Firewall using the scrcpy virtual display. New feed posts and stories loaded in both modes. Rethink logs showed fresh allowed Graph/CDN TCP and UDP connections; no Facebook connection was blocked. Some tracking DNS names were blocked, but feed content still loaded.
- Restored Flip7 to DNS mode. The virtual display session was stopped and both physical displays were confirmed off.

## Diagnosis

- No Rethink allow rule is needed for Facebook's current unmetered-Wi-Fi access. The earlier stall does not reproduce under the current app settings and build.
- Earlier A/B checks implicated the Samsung Wi-Fi-only app preference and Android's “Block connections without VPN” setting, but later app-setting changes mean the original cause is not isolated. Keep Rethink's `unmetered-only` policy; do not broaden Facebook to metered Wi-Fi or mobile data.
