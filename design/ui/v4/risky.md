# Risky actions (v4)

Files: `risky.html/.png` (page, parked, Remote off), `risky-dlg-reboot.html/.png` (reboot confirm after the 3 s hold),
`risky-dlg-pin.html/.png` (PIN keypad right after that confirm). Sample data only.

## Layout

- Header: title + one status sentence, built from the gear state and Remote: "Parked in P, both actions are unlocked ·
  no Remote PC connected". Other states: "Not in P (Gear D · 12 km/h) · actions are locked until you park" (amber dot),
  "Remote on · restarting adbd drops the PC" (second half).
- Main card: two big action rows (icon, title, one sentence, one red button with a tag). Folded **Details** and one
  quiet line pointing to the guarded steps that live on other pages.
- Secondary card **Recent**: the last 4 risky actions, one row each (time, action, coloured outcome).
- No primary (blue) button on this page: both actions are danger buttons on purpose.

## Every current function and where it went

| Today (car screenshot + `buildRiskyPage`, `paintRisky`, `restartAdbd`, `confirmReboot`) | v4 |
|---|---|
| "Risky actions" toolbar title | Page header |
| Gear pill "Gear P · 0 km/h" (green in P, amber otherwise) | Header status sentence (dot colour = same rule) |
| Remote pill "Remote on / off" | Second half of the header sentence |
| ADBD card: caption, title, "Wireless adb on · port 5566", "Stay-on port 5555", 2-line hint | Row "Restart adbd" + one sentence. Wireless state + port and stay-on port move into **Details** |
| "Restart adbd" button (gear P → confirm → PIN) | "Restart" button, tag `P · PIN`. Same chain. Its confirm uses the reboot dialog's layout without the hold step: Gear P ✓ → Confirm → PIN. The Remote PC line shows only while Remote is on |
| HEAD UNIT card: uptime, "Wireless adb returns after boot", 2-line hint | Row "Reboot head unit" + one sentence. The boot outcome goes into the sentence ("returns after boot" / "stays off after boot"). Uptime moves into **Details** |
| "Hold 3 s to reboot" button (touch hold, "Keep holding…", early release → "Hold for 3 s to reboot", then confirm + PIN) | "Hold to reboot" button, tag `3 s · P · PIN`. Same touch behaviour. Proposal: the button fills left to right during the hold |
| Buttons lock as "Needs gear P" when not parked | Unchanged: both buttons read "Needs gear P" and dim, tags stay visible |
| Rule text spread over the hints ("Hold the button for 3 s, then confirm and enter the PIN") | Explained once, inside the confirm dialog ("Why the extra steps?"), plus a 4-step strip: Gear P → Hold 3 s → Confirm → PIN |
| Reboot confirm: 4 bullets | `risky-dlg-reboot`: the same 4 bullets in plain words, live state inside them ("none is running now", "because stay-on is set"). Continue is red, tagged "PIN next" (today it is the generic blue "Confirm") |
| PIN keypad (`promptPin`, 1-9 / C / 0 / ⌫, dots, OK at 4+ digits, 5 wrong = 30 s lock) | `risky-dlg-pin`: same keypad. Title names the action ("Enter PIN to reboot" instead of "Enter PIN to continue"). OK becomes "Reboot now". The step strip shows this is the last step. First-time PIN creation and no-PIN mode (`CREATE_PIN`, `WARN_ONLY`) stay as they are |
| Recent risky actions (last 4 `⚑ risky` history lines; "Nothing yet this install.") | **Recent** card. Proposal: merge the "sent" line and its result into one row with a coloured outcome. Empty state: "Nothing yet on this install" |
| Page message line at the bottom (`riskyMsg`: "Restarting adbd…", "Needs gear P (now: …)", result text) | Short line under the row you pressed, and the result as a new top row in **Recent**. On the car the bottom line sits under the climate bar |
| Install APK, clean uninstall / clean reinstall (3 s hold + PIN + P), install-verification switch (confirm + PIN for OFF) | These are not on this page today (Files, Apps, ADB settings). Not duplicated here: one quiet line names where they live |

## What got simpler

- 3 nested boxes with key/value tables became 2 plain rows: a title, one sentence and one button each.
- Safety rules appear as a small tag on the button and are explained once, in the dialog, with a 4-step strip, instead of being repeated in every hint.
- The two header pills became one plain sentence that says what you can do now ("both actions are unlocked").
- Ports and uptime are folded into Details. The one outcome that matters (does wireless ADB come back after boot) stays in the sentence.
- History rows show a coloured outcome (ok / sent / failed) instead of raw log lines.

## Checks

- Every PNG checked by eye: no clipped or overlapping text, rail identical to `_template.html` (Risky actions selected).
- The page also fits the car's visible height (~668 CSS px between the car's own bars): render checked in a scratch copy.

## Open questions

1. Should the PIN keypad name the action ("Enter PIN to reboot", OK = "Reboot now") everywhere `requirePin` is used? That means passing a title and verb from each page.
2. Should the Continue button in risky confirms be red (as mocked) instead of the generic blue "Confirm"?
3. Should the Install verification switch (today in ADB settings) move to this page? It is the only guarded *setting*; today it sits next to timer and PIN.
4. Should "Files / Apps / ADB" in the pointer line be tappable links, or stay plain text?
5. Merging "sent" + result into one Recent row needs the history line to carry an id. Is that worth a small `History` change?
