# Flip7 cover display

- 2026-12-23: Disabled Cover screen notification pop-ups while the screen is off; verified the switch visually in the scrcpy virtual display.
- Flip7 had `stay_on_while_plugged_in=7`, USB power, and a 60-second screen timeout. Set stay-awake to `0`; after timeout, the latest event for physical cover display 1 was `reason=screen_off`, `state=OFF`. SSH and `rethinkctl mode` still worked afterward.
- At 06:03 UTC, the cover remained Dozing/off; its last `screen_off` event was at 05:49:54. AOD is off, and Android settings expose no dedicated cover battery indicator option.
- A current check after screen-off reports `mWakefulness=Dozing` but `mState=ACTIVE` and `mLightState=ACTIVE` in DeviceIdle, with `mScreenOn=false` and `mNetworkConnected=true`. Facebook behavior in this state is unverified.
- During the screen-off check, a Termux HTTPS request succeeded with Pi3's egress IP; the physical cover remained off afterward.
