# Apps (v4)

Files: `apps.html/.png` (Overview tab), `apps-manage.html/.png` (Manage app tab, extra state so the risky group is
visible without a dialog on top), `apps-dlg-usb` (USB drive), `apps-dlg-clear` (risky confirm: Clear data),
`apps-dlg-move-usb` (Move to USB confirm), `apps-dlg-storage` (Internal storage breakdown, extra).

Layout: header (title, status, two storage buttons) + 2 cards: app list (left, 372 px) and app detail (main card).

## Every function and where it lives now

| Today (car screenshot + `MainActivity`) | v4 |
|---|---|
| Filter tabs All / User 0 / User 11 / System / Disabled (top of page) | List card: one selector `All apps · 148 ▾` (same five options) |
| Storage card: caption, `Details ▾` legend toggle, Internal row (57 %, 9.4 of 16.4 GB, segmented gauge, GB ticks), USB drive row (2 %, 503 MB of 27.6 GB, bar) | Header: two compact buttons `Internal 57%` (mini segmented bar) and `USB drive 2%` (USB green). "X of Y", gauge, ticks and the legend move into the Internal storage dialog (`apps-dlg-storage`) |
| Legend: Apps, App data, Media & files, Car logs, Temp files, Other users, System, Not identified, Free (colour, name, size) | Internal storage dialog, two columns, same colours and names |
| `USB drive…` button | Merged into the `USB drive 2%` button (always shown; with no drive it reads `USB drive · none` and the dialog says so in one sentence) |
| `Biggest first` (blue) | List toggle `Biggest first ⇅` (label = current order) + `Show biggest apps first` in the storage dialog. No blue button on the page itself |
| Search (name or package) | Same, top of the list card |
| A–Z / Size pills | Merged into the one sort toggle above |
| Row: name, package (mono), U0/U11 badges, size, fold arrow; child rows per user | Row: name + plain user line (`User 11`, `Users 0 + 11`, `System app · user 0`), size right. Chips only for exceptions: `USB` (green), `Disabled` (red). Package goes to the detail's Details fold. A two-user package is one row; the detail header then shows a `User 0 / User 11` switch instead of the fold-out child rows |
| Empty detail "Pick an app on the left…" | Same sentence in the detail card (rule 9) |
| Detail header: letter icon, `name · user N`, `package · signer` (mono), Copy, Export | Icon, name, `User 11` chip, `User app · version 2.4.1`; Copy and Export as icon + label buttons. Package, signer SHA-256, version code, APK path, install date -> `Details · package, signer, paths` fold |
| Tiles Version / Location / Updated / Data / State with sub-texts | Four facts: Size (data under it), Location (`can move to USB` / why not), Updated (installed under it), State (`Enabled` green / `Disabled` red). Version moved to the header line; cache size into Details |
| Permissions: All / Granted / Denied filter with counts, every permission listed, runtime ones as `● on / ○ off`, fixed ones `fixed · granted` | Visible: only permissions you can change, as switches with a granted/denied word and one `PIN` tag on the section. Fixed ones fold into `Fixed at install · 11 granted`; the All / Granted / Denied filter sits inside that fold when opened (the visible list is short). Tapping a switch keeps today's `confirmPermission` (confirm + PIN, no gear P) |
| Force stop | Overview action bar, no tag (user apps stop at once; a system app keeps its warning + PIN confirm) |
| Move to USB… / Move to internal… (hidden for Dev Tool, system apps, root services; dim while the drive or gear is not ready) | Overview action bar, USB-green button with `P · PIN`; same hide/dim rules |
| Clear data…, Disable… / Enable, Uninstall keep data…, Clean uninstall… | `Manage app` tab: one row each with a one-line plain explanation and a red button with its tag (`P · PIN`, Clean uninstall `Hold 3 s · P · PIN`). A disabled app shows `Enable` (no tag) in the Overview action bar instead |
| Rule sentence "Clear data, Disable, Uninstall: gear P + PIN … Now: Gear P · 0 km/h" | Tags on the buttons; gear in the header status (`car is in P` / `car not in P`); the rule is explained once inside each confirm (`apps-dlg-clear`, `apps-dlg-move-usb`) |
| "Dev Tool cannot stop, clear or disable itself" | Same sentence in place of the action bar for Dev Tool; Manage buttons dimmed |
| Page message line (`appsMsg` / `appsInline`, e.g. refusals, "Sent…") | One line just above the Overview action bar (one sentence + one action, e.g. `Needs gear P · now D`) |
| USB drive dialog: disk id, SETUP 1-3 + Survives reboot, Check after reboot, Undo all…, Apps on the drive + Move back, unplug note, Close | `apps-dlg-usb`: status line (`Ready for apps · 27.1 GB free of 27.6 GB`), Setup checklist with green ticks, `Check after reboot` on the reboot row, apps with `Move back · P · PIN`, one-line unplug note, disk/volume ids in Details, `Undo all… · Hold 3 s · P · PIN` bottom-left, Close bottom-right. Plain drive: the checklist shows what is missing and one red `Use for apps… · Hold 3 s · P · PIN` with the erase warning as one red line. No drive: one sentence |
| Confirms for Clear data / Disable / Uninstall (confirm + PIN), Clean uninstall (hold 3 s + PIN), system-app warning | One dialog pattern (`apps-dlg-clear`): question as title, package + user in mono, what happens in plain words, a two-line "needs" block (`✓ Car in P`, `• Your PIN · next step`), Cancel + red action with `PIN next`. Clean uninstall uses the same with a hold button; a system app adds one red warning line |
| Move confirm | `apps-dlg-move-usb`: From Internal -> To USB drive boxes, one sentence on stop/unplug, same needs block |
| Permission grant/revoke confirm | Same dialog pattern (not mocked): `Revoke Location?`, full permission id in mono, needs block shows only `PIN` |

Nothing was removed.

## What got simpler

- The storage card (2 bars, ticks, legend toggle, 2 buttons, ~170 px) is now two compact header buttons; the breakdown and the USB tools open on tap, so the list and detail get the space.
- List rows drop package names, U0/U11 badges and fold-out child rows; one plain user line, chips only for exceptions.
- The detail splits into Overview (4 facts, only the switches you can use, 2 everyday buttons) and Manage app (4 risky actions, each with one plain line), instead of 6 buttons + all permissions + a rule paragraph at once.
- Safety rules become tags on buttons and one explanation inside each confirm; gear state lives in the header status.
- Three sort controls (A–Z, Size, Biggest first) become one toggle named by its current order.

## Open questions

1. Storage as two header buttons that open dialogs: OK, or keep a slim storage strip above the list?
2. The storage legend colours Apps blue today; the v4 rule says blue = primary/selected only. Keep it, or give Apps another colour (for example light violet)?
3. Fixed permissions and the All / Granted / Denied filter move inside the `Fixed at install` fold. OK?
4. A package installed for users 0 and 11 becomes one list row plus a `User 0 / User 11` switch in the detail. OK?
5. Move to USB sits with Force stop (everyday) rather than in Manage app. OK?
6. The car's own top and bottom bars cover about 50 + 85 px of the 800 px canvas, so on the car the list shows about 7 rows, not 9.
