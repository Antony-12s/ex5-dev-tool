# Signals (v4)

Files: `signals.html/.png` (VHAL, snapshot taken), `signals-dlg-detail.html/.png` (row detail),
`signals-dlg-adapt-module.html/.png` (ADAPT mode behind the module chooser). All values are samples.

## Where every current function lives

| Today (car screenshot + `buildSignalPage`, `updateSignalPage`, `chooseAdaptModule`, `exportCsv`) | v4 |
|---|---|
| Source switch VHAL / APVP / ADAPT | Header, segmented control next to Export (page-level choice, not a row filter) |
| Search "name, hex or ID" | Card toolbar, unchanged behaviour |
| `Module: X ▾` button (ADAPT only) | Card toolbar, first control, ADAPT mode only → module dialog |
| ADAPT module chooser (plain list) | Dialog with 2-column tiles: module id + plain label, current one marked; tap opens it, Cancel closes |
| "Changed only" toggle | Segmented `All 622 / Changed 2`: same filter, the count replaces the "changed since snapshot" stat |
| Snapshot / Retake | `Snapshot` before the first one, `New snapshot` after (one button) |
| Clear snapshot (greyed when none) | Ghost `Clear`, shown only while a snapshot exists (hidden in the ADAPT screenshot) |
| Export CSV (accent) + confirm | Header primary button; the confirm dialog (row count, privacy text) stays as is. ADAPT: disabled `No CSV` |
| Stat blocks: signals, pinned, changed, source state | Status sentence ("Live from VHAL · 622 signals · snapshot at 22:18"); pinned count = "Pinned · 3" group label; changed count = segment |
| "N shown" while searching | Status sentence tail ("· 41 match") |
| Source state text (connected / not found / APVP table count, location hidden / ADAPT status) | Status sentence. Errors (APVP table missing, ADAPT not available / permission denied) = one sentence + one action in the card (rule 9), e.g. "APVP table not found on this device · Retry" |
| `signalSay` messages (saved path, save failed) | Status sentence tail ("· saved 622 rows to DevTool_VHAL_….csv"; failures in red) |
| "Tap a row to pin" | Star at the row start is its own 48 px target; the row tap opens the detail (behaviour change, see questions) |
| Pinned rows on top (persisted) | Same, under a "Pinned" group label, then "All signals" |
| Columns Prop ID, Hex, Type, Area, Access, Mode | Detail dialog (all of them, monospace) + optional `Columns` picker in the toolbar to add some back to the table |
| Name + description line (APVP module, ADAPT module) | Name + one muted line: a plain label ("Vehicle speed") for VHAL/ADAPT, the module/group for APVP |
| Value with enum meaning (`4 (Park)`), `[string]`, `[hidden]` | Unchanged, right-aligned, 17 px |
| Updated (HH:mm:ss, "—" for static/string/hidden) | Unchanged |
| Changed-since-snapshot row tint + blue edge | Neutral raised row + "was X" under the value (blue is reserved for selected/primary) |
| Fresh value accent + flash (5 s) | Keep as motion in the app (not visible in a still) |
| Location/GNSS/VIN never shown or exported | Unchanged; dialog note says private names show as `[hidden]` |

Nothing is removed. One behaviour changes: row tap = detail instead of pin.

## What got simpler

- 9 columns → 3 (name, value, updated); the 6 technical columns live in the row's detail dialog or the optional Columns picker.
- 4 stat blocks + a hint line → one status sentence; counts sit where they act (segment counts, "Pinned · 3").
- Toolbar of 6 equal-weight buttons → search, one filter segment, one snapshot button; source moved to the header, Export is the single primary.
- Changed rows say what changed ("was 1") instead of only a blue tint.
- ADAPT module picker shows plain names in a grid that fits without scrolling (8 modules).

## Open questions

1. Row tap opens the detail and pinning moves to the star. OK, or keep row tap = pin and open the detail on long-press?
2. Plain labels ("Vehicle speed") would be derived from the property name (strip prefix, sentence case) and a small static map for ADAPT modules. Want them, or show the hex id as the muted line instead?
3. Keep the `Columns` picker (adds Prop ID / Hex / Type / Area / Access / Mode back as narrow columns), or drop it because the detail has everything?
4. The page has no Pause today (values stream live). Add a Pause/Resume to freeze the table while reading, or leave it live-only?
5. Should the detail dialog get a "Copy" (name, hex, value) button? Not in the app today, so not mocked.
