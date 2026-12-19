# Flip7 Device Verification

- Run every network-related command through an escalated shell, including SSH, ADB over TCP or localhost, ping, `nc`, HTTP, browser/CDP, and Git fetch/push. A sandboxed attempt can fail even when the network path works.
- The user authorizes waking the Flip7 handset whenever needed for device verification. Do not pause or ask permission before waking it.
- Use the custom headless scrcpy server from `~/src/scrcpy` for UI interaction; do not launch a local scrcpy client or window.
- Keep UI interaction and screenshots scoped to the scrcpy virtual display whenever available.

# Firestack

- Build Firestack and Rethink locally on the development host; never build on s6 or Flip7. The phones are installation and runtime-verification targets only.
- Always build Rethink against the latest `origin/n2` branch from `/home/rebroad/src/firestack`; do not use Firestack `main`, another branch, or a stale pinned artifact.
- `scripts/build-android.sh` fetches and fast-forwards the clean Firestack `n2` checkout, selects the Go toolchain required by that checkout, syncs it into the external Firestack build tree, rebuilds its AAR, records the source commit beside the AAR, and passes that commit to Gradle. Run this recipe for Rethink builds; do not bypass it with a direct Gradle invocation when Firestack freshness matters.
- If the checkout has local changes or cannot fast-forward cleanly, stop and inspect it instead of discarding changes. Verify the source commit and AAR provenance before installing the resulting APK.
