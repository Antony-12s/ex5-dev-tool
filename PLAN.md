# EX5 Dev Tool — Plan

Android app installed on the Geely EX5 head unit (user 11) for development: turn wireless ADB on/off, view car and system status, watch VHAL/APVP live, logcat, manage apps, and export dumps as CSV in the format EVCC uses.

## Data checked on the real car (2026-11-25, read-only)

- Car: `192.0.2.112:5566` (test address, real LAN address removed), `ro.build.product=antora1000_e245_plus` (e245 = EX5), firmware
  `userdebug 11 24.07.01.254430.264133`, current user = 11
- `adb shell` is root now (uid 0, `u:r:su:s0`). **After a reboot it may go back to uid 2000**, so check `id -u` every time.
- ADB: `adb_enabled=1`, `service.adb.tcp.port=5566`, `persist.adb.tcp.port=5555`
- GMW `127.0.0.1:57577`: **confirmed**. It accepts raw command text (<=1000 bytes), replies `ACK1`, and runs as root
  (`id` → uid 0, context netd). Output must go to a file, because ACK only means the command was accepted, not that it ran.
- Screen: 2560x1600, density 160, CPU `arm64-v8a`
- CP sets `adb_toggle_service_enabled=true` (USB ADB only, does not clash with wireless ADB)
- EVCC `com.kooo.evcc` 3.5.10 (code 355) is installed and has CAR_POWERTRAIN, CAR_ENERGY, WRITE_SECURE_SETTINGS,
  READ_LOGS, INTERACT_ACROSS_USERS, PACKAGE_USAGE_STATS and more
- Related apps on the car: Custom Profiles (`com.yahooeu2k.ex5.profilesu`), Catfish Battery/HUD, `ru.wingie.geelydiag`

## Learned from Custom Profiles (private repo, no LICENSE → ideas only, do not copy code)

- Turn wireless ADB on through the GMW root bridge (works even when adb is off):
  `settings put global adb_enabled 1 && setprop service.adb.tcp.port 5566 && setprop ctl.restart adbd`
  Off: `setprop service.adb.tcp.port -1 && setprop ctl.restart adbd`
- Status check = TCP connect to `127.0.0.1:5566` only (600 ms timeout), no polling
- Loopback ADB client (`127.0.0.1:5566`) + temporary root, then drop root and confirm the new UID
- USB ADB / flash-drive switch through VHAL prop `557872680` (0=ADB, 1=flash drive)
- Hotspot firewall lets child devices reach the internet through the T-box (`eth0.11`)
- Root service checks UID + HMAC and shuts itself down after 1 minute idle

## Learned from EVCC (closed source → ideas only)

EVCC is a large all-in-one app. Its dev part is a debug console: ADB execute (persistent session),
RootService execute, logcat capture, VHAL read/write over gRPC, APVP signals, property binding, automation,
and a 22-column CSV export. It also has non-dev features (dashcast, wallpaper/script store, engine sound, and more).

Observation (not yet proven): it has "Allow Remote Shell / Developer remote assistance",
`SystemDiagnosticUploadService`, `CloudProbeActivity`, `MiningService`. Our Dev Tool **does not go online at all, except when the user turns on Tailcat**.

EVCC has Tailcat ("remote channel"): it downloads its runtime itself, uses a client-key allowlist, channels expire,
and it warns that anyone with the link gets root on the car.

How Dev Tool differs: small, focused on dev work, offline by default (only goes online through Tailcat the user turns on),
read-only by default, open source.

## Features

### Phase 1 — ADB Center (core)
- Status card: adb on/off, TCP port, persist port, IP on every interface (wlan/hotspot), shell uid (root or not)
- Wireless ADB on/off button (main path GMW, backup path loopback adb)
- Choose port 5555/5566 + "Keep ADB on after reboot?" switch (`persist.adb.tcp.port`)
- QR + large `ip:port` text so a PC or phone can connect
- Auto-off: timer (15/30/60 min) and/or when leaving gear P
- PIN before turning ADB on
- Quick tile / status bar icon: green = on, red = off

### Phase 2 — Live Status (read-only)
- Car: gear (VHAL gRPC `:40004` stream, no polling), SOC, speed, charging state
- System: firmware, build product, uptime, CPU/RAM/storage, temperature
- Network: Wi-Fi/hotspot, default route through the T-box or Wi-Fi, ping test

### Phase 3 — Signal Explorer (EVCC style)
- All VHAL properties (`get-carpropertyconfig` + values), search/filter by name, hex id, group
- APVP signals from gRPC `:40005` `listenerSignalStream` (decode zigzag/float/struct)
- Pin signals of interest as a live dashboard + short history graph
- Diff mode: snapshot before/after pressing a button in the car → shows which property changed (find the prop id)
- CSV export in the EVCC 22-column format (VHAL + APVP) to USB/storage, with a warning that it contains VIN/GPS

### Phase 4 — Dev Toolbox
- Logcat viewer: filter by tag/package/level, pause/resume, export
- Shell console (command history, through loopback adb)
- App manager (user 11): version/permissions, force stop, clear data, disable/enable, install APK from USB
- Quick toggles: show touches, layout bounds, animation scale, density

### Phase 5 — Risky features (confirm every time + gear P only)
- USB ADB ↔ flash drive switch
- Reboot HU / restart adbd
- VHAL write one property at a time (locked behind an advanced menu)
- Hotspot + firewall so child devices can reach the internet

### Phase 6 — Remote ADB through Tailcat (off by default)
- Tailcat = Tailscale's open-source tool (`github.com/tailscale/tailcat`, BSD-3-Clause): WireGuard tunnel
  + NAT traversal + DERP relay, no Tailscale account needed
- Expose only the adb port: `tailcat serve 5566:127.0.0.1:5566` on the car side, `tailcat forward <addr> 5566` on the PC, then
  `adb connect 127.0.0.1:5566`
- Enforce a client-key allowlist (`tailcat genkey --client`). No unauthenticated mode.
- Turns off by itself when the timer ends / when leaving gear P / when ADB turns off. A red warning bar shows the whole time it is on.
- Show the Tailcat address as a QR + copy button, plus a reset identity button (the old address stops working at once)
- Bundle the binary in the APK (pinned version + sha256 check) instead of downloading it at use time, include LICENSE/NOTICE for BSD-3
  - v0.8.0 `android_arm64`: tar.gz 7.3 MB, binary 20.2 MB (ELF aarch64, linker64), tar sha256
    `b89eaad9…bbf1` matches checksums.txt → APK grows by about 7–8 MB
  - Run through GMW as root, or as the app's own uid (needs testing to see which is enough)

## Architecture

- Pure Java, no-Gradle build (aapt2 → javac → d8 → apksigner), same as EX5 Installer
- `Adb.java` from EX5 Installer (our own) is used as the loopback client
- `GmwBridge` written from scratch (sends raw command text to `127.0.0.1:57577`, waits for `ACK1`, reads results from a file)
- VHAL/APVP gRPC client written ourselves using `java.net` + HTTP/2 h2c (based on `VhalParkGuard` / `ApvpBatteryStream` from Catfish)
- Install `--user 11`. UI language: English only (Thai strings were removed so the repo stays English-only).
- Tests: JVM unit tests for parsers/decoders, plus live tests against the car through adb forward

## Security

- Read-only by default; every write needs confirmation + the gear P gate
- Wireless ADB = anyone on the same Wi-Fi can reach the head unit → PIN + auto-off + a warning shown the whole time it is on
- No network traffic out of the car, except Tailcat when the user turns it on (anyone with the address + an allowed key = adb root on the car from anywhere)
- No unauthenticated HTTP server
- Turning ADB off / restarting adbd can cut off Custom Profiles work that uses loopback adb → check the connection and warn before turning off
- Dumps/CSV contain personal data (VIN, GPS) → warn before export

## Work order

1. ~~Check GMW `:57577`~~ done
2. Phase 1 + test on the car
3. Phase 2 → 3 → 4 → 5 → 6 (Tailcat)
