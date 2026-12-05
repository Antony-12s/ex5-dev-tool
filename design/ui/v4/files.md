# Files page (v4)

Mocks: `files.html` (APK selected, sharing off), `files-sharing-on.html`, `files-no-access.html`, and dialogs
`files-dlg-actions.html`, `files-dlg-share-start.html`, `files-dlg-share-qr.html`, `files-dlg-install.html`,
`files-dlg-delete.html`. Sample data only; the QR is a decorative random SVG and does not scan.

Layout: header (title + one status sentence), one main browser card (Places column, toolbar, file list, selected-file
bar pinned at its bottom), one compact Wi-Fi sharing card under it. Two cards on screen. One blue button: Install.

## Every function and where it lives now

| Today (screenshot + `buildFilesPage`, `buildFileCard`, `showFileActions`, `toggleShare`, `installApk`) | v4 |
|---|---|
| Root chips Car storage / USB · name / Received / Logs | Visible: "Places" column inside the browser card, one 60 px row each with a one-line hint. USB uses the USB green icon. |
| ↑ Up button | Visible: "Up" button in the toolbar. |
| Path text `Car storage /Download` (mono, muted) | Visible: breadcrumb "Car storage › Download" in normal type. |
| Refresh button | Visible: icon button at the toolbar end. |
| All / APK only filter (two buttons) | Visible: one segmented selector. |
| "17 items · 0 APK" counter line | Header status sentence ("7 items in Download · Wi-Fi sharing is off"). The APK count is dropped: the APK chip on each row shows it. |
| File rows: emoji icon, name, APK tag, mono size + date | Visible: icon tile, name, one muted line "size · date" (folders: "Folder · date"), APK chip, chevron on folders. |
| Tap = select, second tap or long-press = copy/delete menu | Unchanged gestures. Selected row gets the blue left edge (blue = selected). |
| Selected-file card: name, Size, Package, Version, Signer, On the car, Install, Copy to Received, note | One bar at the card bottom: name + one human line ("Update for Catfish Battery · 1.6.3 on the car → 1.6.4 · 18.2 MB"), buttons Copy to Received, More, Install `PIN`. Package and signer move to the install dialog and to Details in the actions dialog. The note "Install asks to confirm..." is replaced by the `PIN` tag. |
| File actions menu (Install, Copy to each root, Delete, Close) | `files-dlg-actions`: Install (blue), one "Copy to" row with the other roots as three buttons, Delete (red, `confirm` tag), folded Details (full path, package, signer), Close. Opened by second tap, long-press or More. |
| Delete confirm (path + "Cannot be undone", folder variant) | `files-dlg-delete`: file name as title, size + place, "This cannot be undone" box, red Delete. Folder variant adds "Deletes the folder and everything in it." |
| Access card (Grant via GMW / Open settings) when all-files access is missing | `files-no-access`: the list area becomes an empty state: one sentence, Grant access (blue), Open Android settings (ghost). Start sharing is dimmed. |
| "Allow all-files access?" confirm with the appops command | Kept as is (not re-mocked); the command line goes into a folded Details row in that dialog. |
| Share over Wi-Fi card: OFF/ON, hint, QR, URL, Start/Stop, event log | Compact card: "Wi-Fi sharing · Off" + one line + Start sharing `PIN`. When on: "On", address, download/upload counts, Show QR, Stop sharing (`files-sharing-on`). The QR moves into a dialog (`files-dlg-share-qr`). The event log lines stay in History; the card shows only the counts. |
| "Start Wi-Fi file sharing?" confirm, then PIN | `files-dlg-share-start`: three bullets (who can download, uploads only into Received / no delete or overwrite, saved logs never shared), one "Why the PIN?" box (new link each start, 15 min idle stop, 20 wrong links stop it), Start sharing `PIN next`. |
| QR + link after start | `files-dlg-share-qr`: QR left, link, what phones can do, when it stops; Stop sharing + Close. |
| Install APK confirm (name, size, package, version state, full signer, user, verifier note, warnings, PIN) | `files-dlg-install`: outcome first ("Update · Catfish Battery 1.6.3 → 1.6.4"), then an always-open "Check before you install" block with package and the full SHA-256 signer (safety rule: shown on the confirm, not folded), signer check line, one "How it installs" box. Downgrade and "this is Dev Tool itself" warnings go in that block as amber lines when they apply. |
| Different signer → "Clean uninstall, then install?" (3 s hold) | Unchanged flow; same dialog layout with a red "Different signer" line and the hold button. Not re-mocked. |
| Messages line (Copied →, Deleted, Could not read this folder...) | Header status sentence takes the latest result for a few seconds, then returns to the state sentence. Errors follow rule 9 (one sentence + one action). |

## What got simpler

- Two cards instead of three blocks, and one blue button instead of three accent-filled controls (Start sharing, All filter, chips).
- The selected file is one bar with a plain outcome sentence; package names and signer hashes appear only where you must check them (the install confirm).
- Sharing takes one 84 px strip when off; the QR shows only when you ask for it, so the browser keeps its height.
- Places are a fixed column, not a scrolling chip row, so the current root is always visible and USB stands out in USB green.
- Copy targets collapse from four full-width buttons to one "Copy to" row.

## Open questions

1. App name in the bar and install dialog ("Catfish Battery") needs `applicationInfo.loadLabel()` from the archive; today the code shows only the package name. OK to add?
2. The task mentioned a read/write level for Wi-Fi sharing. The code has none: phones always download from car storage + USB and upload only into Received. Keep it fixed, or add a "Download only / Download + upload" selector?
3. "Copy to Logs" exists today because the copy menu lists every root. Drop Logs as a copy target?
4. Show QR + Stop sharing in the compact card when on, or a single "Sharing on" button that opens the QR dialog?
5. Before any commit, the repo leak scan wants sample IPs from 192.0.2.x; these mocks use 192.0.2.20 as BRIEF.md asks.
