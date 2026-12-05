# About (v4)

Files: `about.html/.png` (page, debug text folded), `about-dlg-kofi.html/.png`, `about-dlg-licenses.html/.png`.
Based on the approved `design/ui/about/about-C-licenses.html` layout: identity on the left, car facts and debug info on
the right. Both QR codes are decorative random SVGs and **do not scan**. Sample data only.

## Layout

- Header: "About" + "Read-only: nothing on this page changes the car".
- Left, no box: logo, name, "Version 0.1.0 (code 1)", "Commit 5c42258 · built 4 Dec 2026, 22:10", "Debug key · GPL-3.0",
  GitHub QR + link, then two full-width buttons: Support on Ko-fi, Licenses.
- Right, main card **This car**: 8 read-only facts, one per row, plain font, values in human words.
- Right, second card **Debug info**, folded by default: one line plus Show / Save .txt / Copy (the page's one blue button).

## Every current function and where it went

| Today (car screenshot + `buildAboutPage`, `aboutOpen`, `showKofi`, `showLicenses`) | v4 |
|---|---|
| Identity card (logo, name, "0.1.0 · code 1 · 5c42258", "Built … · debug key") | Same content without the box. The version gets its own line, and commit + build date move to one muted line |
| GitHub QR (138 dp) + URL | Kept on the page, a bit smaller (124 px) |
| "Support on Ko-fi" button (Ko-fi blue text) + URL line under it | Neutral button with a cup icon. The URL line moved into the dialog, and Ko-fi blue was dropped because blue means primary |
| Licenses button | Kept |
| This car card: Product, Model, Android, Active slot, This app runs as, Root (GMW), SELinux, Wireless ADB | Same 8 facts, plain text instead of monospace, more air between rows. "Root (GMW) ● ready · localhost:57577" → "Root helper (GMW) ● Ready". "_a" → "A". Wireless ADB "on · port 5566 · persist 5555" → "On · port 5566 · stays on after reboot". The raw values stay in the debug text |
| "Never shown here: VIN, GPS, Wi-Fi names, IP addresses." | Kept, quiet footer of the car card |
| Debug info card: text pane always open (version, product, slot, user, GMW, SELinux, adb, storage, masked VIN/IP/Wi-Fi/GPS, last 20 history lines) | Folded by default. **Show** opens the same masked text in place: the debug card grows to fill the right column, and This car folds to one line ("This car · Geely EX5 · Android 11 ▸") until you hide it again |
| Save as .txt, Copy (blue) | Kept: "Save .txt", "Copy" (blue). Both work while folded |
| "Masked by pattern; check before you send it to anyone." | The card line says "Masked text to paste into a bug report". The warning moves to the Copy/Save result message (it is already there in code: "Copied (masked). Check it before you send it to anyone.") |
| Ko-fi dialog: QR 320 dp, URL, "Scan with your phone, or open it in the car's browser.", Close / Open in browser | `about-dlg-kofi`: QR 280 px, URL as the big line, one sentence "Scan with your phone. The app itself sends nothing.", Close / Open in browser (blue) |
| Licenses dialog: list tailcat / ZXing / EX5 Dev Tool / Thanks, text pane from `license-*.txt` assets, hint, Close (blue) | `about-dlg-licenses`: the same 4 items as plain rows (selected = raised + blue edge), text pane with a fade at the bottom, hint and Close on one footer line. Close is no longer blue (nothing to confirm) |

## What got simpler

- 3 boxes plus an always-open text box became 2 cards; the identity column sits on the page background.
- The debug text is folded: a 12-line monospace block no longer fills half the page. Copy and Save still work without opening it.
- Car facts read as words ("Ready", "stays on after reboot", "User 11") instead of ports and prop values. The raw values stay in the debug text.
- One blue button on the page (Copy) instead of three accent-coloured elements (Ko-fi text, Copy, the selected licence).
- Three small URL and build lines merged into two muted lines under the version.

## Checks

- Every PNG checked by eye: no clipped or overlapping text, rail identical to `_template.html` (About selected).
- The page also fits the car's visible height (~668 CSS px between the car's own bars): render checked in a scratch copy.

## Open questions

1. Should "Show" open the debug text in place (proposed: the car card folds to one line) or in a dialog like Licenses?
2. Should "Product antora1000_e245_plus_car" stay in the visible facts, or move to the debug text? It is the most technical value left.
3. Ko-fi: keep "Open in browser" (built) or show the QR + link only? The rail footer says "sends no data out".
4. Should "Active slot" show "A" (mocked) or the raw "_a" suffix?
5. Ko-fi button colour: keep it neutral (mocked), or bring back the Ko-fi light blue as a brand exception?
