# Flip7 cover display

- 2026-12-23: Disabled Cover screen notification pop-ups while the screen is off; verified the switch visually in the scrcpy virtual display.
- Flip7 had `stay_on_while_plugged_in=7`, USB power, and a 60-second screen timeout. Set stay-awake to `0`; after the timeout Android reported `mStayOn=false` and `mWakefulness=Dozing`. SSH and `rethinkctl mode` still worked afterward.
- Cover-off idle appearance and Facebook behavior during doze are not yet verified. No cover-only timeout or battery indicator setting has been found.
