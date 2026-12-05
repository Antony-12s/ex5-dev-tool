# Log (v4)

Files: `log.html/.png` (live view, recording off), `log-dlg-filter.html/.png` (levels + tags, merged),
`log-dlg-save.html/.png` (save dialog). All lines are invented samples; no car log content.

## Where every current function lives

| Today (car screenshot + `buildLogPage`, `paintLog`, `showLogTags`, `showLogSave`, `toggleLogRecord`) | v4 |
|---|---|
| "LOGCAT" caption + status "Live · 4,084 lines shown of 4,084" / Paused / "from the recording" / notes | Header status sentence ("Live · 4,084 lines · recording off"; "1,516 of 4,084 lines" when filtered; Paused in amber) |
| Pause / Resume | Header button |
| Clear (view only, not the car's log) | Header button renamed `Clear view` so it is clear the car's log is untouched |
| Save… (accent) | Header primary → Save dialog |
| Search "text, tag or PID" with highlight | Card toolbar, unchanged |
| Level chips V D I W E (V off by default) | Filter dialog, "Levels" row with full names and colour dots; summary on the Filter button ("Debug to Error · all tags") |
| Tags ▾ popup: find box, ticks, line counts, most lines first, Clear tags, badge count | Same Filter dialog, "Tags" section; button badge "2 tags" when any are picked |
| Line: time.ms, PID, level, tag, message, mono 12 px, one line, ellipsized | Time shown once per second in a gutter, level badge (E red, W amber, I green, D grey), tag muted, message 15 px. PID and the exact ms time appear when a line is tapped (expands in place, full text wrapped) |
| Error lines | Light red row tint so they stand out in a scroll |
| Auto-follow at the bottom (transcript mode) | Same; one muted hint under the list "Following new lines · tap a line to see it whole" |
| "Log not coming: GMW refused / not reachable / cannot read" | Status sentence in amber + one Retry action (rule 9) |
| Record in the background: switch, title, "since HH:mm · X MB of 200 MB" / "Off · last recording X MB", size bar, long hint | Slim second card: switch, title, one-line hint, state on the right. While on: title "● Recording since 22:10", right side "38.2 MB of 200 MB" and the thin bar appears (not shown in the still, because the rail footer would change too) |
| Record confirm "Record the log in the background?" | Unchanged dialog (explains the 200 MB cap and that it keeps running) |
| Save dialog: This view vs Whole recording, Masked (default) vs Raw + warning, file name | Same choices as radio tiles; Masked marked "recommended"; Raw keeps the amber warning; file name in monospace |
| Saved logs in Files › Logs | Said once in the record hint and the Save dialog subtitle |

Nothing is removed. The tag popup becomes a dialog (the brief's dialog pattern) and absorbs the level chips.

## What got simpler

- One filter control instead of five level chips plus a Tags dropdown; the button says what is filtered.
- Every action is in the header (Pause, Clear view, Save…); the card only holds search + the log.
- Lines read like a timeline: the time is printed once per second, messages are 15 px proportional text, PID moves into the tapped line.
- Errors and warnings are findable at a glance (coloured badge + red row tint) instead of a single coloured letter.
- The recording strip lost its 2-line paragraph; the full rule is in the confirm dialog where it matters.

## Open questions

1. Tap a line to expand it (full text, PID, exact time) is new. OK, or keep lines as plain non-tappable text with PID in the row?
2. Filter as one dialog (levels + tags) vs today's drop-down popup under the button: dialog OK on the car?
3. Should the expanded line offer "Show only this tag" (one tap to filter)? Not in the app today, so not mocked.
4. Show milliseconds in the gutter (22:23:31.946) or seconds only as mocked?
