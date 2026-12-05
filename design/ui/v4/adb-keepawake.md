# ADB · Keep car awake (mock)

Files: `adb-keepawake.html/.png` (page, feature on, "No limit"), `adb-dlg-keepawake.html/.png` (confirm when turning on).

## What it does

- A switch in the Wireless ADB card: while Wireless ADB is on, the car stays on through its own Parking Comfort.
- Duration: 30 min, 1 h, 2 h, 3 h, 4 h, 5 h, or **No limit**. No limit = the app writes 5 h and tops it up before it
  runs out, for as long as ADB stays on. It never uses the car's own "always on" value, so if the app dies the car
  still goes to sleep when the last 5 h ends.
- Ends (and puts Parking Comfort back to the value it had before) when: ADB turns off (also by its auto-off timer),
  the switch is turned off, the battery drops below 25 %, or the car leaves gear P.
- Turning on needs gear P (tag `On: P`); turning off never needs P. The rule is explained once, in the dialog.

## Measured on the car (2026-12-05, gear P)

- Parking Comfort timer is VHAL `0x2140705c` (`SETTING_FUNC_PCM_TIMER` in the car's own scene app), area 0, int.
  Values: 0 off, 2 = 30 min, 4 = 1 h, 6 = 2 h, 8 = 3 h, 10 = 4 h, 12 = 5 h; 17 = always on (not used).
- A root helper (app_process, binder to car_service `property`) wrote 6 -> 2 -> 6: accepted, value and timestamp
  changed, and the Custom Profiles P panel showed 30m then 2h. Not yet known: whether writing the same value again
  restarts the car's timer (top-up); test that while coding (alternate 12 and 10 if it does not).

## Open questions

- Should the switch remember its state across ADB on/off, or stay off until turned on each time? (Mock: remembers.)
- Battery threshold 25 % (same as Custom Profiles): keep?
