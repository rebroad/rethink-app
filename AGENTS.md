# Flip7 Device Verification

- The user authorizes waking the Flip7 handset whenever needed for device verification. Do not pause or ask permission before waking it.
- Use the custom headless scrcpy server from `~/src/scrcpy` for UI interaction; do not launch a local scrcpy client or window.
- Keep UI interaction and screenshots scoped to the scrcpy virtual display whenever available.

# Firestack

- Always build Rethink against the latest `origin/n2` branch from `/home/rebroad/src/firestack`; do not use Firestack `main`, another branch, or a stale pinned artifact.
- Before building Rethink, fetch `origin/n2`, fast-forward the Firestack `n2` checkout to `origin/n2`, and build Firestack from that checkout. Preserve any local changes; stop and inspect if the checkout cannot fast-forward cleanly.
- Set `firestackCommit` in `gradle.properties` to the exact `origin/n2` commit used for the build. Ensure the local Firestack AAR was freshly built from that commit before selecting it in `scripts/build-android.sh`.
- Verify the Firestack source HEAD, `firestackCommit`, and AAR provenance agree before building or installing Rethink. A matching source pin alone does not prove that an existing AAR contains that source.
