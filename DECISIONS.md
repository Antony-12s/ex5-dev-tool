# Decisions

- 2026-12-04: License = GPL-3.0 (owner's pick). Anyone who ships a changed copy must publish their changes, which suits a
  root/ADB tool. Compatible with the bundled tailcat (BSD-3-Clause) and ZXing core (Apache-2.0); their license texts
  (and ZXing's NOTICE) now ship in the APK as `assets/license-*.txt` (asset root: aapt2 on Windows writes a backslash into the zip local header for assets in subfolders, which Android rejects), which BSD-3 requires and the APK lacked before.
  The About page shows them behind a Licenses button.
- 2026-12-04: More app space = USB adoptable storage, not a repartition. `userdata` is the last partition on sda and
  can only grow by moving its start into `maps`, which wipes `/data` and risks a bricked head unit. Forcing adoptable
  storage (`sm set-force-adoptable true`) and formatting a USB drive as private worked on the car, and a moved app
  (Vivaldi) launched from it. Reboot survival is not yet tested. Findings: `docs/partitions.md`,
  `docs/adoptable-storage.md`. The Dev Tool Storage feature for this shipped in v0.2.0.

- 2026-11-26: Files, Wi-Fi share and APK installer. File access = MANAGE_EXTERNAL_STORAGE granted by
  `appops set` via GMW (or the settings page). Wi-Fi share is an in-app HTTP server (port 8686) that needs a fresh
  8-char token per start, PIN gate, uploads only into Download/DevTool, never deletes/overwrites, stops after 15 min
  idle or 20 wrong tokens. APK install goes through GMW: the app stages the APK in its own files dir, root copies it to
  /data/local/tmp (system_server cannot open APKs under /data/media: "Failed to load asset path ... from fd"), installs
  for this user with the verifier off, and restores the previous verifier values in the same command chain.
  Permissions page can now grant/revoke runtime permissions via GMW (`pm grant/revoke --user U`), confirm + PIN,
  strict name check against shell injection.

- 2026-11-26: PIN entry uses the app's own keypad (no system keyboard). PIN is optional: "no PIN" mode needs the current
  PIN to switch on, and every ADB-on (and verifier-off) then shows a security warning instead. Removed "turn off when
  leaving P" (owner works with gear changes while ADB is on). Added a toggle for adb-install verification
  (`verifier_verify_adb_installs` + `package_verifier_enable`, via GMW, read back): the car's verifier times out offline
  and blocks `adb install`. Turning it off needs confirm + PIN gate; turning on needs nothing.

- 2026-11-25: First page = "Console" (`design/ui/v2/v2-2-console.html`), built in the app: status band (state,
  auto-off countdown + bar, one big orange "Turn ADB off" / outlined "Turn ADB on" button), Log terminal (16 latest lines,
  timestamps dimmed, ✓/✗ tinted, full log in a dialog), connect card with inline QR, settings card (timer segments,
  persist, gear-off placeholder, PIN). No top bar: brand + offline note live in the right rail. Chosen over Gauge and
  Instrument variants. ON = orange (live risk), OFF = neutral.

- 2026-11-25 (later): Logo switched to B "Dev gauge" (`design/final/b-dev-*.svg`, icon `b-app-icon.svg`): big "Dev"
  letters drawn as paths inside an open gauge ring, last ~65° of the ring orange. Owner asked for B with Dev big.
  Dev stops reading at 16 px (ring stays); fine for launcher sizes. Replaces C below.
- 2026-11-25: Logo = C "Switch D" (`design/final/symbol-on-dark.svg`). SUPERSEDED by B above. Two-tone: body ink #ecebe5, knob = orange
  #ff7a1a (orange = ON / accent only). App icon = same mark on a #131312 rounded tile, built in `app/res/mipmap-*`
  (48-192 px). Scale 1.8 inside the 256 viewBox so the mark fills about 60% of the tile.
- 2026-11-25: Palette: bench #131312, panel #1b1b19, line #2c2c28, text #ecebe5, muted #aeaba1, accent #ff7a1a.
  Status greens/reds kept for success/error text.
- 2026-11-25: Rail moved to the RIGHT (driver side, right-hand drive).
- 2026-11-25: Layout B (three columns: readout / big action / rail) is a mockup only (`design/ui/layout-b-instrument.html`).
  The app's ADB page still uses the card layout. Rebuilding it as B is a separate step.

- 2026-11-25: UI direction = `mockup/dev-tool-mockup.html` (dark card dashboard: status strip, toggle card,
  connect/QR card, history, left rail with 5 phases). Alternatives A–D in `mockup/` were rejected.
- 2026-11-25: Build with SDK tools only (aapt2 → javac → d8 → zipalign → apksigner, `build.sh`); JVM tests run first.
- 2026-11-25: GMW transport VERIFIED on car: raw command text (<=1000 bytes) to 127.0.0.1:57577 returns `ACK1`
  and runs as root (`id` -> uid 0, context netd). Output must go to a file; ACK only means accepted. Probe file removed.
- 2026-11-25: Car display measured 2560x1600, density 160.
- 2026-11-25: Auto-off uses an EXACT alarm (`setExactAndAllowWhileIdle`, no permission below Android 12). The first
  version used `setAndAllowWhileIdle` and dumpsys showed a ~22 min window on a 30 min timer, so it fired late.
  It only closes sessions this app started; ADB opened elsewhere is left alone. The visible app also self-checks.
- 2026-11-25: "Keep ADB on after reboot?" writes `persist.adb.tcp.port` (5566 on, -1 off) after a confirm dialog and a PIN for ON.
  Car value today is 5555, so the row reads as ON there; turning it off changes boot behaviour (not tested on the car).
- 2026-11-25: Gear-based auto-off is NOT built: it needs a background service holding the VHAL stream.
- 2026-11-25: Live Status reads VHAL over our own plain-java.net HTTP/2 client (`VhalStream`), read-only, no polling.
  Verified on the real car from a PC JVM (669 values; gear 4=P, speed 0, Wh level/capacity, odometer).
  EV_BATTERY_LEVEL is energy in Wh, so % is shown as an approximation (level / capacity).
- 2026-11-25: Signal Explorer (phase 3, VHAL half): every (property, area) the VHAL stream pushes, with names from a
  table pulled from the car's `get-carpropertyconfig` (`app/assets/vhal_props.tsv`, 644 props, only ~94 have standard
  names; vendor ids show as hex), search, pin, snapshot diff, only-changed filter, CSV export in EVCC's 22 columns.
  Strings, bytes and mixed values are NEVER decoded or exported (INFO_VIN is a string property): only `[string]`.
  CSV leaves columns we cannot know empty (group, area name, description, options, write history).
- 2026-11-25: APVP signals (gRPC :40005, ~3200 ids, request > 64 KB so HTTP/2 flow control is needed) are NOT built yet.
- 2026-11-25: PIN guards turning ADB ON only (off never asks). 4-8 digits, salted SHA-256, 5 wrong = 30 s lockout.
  It only protects the UI switch: anything with root (GMW, adb root) bypasses it.
- 2026-11-25: QR uses ZXing core 3.5.3 (Apache-2.0, `libs/`, sha1 checked against Maven Central). QR text is
  `adb connect <ip>:5566` (decoded back from a screenshot to confirm).

- 2026-11-27: Watchdog for wireless ADB (opt-in, default off). Why: adbd on the car restarts without a reason we know (2026-11-27: at ~09:44 and ~11:58), and any session drops with it. What: while an ADB session THIS app turned on is running, `WatchdogReceiver` probes 127.0.0.1:5566 every 15 s; after 2 misses it re-sends the enable command through GMW, at most once per 60 s. Auto-off and the owner's OFF disarm it, so the timer still wins. Enabling needs confirm + PIN. Not re-armed after a reboot (the next ON from the app arms it); the app re-arms its alarm when opened. Emulator-verified: revive after drop (~25 s), OFF and auto-off stop it. Not yet tested on the car. Known risk: if Custom Profiles restarts adbd on purpose, the watchdog will fight it (cooldown limits the rate).

- 2026-11-27: BootReceiver (RECEIVE_BOOT_COMPLETED). After a car boot, a watched session of an enabled watchdog resumes (auto-off deadline re-armed, watchdog chain re-armed); if the auto-off time passed while the car was off, ADB is closed instead. Emulator real-reboot test: app resumed with the UI closed, watchdog re-enabled ADB 30 s after boot. Not yet tested on the car (user 11 start timing, GMW readiness at boot).

- 2026-12-01: App UI is English only. The Thai/English switcher (Lang) and every Thai string were removed, per owner request (the repo must be English). 258 JVM tests pass, 0 FAIL.

## Car read rules adopted from Catfish Battery (2026-12-02)
- Event, not poll: car values come from gRPC streams (VHAL :40004, APVP :40005) or Car manager callbacks. No timer loop that asks the car for values again and again (`cmd car_service` loops are banned).
- One manager per process: create once, reuse, never recreate after a failed read.
- Live only: a value the car marks unavailable or error is shown as such, never as an old number. Clear the store on disconnect.
- Platform gate: car-specific reads only when `ro.build.product` has the stand-alone token e245.
- Read-only policy: `test/ReadOnlyPolicyTest` fails the build if app code names a car-property setter (setFuncValue, writeSignal, setProperty, set*Property, SetPropertyValue). Our own GMW commands (ADB, verifier, permissions, install) are a separate, owner-approved write path and are not covered by that test.
- No root and no adb in a car-value read path. Root shell-out (GMW) is allowed only for the owner-approved features (ADB monitor, Tasks/System stats) and must not be a tight loop.
- Own code only: write the car-facing code from public docs. Never copy from unlicensed projects (Custom Profiles, EVCC).

## System and Tasks pages (2026-12-02)
- Head-unit stats a normal app cannot read (/proc/stat, cpufreq, Mali GPU nodes, thermal zones, other apps' /proc entries, app data sizes) come from ONE read-only root script per page, started through GMW only while that page is visible (`SysStats.command` 1 s, `TaskStats.command` 2 s). The script writes a tmp report, `mv`s it into the app's external files dir, and exits by itself when the heartbeat file the app rewrites every second is older than 5 s or missing. The app starts it only when no fresh report exists (never one process per tick). This is a timer by design, recorded here as the owner-approved exception; it never touches car values.
- History rings (60 samples) live in memory only while the page is visible. Unreadable values show n/a and leave a gap in the graph.
- Tasks force stop: installed apps stop with no dialog (owner's explicit choice, overrides confirm-every-write); system apps show a warning dialog, then the PIN. The command `am force-stop --user <u> <pkg>` is built only after a strict name check (`PermCommand.isSafeName`); the result is verified on the next process list and written to History. Dev Tool never offers to stop itself.
- Tasks CPU % follows Windows: process ticks / ticks of all cores in the same interval, so rows add up to the CPU total. RSS assumes 4 KB pages.

## Remote: first pairing from the Windows GUI (2026-12-02) [SUPERSEDED by the entry below]
- The PC pairs with the Device ID (8 characters) plus the 6-digit code. There is no address field, no relay and no third-party service (no Cloudflare Worker, no account).
- Why this is possible: the ID is `base32(SHA-256(address))[:8]`, so it cannot give the address back. The car sends the address itself over the home Wi-Fi after it checks the code; the PC recomputes the ID from that address and saves it only if it matches the typed ID.
- First pairing therefore needs the PC and the car on the same Wi-Fi. After that the saved address is used through tailcat from anywhere, as before.
- Rejected: deriving the address from the ID (tailcat v0.8.0 has no seed API, a fork would be needed, and 8 base32 characters are only about 40 bits of secret). Rejected for now: a rendezvous Worker (extra infrastructure, address stored on a server).
- tailcat still uses its DERP relays when a direct path fails. Own DERP servers (`--region <hostname>`) are possible later.
- Status: only the GUI mockup (`design/ui/remote-pc/ex5remote-gui-v1.html`) shows this flow. The car side (LAN answer) and `ex5remote` are not built.

## Remote: pairing by address again (2026-12-02, supersedes the LAN entry above)
- The owner needs pairing over the internet, so the PC pairs with the tailcat address, as before. No Cloudflare Worker, no account, no LAN search.
- Pair dialog: drop a screenshot of the car's QR code (or Ctrl+V / choose file), or paste the address into a masked field. The address is never shown on screen. The Device ID is computed on the PC from the address (base32(SHA-256)[:8], same rule as `deviceID`) and shown in 8 boxes before Pair is enabled.
- Rejected: deriving the address from the ID (tailcat v0.8.0 key generation is random, `key.NewNode()`; a seeded key would make the ID a ~40-bit secret) and LAN-only pairing (cannot pair from outside the home network).
- Mockup only: QR reading and the address are simulated. The real build needs a QR decoder (for example gozxing or a Go QR library) and a clipboard image read.

## ex5remote window (Go + WebView2), 2026-12-02
- The PC client gets a window (`ex5remote` with no arguments, or `ex5remote gui`). Go serves the bindings and the page (`remote/pc/ui.html`, embedded) runs in WebView2 (`github.com/jchv/go-webview2`, Edge runtime already on Windows 11).
- QR reading is in Go (`github.com/makiuchi-d/gozxing`), fed by a dropped, chosen or pasted image as a data URL. No PowerShell clipboard reads. The address stays in Go memory and only its Device ID reaches the page.
- Pairing by address only (see the LAN entry above, which is superseded). Device ID = `deviceID(address)`.
- A gate session is started in the background so the window never blocks on the network. Progress comes back as `window.ex5Event({state, msg})`.
- Removed the dead `BUSY` reply (the car never sends it).
- Superseded by the Gio entry below: WebView2, `ui.html` and the data-URL bridge are gone.

## ex5remote window: Gio replaces WebView2 (2026-12-02, supersedes the WebView2 entry above)
- The window is now native Gio (`gioui.org` v0.10.3, pure Go on Windows, no cgo) instead of WebView2, so the same code can later build for Linux and macOS. `go-webview2`, `ui.html` and `dpi.go` are gone; Gio is per-monitor DPI aware by itself (checked: 120 DPI, scale 1.25, sharp text).
- Toolkit-free logic lives in `remote/pc/controller.go` (cars, pending address, QR, pair with duplicate check, connect/disconnect events, rename, delete refused while connected) and is unit-tested without a window. The UI (`gui_*.go`) keeps the approved design (`design/ui/remote-pc/ex5remote-gui-v1.html`): same colours, rail with gear menu, Device ID boxes, code boxes, Pair/Rename/Delete dialogs (Cancel is the default in Delete), small motion (digit pop, wave, shake, modal fade/scale, row slide-in).
- The address stays in Go memory: the paste field is masked and Ctrl+C/Ctrl+X are swallowed in the Pair dialog.
- File drop and clipboard pictures are per OS behind the `native` interface:
  - Windows (built and tested): the Gio window procedure is subclassed for `WM_DROPFILES` (DragAcceptFiles); Ctrl+V reads a `PNG` clipboard entry, then `CF_DIB`/`CF_DIBV5` (own 24/32-bit decoder, alpha ignored; other depths through x/image/bmp), then files copied in Explorer (`CF_HDROP`), else pastes text. Checked live: drag from Explorer, Ctrl+V of a picture and of text, choose file.
  - Linux: Ctrl+V picture through `wl-paste` or `xclip`. File drop is NOT supported yet (Gio exposes no drag-and-drop hook on Wayland/X11; needs a change in gioui.org/app). Not compiled here (Gio needs cgo on Linux; no C compiler on this PC); the file was only type-checked against stubs.
  - macOS: Objective-C (`native_darwin.m`) for NSPasteboard PNG/TIFF and file-URL drops on Gio's NSView. UNTESTED, never compiled (no macOS SDK).

## Remote: three permission levels replace the Shell/Files/Install switches (2026-12-03, mockup)
- Levels: Test connection (default, no PIN: link check only), Read only (PIN: pull, list, screenshot, logcat, system info; no push, delete, install or free shell), Allow all (PIN: everything).
- Why: a free shell on the car (uid 2000) can read files, run pm and reach the GMW root bridge, so per-service switches next to Shell ON protected nothing and confused the owner.
- A refused request is answered with "Permission denied" and the session stays up; only a broken ADB stream cuts it.
- Lowering the level takes effect at once, also for the live session. Raising asks for the PIN and applies to the next connection.
- Ring: orange 45 s code while waiting; green session time left once a PC is connected; full green with an orbiting dot when the limit is Off. Last 5 min: orange text and a +30 min button (PIN when the session is Allow all), capped at 4 h in total.
- Stop asks for confirmation only while a PC is connected. Problem states shown on the ring: Locked (5 wrong codes), Car ADB off, another PC took over.
- Mockup: design/ui/remote/remote-ring-motion.html. The lockout length (60 s) in the mockup is a placeholder; the build uses RemoteGate's real value.

## Remote: levels coded, locked while Remote is on, one button (2026-12-03, supersedes "lowering takes effect at once")
- The three permission levels are in the app (RemoteFilter.Level). While Remote is on the level rows are greyed out and cannot be changed: a change used to cut the live session, and the PC then needed a new code.
- One main button on the Remote card: Start (Remote off), Pair PC (on, no PC yet), Stop (PC connected, asks first). The pair dialog also has Stop Remote, so Remote can still be turned off before a PC pairs.
- Session-limit slider thinned (track 4 dp, thumb 16 dp, row 22 dp) after the owner found it larger than the buttons.

## Log page (2026-12-03, mock design/ui/log/log-C-wide-taglist.html)
- New rail page Log between Files and Remote. Root (GMW) runs `logcat -f` into the app's files dir; the app tails the files. Live view only while the page is open; background recording up to 4 x 50 MB (200 MB), kept running after leaving the page until switched off.
- Saved logs go to files/logs/saved (Files root "Logs"), never onto the Wi-Fi share. Masked is the default (VIN, GPS, Wi-Fi names, IP and MAC replaced); Raw needs a warning screen because car logs carry location, mileage and network names.
- Checked on the car: 26 MB masked save left no IPv4, VIN-shaped word or coordinate pair. Masking catches known shapes only.

## README screenshots from the car (2026-12-03)
- The owner asked for car screenshots on the repo front page, which overrides the earlier rule to keep car captures out of git. Conditions: crop out the car's own top and bottom bars (profile photo, clock), hide the IP address and the QR code on the ADB page, filter the Log page to a tag checked for private data, check every image by eye, keep raw captures out of git. Images live in docs/screenshots/.

## Apps page and Risky actions (2026-12-03, mocks design/ui/apps/apps-B-storage.html, design/ui/risky/)
- New rail pages Apps (after Tasks) and Risky actions (last; replaces the "Locked" placeholder). A click on a Tasks row opens Apps on that package and user.
- Apps: list of every package for users 0 and 11 from root `pm list packages` (all, -s, -d), sizes from `du` of the CE and DE dirs, storage card from StatFs + `du` of /data/media (Manage = sort by size). Detail from `dumpsys package` + `du`; permissions are read-only (the grant/revoke page was removed earlier by the owner).
- Rules (AppAdmin, tested): Force stop of an installed app needs nothing (unchanged owner rule), of a system app a warning + PIN. Clear data and Disable need gear P + confirm + PIN, re-checked after the PIN. System apps cannot be disabled (a disabled launcher or SystemUI could lock the screen). Enable needs nothing. Dev Tool never changes itself.
- Gear comes from the VHAL stream (DriveState): parked only while the stream is live, gear P and under 0.5 m/s. Lost stream = unknown = locked.
- Risky: Restart adbd (`setprop ctl.restart adbd`, then waits up to 12 s for the wireless port 5566) and Reboot (`reboot`, 3 s hold first). Both: gear P + confirm + PIN. Restart adbd while Remote is on only warns that the PC will drop (owner's choice).
- Root reports use a new file name per request (`apps_list_<tag>.txt` etc.) and each script deletes the older ones. Reason: on the emulator the app's `lastModified()` check on a reused name kept failing although root wrote the file within 0.7 s. The FUSE explanation is a guess, not proven; the per-request name fixed it either way.

## Tasks: app data sizes measured on every visit (2026-12-03)
- Bug: leaving Tasks and coming back within ~5 s left "Measuring app data sizes…" for good. The stats loop from the last visit is reused while its heartbeat is fresh, and du ran only when the loop started, so no du report newer than the visit ever came.
- Fix: du left the loop script and is its own request on every Tasks visit (`TaskStats.duCommand`, report `tasks_du_<tag>.txt`, older ones removed), read by name like the Apps reports. If GMW refuses it the page says so; after 30 s without a report it says that instead of "Measuring…".
- Checked on the emulator: second visit 2 s after leaving reused the running loop and still got its sizes.
- Emulator (API 30) has no VHAL, so every gear-P action stayed locked there: those send paths are untested until a car run.

## ex5remote window: Open Terminal, Car viewer, adb port, icon (2026-12-03)
- While adb is attached the window offers Open Terminal (Windows Terminal or cmd running `adb -s <target> shell`), Car viewer (the installed scrcpy in its own window, no audio, 30 fps, 4 Mbit/s, never turns the car screen off; killed when the session ends) and the adb command with a Copy button.
- The local adb port is a per-machine setting (`%APPDATA%\ex5remote\settings.json`, default 17555, 1024-65535, gear menu > Local ADB port). The app test-listens before connecting and names a busy port instead of failing. The CLI keeps `--port`.
- Car viewer works only when the car's RemoteFilter lets scrcpy's socket through (added in PR #1); not yet tried on the car.
- Icon: circular exchange arrows, orange on dark (`design/logo/`), embedded as Windows resource 1 so the exe and the Gio window both show it.
- CLI `pair` from a QR file or the clipboard (`qr.go`, from main) shares the GUI's `decodeQR`/`decodeImage`, so both get the same size caps.

## Apps: copy/export, runtime permission switches, uninstall, clean uninstall (2026-12-04)
- Copy and Export write the same text (package, user, version, full SHA-256 signer, APK path, every permission with granted/denied and fixed/runtime). Export goes to files/export.
- Runtime permissions (dumpsys "runtime permissions:" of the asked user only) get an on/off switch: confirm, PIN, `pm grant|revoke --user U`, then the details are read back and the result is shown as verified or not. No gear P (owner's choice, 2026-12-04). Fixed (install) permissions stay read-only.
- "Uninstall, keep data": `pm uninstall -k --user U`, removes the app from that user only. Verified from the package list. Needs gear P and PIN.
- "Clean uninstall": removes the app from users 0 and 11 with its data and its folders in Android/data and Android/obb, then the list is read again. Needs gear P, a 3-second hold and PIN. System apps are refused for both uninstall kinds.
- Files: an APK whose signer differs from the installed app now offers "Clean uninstall, then install" as one chain: hold, PIN, gear P; the install starts only after the list no longer shows the package.
- Parser: dumpsys permissions are read per user section (the car nests runtime permissions under each user). Verified on the car dump of com.catfish.battery.
- Not verified yet: the send paths for uninstall, clean uninstall and grant/revoke (gear-gated, and the emulator has no gear signal); the Files chain on a real different-key APK.

## Redesign v4: less dense pages (2026-12-04)

- Owner: pages too dense, not user friendly. Redesign every page per design/ui/v4/BRIEF.md; UI text in English.
- Decisions taken on the owner's behalf ("follow your recommendation"):
  1. Tasks: select a row first, then Stop (2 taps). System apps keep the warning and PIN.
  2. Apps: one row per app; the User 0 / User 11 switch lives in the detail view.
  3. Signals: tapping a row opens its detail; pinning moves to a star button.
  4. Risky confirm buttons (reboot, clear data, uninstall) are red; other confirms stay blue.
  5. System: product and Android info show only on About.
  6. ADB "Recent activity" shows the existing history lines, limited to 5. No storage change.
- Safety rules unchanged: gear P, PIN, 3 s hold. Only their wording and placement change.
- Sample IPs in mocks use 192.0.2.x (repo leak rule).
- Apps and Tasks as built (answers to the open questions in design/ui/v4/apps.md and tasks.md):
  - Apps: storage = two header buttons (Internal %, USB drive %) opening the storage breakdown and the existing USB drive
    dialog; detail split into Overview (4 facts, switchable permissions, Force stop, Move to USB / internal) and Manage
    app (Clear data, Disable/Enable, Uninstall, Clean uninstall with the 3 s hold). Fixed permissions and the
    All / Granted / Denied filter sit under the "Fixed at install" fold. The storage legend keeps its data colours.
  - Risky confirm buttons are red: clear data, disable, uninstall, clean uninstall, plus stopping a system app (the
    tasks-dlg-stop mock draws it red). Permission grant/revoke confirms are blue.
  - The list's A-Z order now follows the app label (it followed the package name); search matches the label too.
  - System apps: Disable, Uninstall and Clean uninstall rows show dimmed with the reason instead of a refusal after a tap.
  - Tasks: Status column dropped; heat is a soft pill in 3 steps (5 / 20 / 50 % of the old full-scale values).
  - Rail: grouped Connect / Look / Manage / About with the same page ids; items 48 dp so 10 items and 3 captions fit the
    car's 668 dp window; the static "v0.1" footer line was dropped (the real version is on About).
- Signals and Log as built (owner answers to design/ui/v4/signals.md and log.md, plus choices made while coding):
  - Signals: row tap opens the detail dialog (all technical fields, Close + Pin to top / Unpin as the blue button); pinning
    is a 48 dp star at the row start. Table = name + value + updated; a Columns dialog adds Prop ID / Hex / Type / Area /
    Access / Mode back, at most 3 at a time (more would squeeze the name column below ~250 dp at 1280 dp), saved in prefs.
  - Signals labels: `SignalText.label` drops a group prefix (PERF, ENV, INFO, HVAC, CARINFO; for ADAPT the module prefix),
    sentence case, acronyms kept ("ABS active"). No static name map, so GEAR_SELECTION reads "Gear selection", not the
    mock's "Gear lever". Rows without a name show a muted "Vendor property" (APVP: "Unknown signal") with the hex id as
    the grey second line; APVP rows keep their module as the second line (their names are not snake case).
  - Signals: changed rows = neutral raised row + "was X" under the value (cut at 24 characters; "new since the snapshot"
    when the key was not in it). The 5 s accent on a fresh value and the change flash stay (motion, per signals.md).
    Live only, no Pause. Export CSV is the only blue button; in ADAPT it becomes a plain disabled "No CSV".
  - Signals: export results ride at the end of the header sentence with the file name only; the full path goes to the
    ADB activity history ("Signals CSV saved: ..."). Errors are one sentence + Retry in the card (APVP table missing,
    ADAPT refused); "VHAL not reachable" has no action because the stream reconnects by itself.
  - Signals: the "Changed N" count without a snapshot counts rows that changed at least once since first seen (the same
    rows the filter shows).
  - Log: one Filter button opens the levels + tags dialog; its text is `Logcat.filterSummary` ("Debug to Error · all tags",
    "Error only · adbd", "2 tags"). Header actions Pause/Resume, Clear view (view only), Save... (blue). Lines show the
    time once per second in a gutter (seconds only, ms in the expanded line), level badge (E red, W amber), tag, 15 sp
    message; tap expands in place with PID and the exact time. Error lines lightly red-tinted.
  - Log line rows are 34 dp, not 48 dp: they are text to read, the tap only expands; 48 dp lines would show about 8 lines
    on the car's 668 dp window. Every button and dialog row on the page is 48 dp.
  - Log: recording strip = one slim card (switch, title, one-line hint, size on the right; the thin bar only while on);
    its confirm is unchanged. Save dialog = radio tiles per the mock; masking and the raw warning unchanged.
- Files and Remote as built (owner answers to design/ui/v4/files.md and remote.md, plus choices made while coding):
  - Files: Wi-Fi sharing keeps today's fixed reach (download car storage + USB, upload only into Received, saved logs
    never shared); no read/write level. The card shows address, download/upload counts and Show QR / Stop sharing; the
    event lines stay in the ADB history. Start opens the QR dialog right away, as the old card showed the QR.
  - Files: the app name on the selected-file bar and the install confirm comes from the archive
    (getPackageArchiveInfo + loadLabel with sourceDir set to the file, off the UI thread for the bar); the package name
    when the APK has no label. The install confirm keeps the package name and the full SHA-256 signer (two lines of
    16 bytes) always open, plus a signer check line.
  - Files: "Copy to Logs" stays: Logs is the app's saved-logs folder, a real writable target. Copy targets are one row of
    buttons (USB in the USB green).
  - Files: without all-files access, Car storage and USB show one empty state (Grant access, blue; Open Android settings
    as a ghost link kept as the fallback); Received and Logs still browse. Start sharing is dimmed. The appops confirm
    is the v4 ADB confirm with the command under Details.
  - Files: a different signer turns the install confirm red with a 3 s hold "Uninstall and install" (then the PIN), the
    old clean-uninstall chain unchanged. Results (Copied, Deleted, errors) ride the header sentence for 5 s (8 s for
    errors), then the state sentence returns.
  - Files icons are drawn in code (IconView: file, folder, APK, drive, USB, inbox, log, Wi-Fi, lock): no image assets.
  - Remote: while waiting for a PC, a plain "Turn off" (no PIN, one red confirm: no PC to drop) sits next to
    "Pair a new PC"; connected = red "Stop Remote" with its confirm. Car ADB off shows "Open ADB page" + Turn off.
  - Remote: the waiting ring and dot are neutral white, not amber; Car ID and the connection steps are behind Details.
  - Remote: the session limit is a -/+ stepper over the slider's seven steps (RemoteLimit.step / canStep), saved at once.
    The level selector and the stepper are dimmed with a lock line while Remote is on (both only apply at the next Start).
  - Remote: the ring is square inside the height left in the card (250 dp at most) and the code text scales with it, so
    Details, the +30 min line and the connected stats fit the car's 668 dp window together.
- Risky actions and About as built (owner answers to design/ui/v4/risky.md and about.md, plus choices made while coding):
  - Risky: two action rows (Restart, tag P · PIN; Hold to reboot, tag 3 s · P · PIN); the gates are today's code
    unchanged (AppAdmin.check for P before the confirm and again before sending, the PIN between, the 3 s hold on the
    reboot button that only starts in P). Not parked: both buttons read "Needs gear P" at half opacity but stay
    tappable, so a tap says why. The reboot button fills left to right during the hold (cue only, the timer decides).
  - Risky confirm = one dialog for both actions (riskyConfirm): step strip (Gear P → [Hold 3 s →] Confirm → PIN),
    bullets with live state (Remote session, stay-on), "Why the extra steps?" note, red Continue tagged "PIN next"
    ("New PIN next" before the first PIN, no tag in no-PIN mode). The Remote bullet of Restart adbd shows only while
    Remote is on.
  - PIN keypad names the action only for the two risky callers (requirePinFor: "Enter PIN to restart adbd" /
    "Enter PIN to reboot", red "Restart now" / "Reboot now", strip at its last step, keys 60 dp so it fits 668 dp).
    requirePin keeps "Enter PIN to continue" for every other caller; first-PIN creation and no-PIN mode unchanged.
  - Risky Recent: RiskyText.recent merges a result line with its older "sent" line (no History format change); rows show
    HH:mm only because History stamps have no date (mock: "Today" / "Yesterday"). A reboot shows "Sent": the app ends
    with the car, so "screen went dark" cannot be observed. Result text also shows under the row that was pressed.
  - Risky: ports and uptime under Details; the Files / Apps / ADB pointer is plain text (not links); the verifier switch
    stays on the ADB page.
  - About: identity column on the page background, This car card (9 facts: Model, Android, Product, Hardware, Active slot,
    This app runs as, Root helper, SELinux, Wireless ADB) in words via AboutInfo.slotWords / word / adbWords; raw values
    stay in the debug text. Product code stays visible. Debug info folded; Show opens it in place and This car folds to one
    tappable line. Copy is the one blue button; Copy/Save results ride the card line for 8 s; Save shows the file name and
    puts the full path in the ADB history.
  - Ko-fi: neutral button with a drawn cup icon (Ko-fi light blue dropped); the dialog keeps the real QR and "Open in
    browser" (system browser; the app sends nothing). Licenses: plain rows, selected = raised + blue edge, fade at the
    bottom of the text, Close not blue. QR codes are real (GitHub link, ko-fi.com/catfishfarm).

## Keep car awake through Parking Comfort (2026-12-05, mock design/ui/v4/adb-keepawake.html)

- Mechanism: while Wireless ADB is on, the app keeps the car on with the car's own Parking Comfort timer (VHAL
  0x2140705c, area 0, int: 0 off, 2 = 30 min, 4 = 1 h, 6 = 2 h, 8 = 3 h, 10 = 4 h, 12 = 5 h, 17 = always on; measured
  2026-12-05). No wake locks or a fake activity: the car itself decides, and goes to sleep when the written time ends.
- Write path: a normal app cannot write this vendor property. The app ships a small main class, PcmTool, and runs it as
  root through GMW: `CLASSPATH=<app apk>:/system/framework/android.car.jar app_process /system/bin com.ex5.devtool.PcmTool
  set|restore|get ... > <files>/pcm.txt 2>&1; chmod 666 <files>/pcm.txt` (KeepAwake.command). PcmTool talks to
  car_service directly (ServiceManager "car_service" -> ICar.getCarService("property") -> ICarProperty get/setProperty,
  all by reflection) because Car.createCar needs bindService, which app_process cannot do. Every write is guarded:
  only if the current value is the expected one, and (except putting the original back) only in gear P. Writes use
  GmwClient.send (never re-sent); a missing result is settled by one read-only `get`.
  ReadOnlyPolicyTest allow-lists exactly this one setProperty line in PcmTool.java and this one command template.
- No limit = write 5 h, then top up 10 min before the written time ends. It is not known whether writing the same
  value again restarts the car's timer, so each top-up writes the other of 5 h / 4 h (12, 10, 12, ...). One
  AlarmManager one-shot (KeepAwakeReceiver) per top-up, no polling timer. Fixed durations are written once.
- Never write 17 (always on): if the app dies, the car still sleeps when the last 5 h ends. PcmTool refuses 17 and every
  value outside {0,2,4,6,8,10,12} for `set`. The only exception: `restore` may put back exactly the saved original,
  which can be the car's own 17.
- Owner answers: the switch remembers its state across ADB on/off; battery threshold 25 % (signal 0x2160730e, the one
  Custom Profiles uses; unknown never blocks). Ends and puts the original back when ADB turns off (switch, auto-off,
  found off), the switch is turned off, the car leaves P, or the battery is known below 25 %. Turning on needs P
  (tag "On: P", no PIN); turning off never needs P. The original is saved before the first write, so after a crash or
  reboot with ADB off the app (paint) or the boot check puts it back.
- Not verified on the car yet: the full app flow (only the root write itself was proven from a shell), and whether a
  same-value write restarts the timer.
