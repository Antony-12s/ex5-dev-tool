# v4 redesign brief: less dense, same features

Owner's complaint: pages are too dense and not user friendly. Goal: every page reads in 3 seconds on the car screen.
Language: English. All functions stay reachable; nothing is removed silently.

## Canvas and files

- Canvas 1280x800 CSS px = car screen 2560x1600 at 2x. Right rail 212 px (grouped: Connect / Look / Manage / About).
- Start from `_template.html`, link `base.css`, keep the rail markup as is (only move `class="on"`).
- Do not edit `base.css` or `_template.html`. Page-only styles go in a `<style>` block with classes prefixed by the page
  name (`.apps-...`), never short generic names.
- Files per page: `<page>.html` + `<page>.png`, dialogs as `<page>-dlg-<name>.html` + `.png` (the page dimmed behind a
  `.scrim` with one `.dlg`), and `<page>.md` with notes.

## Rules

1. Page header: title + ONE plain status sentence ("ADB is on · turns off in 14 min"). At most one primary (blue) button
   per page, in the header or the main card.
2. At most 3 cards on screen. One main card gets most of the space. No card inside a card.
3. Progressive disclosure: technical strings (property names, signer hashes, uids, paths, package names in titles,
   raw counters) go behind a folded "Details" row or into the item's detail view. Show human names and outcomes first.
4. Type: body 15 px, secondary 13 px, nothing under 12 px. Big values 28-44 px. Monospace only for values in details.
5. Touch: buttons and rows at least 48 px tall (96 px on the car). Spacing on an 8 px grid; card padding 20-22 px;
   gaps 16 px. Prefer white space over divider lines.
6. Colour meaning: blue = primary action / selected only; green = ok / on; amber = warning; red = danger. USB green
   `#7fe0a0` only for USB things. No orange anywhere.
7. Safety rules stay exactly as today (gear P, PIN, hold 3 s, confirm), but show them as a small tag on the button
   (`<span class="need">P · PIN</span>`) instead of sentences. Explain the rule once, inside the dialog.
8. Long lists: one main line + one muted line per row, a search box and at most one filter selector. Selection opens a
   detail panel or dialog, not more columns.
9. Empty, loading and error states: one sentence + one action ("Could not read the list · Retry").
10. Sample data only. Never real VIN, GPS, odometer, Wi-Fi names, IPs or serials: use obvious samples
    (`192.0.2.20`, `[hidden]`).

## Notes file (`<page>.md`)

- Every function on the current page (from the screenshot and the code) and where it lives in the new design
  (visible / in Details / in a dialog / proposed merge or removal, with the reason).
- What got simpler, in 3-5 bullets.
- Open questions for the owner.

## Check before reporting

- Render with Edge headless:
  `"/c/Program Files (x86)/Microsoft/Edge/Application/msedge.exe" --headless=new --disable-gpu --hide-scrollbars --window-size=1280,800 --screenshot="<abs png>" "file:///<abs html>"`
- Look at every PNG (vision): no clipped or overlapping text, nothing below 800 px, rail identical to the template.
