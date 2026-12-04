# Remote page (v4)

Mocks: `remote.html` (on, waiting for a PC, code showing), `remote-connected.html`, `remote-off.html`,
`remote-details.html` (Details unfolded), dialogs `remote-dlg-pair.html` and `remote-dlg-stop.html`.
Sample data only: Car ID `ABCD-1234`, PC name `Office-PC`, code `482 913`; the QR is a decorative random SVG and does not scan.

Layout: header (title + one status sentence), one big status card on the left (state line, ring, one main button,
Details at the bottom), right column with "Next session" (level + limit) and "Recent requests". Three cards.

## Every function and where it lives now

| Today (screenshot + `buildRemotePage`, `paintRemote`, `onRemoteButton`, `showPairQr`) | v4 |
|---|---|
| "REMOTE ACCESS" header + Off/On/Connected text + dot | Big state line in the main card ("Remote is off" / "Waiting for a PC" / "Connected to Office-PC") with its dot, plus the header status sentence. |
| Code ring (45 s, code, seconds left) | Visible, ring is neutral white while waiting (no orange), code at 52 px. |
| Connected ring (green, session time left, PC name) | Visible: green ring with "38 min / of 1 h", PC name in the state line, level + start time under it. |
| Locked (5 wrong codes) and Car ADB off states (red ring) | Same slot: red ring, state line "Locked · new code in 8 min" or "Car ADB is off", one action (ADB page link for ADB off). Not separately mocked. |
| Car ID line `ID XXXX-XXXX` | Details (folded). The PC window picks the car from its list, so the ID is only needed for the CLI. |
| Hint "A new code appears after expiry or first use" | Replaced by "On the PC, pick this car and type the code." |
| Path row Car ADB > Code gate > Tunnel > PC | Details: "Connection steps" with ticks. The state line already says the outcome. |
| 4-cell summary (This session, Connected since, Data, Requests) | Connected state only: level + since in the line under the state, Data and Requests as two stats under the ring. Hidden while waiting/off (all "—" today). |
| Main button Start → Pair PC → Stop (one button) | Same cycle: Start Remote `PIN` (off), Pair a new PC `PIN` (waiting), Stop Remote `confirm` (connected, red). |
| Pair QR dialog (60 s, Close, Stop Remote) | `remote-dlg-pair`: one line "Pair once per PC", QR, "Closes by itself in 60 s", Stop Remote + Close. The address is still never shown as text. |
| Stop confirm while a PC is connected | `remote-dlg-stop`: "Office-PC will be disconnected right away." plus one note box, red Stop Remote. |
| Turning Remote off before any PC joins (today: only via the Pair dialog, behind the PIN) | Proposed: a plain "Turn off" button next to Pair a new PC (no PIN, no PC to drop). See question 1. |
| Session permissions: three radio cards with a paragraph each, PIN/Default tags, note | "Next session" card: one segmented selector Test connection / Read only / Allow all, one description for the selected level, one muted line "Read only and Allow all ask for the PIN". Locked while on: dimmed + lock line. |
| Session limit slider, 7 ticks, "No limit" value | Stepper [−] 1 h [+] over the same seven steps (15, 30, 45 min, 1 h, 1 h 30, 2 h, No limit). Saved at once, applies to the next connection, as today. |
| "+30 min" banner in the last 5 min (PIN at Allow all, 4 h cap) | Unchanged rule; shows as one amber line + "+30 min" button above Stop Remote in the main card. Not separately mocked. |
| Takeover / disconnected banners | Same slot as the +30 min line, for a few seconds. |
| Recent requests (last 6) | Own card, one line per request: time, request, Allowed (green) / Permission denied (amber). Empty state: one sentence. |
| Rail footer "PC connected · Remote on" | Unchanged in the app; the mocks keep the template rail text as BRIEF.md requires. |

## What got simpler

- One state sentence and one button per state, instead of a ring, an ID, a hint, a 4-cell grid and a path row at once.
- Three level cards with paragraphs become one segmented selector with one description.
- The seven-tick slider becomes a two-button stepper: no tiny tick labels, 48 px touch targets.
- Technical identity (Car ID, connection steps) sits behind one Details row.
- The empty summary grid ("—" × 4) is gone; stats appear only when a PC is connected.

## Open questions

1. Add a "Turn off" button while waiting (no PIN), or keep Stop Remote only inside the PIN-gated Pair dialog as today?
2. Waiting ring colour: neutral white (mock) or amber? Blue is reserved for actions/selection and orange is gone.
3. Car ID behind Details: fine for PC-window users; CLI users type the ID. Keep it folded, or show it small under the code?
4. Path row moved into Details. The owner accepted it earlier as part of the page; OK to fold it?
5. Session limit as a stepper instead of the slider?
