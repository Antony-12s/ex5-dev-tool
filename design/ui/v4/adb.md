# ADB page (v4)

Files: `adb.html/.png` (ADB on, PIN on), dialogs `adb-dlg-pin` (PIN keypad, page behind = ADB off),
`adb-dlg-persist` ("Keep ADB on after reboot?" confirm), `adb-dlg-nopin` (no-PIN warning, page behind = ADB off,
PIN off), `adb-dlg-qr` (big QR), `adb-dlg-log` (Full log). Sample address `192.0.2.20:5566`. The QR holds the real
sample text `adb connect 192.0.2.20:5566`.

Layout: page header (title + one status sentence) and three cards. Main card (left) = the ADB switch, the timer and
the connect info. Right = Settings, then Recent activity.

## Every function and where it lives now

| Function today (screenshot + `buildConsole`) | v4 location |
|---|---|
| [OFF \| ON] power toggle (`toggle()`, lit half = current state) | Main card, top right, 108x64 per half. On = blue lit half; Off = raised neutral half (blue is kept for the active state) |
| Big ON/OFF + caption "Wireless ADB · port 5566" | Big "On" with green dot / "Off" with hollow dot. Port shown in the address line |
| Band sub-text (risk line / "PIN required" / "GMW not found") | Risk line = amber note at the bottom of the main card (calm grey note when off). PIN state = line under "Off". GMW missing = see states |
| Page message line (`say()`, e.g. "turned on (verified)") | One line under the big state ("✓ Turned on at 22:06 and checked"), green / amber / red as today |
| Auto-off countdown (44 sp mono) + bar | "Turns off in 14:32" + bar in the main card. The header sentence repeats it in minutes |
| Auto-off after (min) 15 / 30 / 60 / Never (`timerSegRow`) | Same row as the countdown, labels "15 min · 30 min · 60 min · Never" (48 px tall) |
| QR thumbnail (tap = `showQr`) | Main card, 168 px, "Tap to enlarge" under it → `adb-dlg-qr` |
| Address + `adb connect …` line | Main card, address at 28 px, command line in mono under it |
| Copy (`copyTarget`) | "Copy command" button |
| Refresh (`refresh`) | Ghost "↻ Refresh" button beside Copy |
| Log card: 16 raw lines, View all, Clear (confirm "Clear log?") | "Recent activity": up to 5 plain-language lines (whole lines only, fewer on a short screen). "All" opens the Full log (raw lines, unchanged). "Clear" keeps its confirm |
| Status pins ADB / GMW / VHAL / Net out | Strip at the bottom of Recent activity: "Root helper ready · Car data live · Remote off". ADB pin dropped (same as the big state) |
| Stay on after reboot (confirm, PIN for ON) | Settings row, tag `On: PIN`. `persist.adb.tcp.port = …` moved to Settings › Details |
| Watchdog: re-enable ADB when it drops (confirm + PIN for ON) | Settings row "Re-enable if it drops", tag `On: PIN` |
| Verify apps installed over ADB (OFF: confirm + PIN) | Settings row "Check apps installed by ADB", tag `Off: PIN`. Setting keys moved to Details |
| PIN before turning ADB on + Set / Change PIN | Settings row "PIN to turn ADB on" + "Change" button (shown while PIN is on, as today). Turning the PIN off still asks confirm + current PIN |
| Dialogs: `promptPin` (enter / set new / confirm / enter current), `confirm` (persist, watchdog, verifier off, PIN off, Clear log), no-PIN warning (`WARN_ONLY`), QR, Full log | All mocked except the generic confirms, which reuse the `adb-dlg-persist` layout (title, 1-2 plain paragraphs, a rule tag line, folded Details, Cancel + named action) |

Safety gates are unchanged: ON needs the PIN gate (create PIN the first time, PIN keypad, or the no-PIN warning),
OFF never asks; persist ON = confirm + PIN; watchdog ON = confirm + PIN; verifier OFF = confirm + PIN; PIN OFF =
confirm + current PIN; 5 wrong tries lock for 30 s.

## States (not rendered, same layout)

- GMW not found: power toggle dimmed, note "Root helper (GMW) not found · the app cannot switch ADB · Retry".
- No Wi-Fi address: connect block shows "No Wi-Fi address yet · Refresh"; QR area empty.
- Busy: the half being switched shows a spinner, message line "Turning on…".
- Timer at zero: "Turning off…".
- Off: connect block dimmed (still readable), timer shows "Starts with ADB" (see `adb-dlg-pin.png`).

## What got simpler

- Four blocks plus a band (band, log, connect, 5-row settings) became three cards, with one clear focus: the switch.
- The 16-line monospace log is replaced by 5 short plain lines; the raw log is one tap away in "All".
- Technical strings (`persist.adb.tcp.port`, verifier keys, GMW / VHAL names, package names) moved to Details, the
  Full log or plain names ("Root helper", "Car data").
- Safety rules show as small tags (`On: PIN`, `Off: PIN`) instead of hint sentences; each dialog explains the rule once.
- Amber is used only where there is real risk (open ADB, verifier off, PIN off). "Watchdog off" is now grey, because
  off is the safer state.

## Changes that need the owner's OK (beyond layout)

1. Plain-language activity lines: `History` stores raw text today, so the card needs a short text per event
   (a mapping in `renderHistory` or a second field). The Full log keeps the raw lines.
2. "Set a PIN" button in the no-PIN warning (new): opens the create-PIN flow, then turns ADB on.
3. Watchdog-off hint colour: amber → grey.
4. ADB status pin removed (it repeats the big state).

## Open questions for the owner

1. Plain activity lines (needs the small History change above), or keep the raw lines and show only 5?
2. Add "Set a PIN" to the no-PIN warning?
3. Keep "Refresh" visible? The 5 s ticker already re-reads the state; it could move into Details.
4. Off state: should the lit "Off" half stay neutral grey (as drawn) or also be blue?
5. The mock canvas is 1280x800, but on the car the app window is about 1280x670 (status bar and climate bar).
   The ADB page was checked at 670 px too: nothing clips, the activity card shows 3 lines instead of 5.
