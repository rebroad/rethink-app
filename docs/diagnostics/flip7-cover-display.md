# Flip7 cover display

- 2026-12-23: Disabled Cover screen notification pop-ups while the screen is off; verified the switch visually in the scrcpy virtual display.
- Flip7 had `stay_on_while_plugged_in=7`, USB power, and a 60-second screen timeout. Set stay-awake to `0`; after timeout, the latest event for physical cover display 1 was `reason=screen_off`, `state=OFF`. SSH and `rethinkctl mode` still worked afterward.
- Facebook behavior during doze is unverified. No cover-only timeout or battery indicator setting has been found.
