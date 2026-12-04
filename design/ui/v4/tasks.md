# Tasks (v4)

Files: `tasks.html/.png` (HUD Cluster selected: two users, each with its own Stop), `tasks-dlg-stop.html/.png`
(system app Bluetooth selected, Stop confirm on top).

Layout: header (title, status, filter) + 1 main card (totals, column names, two sections of rows).

## Every function and where it lives now

| Today (car screenshot + `MainActivity`/`TaskStats`) | v4 |
|---|---|
| Filter All / User 0 / User 11 / System | Header right, one segmented selector |
| `Refresh 2 s` label | Status sentence: `21 apps running · updates every 2 s` |
| Big totals CPU % / Memory % / Storage above the columns (follow the filter) | Kept, 28 px, same place |
| Column names Name / Status / CPU / Memory / Storage; click to sort (not Status), ▲/▼ on the sorted one | Name / CPU / Memory / Storage, same sort rules; the sorted column name is bold with ▼. Status column removed (see below) |
| Section headers `Apps · user 0, 10, 11` and `System` (red) | Same two sections; System carries the tag `Stop · PIN` instead of red text |
| Row: label, package (mono), U11 badge + `Running` / `System`, CPU, Memory, Storage with heat shading, `Force stop` / `this app` / `stopping` spinner | Row: name + plain user line (`User 11`, `Users 0 + 11`, `System · user 0`, `User 11 · this app`), three values. Status removed: every listed row is running and the section already says System. Package moves into the expanded row. Heat kept but lighter, as separate soft pills (no solid colour columns). `stopping…` spinner shows inside the Stop button |
| `Force stop` on every row | Tap a row to select it; the row opens with `Stop` (user apps: stops at once, no dialog, owner's rule) or `Stop · PIN` (system apps: warning dialog then PIN). Dev Tool's row never shows Stop |
| Group row per package (arrow + count) with child rows per user | One row `Users 0 + 11` with summed values; selecting it shows one sub-row per user with its own CPU, memory and `Stop` |
| Row click -> App info (Apps page, package selected) | `App info ▸` button in the opened row (a row tap now selects instead of leaving the page) |
| System stop dialog ("Stop a system app?", name, package · user, red warning, Cancel / `Stop anyway · PIN`) | `tasks-dlg-stop`: same content, rule said once: `Your PIN is asked on the next step. Apps you installed stop at once, without this dialog.` |
| Message line (`taskMessage`: "Starting root stats…", "App data sizes not measured: …", stop results) | One line under the column names, only while there is something to say (rule 9: one sentence + one action, e.g. `Could not read stats · Retry`) |
| Rows update in place; order frozen after the 2nd sample; header click re-sorts once | Unchanged behaviour (not visible in a still mock) |

Nothing was removed.

## What got simpler

- About 20 `Force stop` buttons become one `Stop` in the selected row.
- The Status column and the package line under every name are gone; the section tells system from installed.
- Parent + child rows per package become one row; the per-user split appears only when you pick it.
- Heat shading is lighter and split into soft pills, so the table no longer reads as solid colour columns.
- The refresh label and the system-stop rule move into the status sentence and a tag.

## Open questions

1. Stop now takes 2 taps (select row, Stop) instead of 1. OK, or keep a small Stop on every row?
2. A row tap selects instead of jumping to Apps; App info is a button in the opened row. OK?
3. Remove the Status column? (It only ever says `Running` or `System`.)
4. Heat shading: keep it lighter on all three columns (as mocked), or only on the sorted column?
