# Flip7 Facebook / Rethink diagnosis

## Latest check (2026-12-23)

- Flip7 runs Rethink `v0.5.8-380-g6bc7ae3d5`; VPN working. Facebook remained `unmetered-only` on unmetered Wi-Fi.
- Cold-started Facebook on a scrcpy virtual display in DNS+Firewall and Firewall modes. Feed content loaded in both. Fresh CLI logs showed the Graph/CDN TCP and UDP connections as allowed; no blocked connection appeared in either refresh batch.
- Facebook and Chrome both have `RUN_ANY_IN_BACKGROUND=allow`. Rethink reported Facebook allowed with `unmetered-only` policy in both modes.
- Restored DNS mode and stopped the virtual display after the check.

## Diagnosis

- Current Facebook access works in both firewall modes without a Rethink exception; the fresh requests were allowed. Keep `unmetered-only` and do not broaden access to metered Wi-Fi or mobile data.
- The earlier stall did not reproduce with the current app settings/build. Its historical trigger was not isolated from earlier Android and Samsung per-app setting changes.
