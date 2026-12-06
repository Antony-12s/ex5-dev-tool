# EX5 Dev Tool

A developer toolbox that runs **on the head unit** of a Geely EX5 (Android 11, product `e245`). It turns wireless ADB on and off,
shows live system data, lists and stops running apps, explores the car's signal streams, browses files, records logcat and offers a
PIN-protected remote channel to a PC.

> Unofficial. Not affiliated with Geely or ECARX. Built and tested only on an EX5 head unit; use it at your own risk. See [Disclaimer](#disclaimer).
> Turning wireless ADB on lets anyone on the same Wi-Fi reach the head unit, so the app asks for a PIN, switches ADB off on a timer
> and shows a clear indicator while it is on.

**Status:** every page below is built and runs on the car. The Remote tunnel from a PC is still being tested end to end.

## Screenshots

All screenshots are taken on the car. The car's own status bars are cropped out, and the IP address and QR code on the ADB page are
hidden.

### ADB: wireless ADB on and off, auto-off timer, event log

![ADB page](docs/screenshots/adb.png)

### System: CPU, GPU, RAM, storage and network of the head unit

![System page](docs/screenshots/system.png)

### Tasks: running apps with CPU, memory and storage, sortable, with Force stop

![Tasks page](docs/screenshots/tasks.png)

### Signals: the car's VHAL and APVP signals, search, snapshot diff, CSV export

![Signals page](docs/screenshots/signals.png)

### Files: car storage and USB, Wi-Fi share, APK install

![Files page](docs/screenshots/files.png)

### Log: live logcat, background recording, filters, masked save

![Log page](docs/screenshots/log.png)

### Remote: a PC reaches the car's ADB through an encrypted tunnel

![Remote page](docs/screenshots/remote.png)

## What it does

| Page | What you get |
| --- | --- |
| **ADB** | On/off switch with the real effect verified, optional PIN, exact-alarm auto-off, "stay on after reboot", an opt-in watchdog, the install-verifier switch, a QR for the connect address and an event log. |
| **System** | CPU total and per core, GPU load and clock, RAM, storage and network graphs. Sampled only while the page is open. |
| **Tasks** | Windows-style table of running apps for every user with CPU, memory and storage, heat shading, a Force stop button per row (system apps ask for a warning and the PIN). Rows keep their place while the numbers update; a click on Name, CPU, Memory or Storage sorts once. |
| **Apps** | Every installed package for users 0 and 11 with a storage bar on top (Manage sorts by size), search, and User/System/Disabled filters. The detail shows version, install and update dates, data and cache size, signer and the permission list (read-only), with Force stop, Clear data, Disable and Enable. Clear data and Disable need gear P and the PIN; system apps cannot be disabled. A click on a Tasks row opens its app here. |
| **Signals** | VHAL (gRPC `:40004`) and APVP (gRPC `:40005`) values with names, search, pin, snapshot diff, an experimental ADAPT source and a 22-column CSV export. Read-only. Position signals are never subscribed, and string values such as the VIN show only as `[string]`. |
| **Files** | Browse car storage and USB drives, a PIN-gated Wi-Fi share with a fresh token and an inbox-only upload folder, and APK install that shows the package name and signer first. |
| **Log** | Live logcat while the page is open, optional background recording (up to 200 MB, oldest part dropped), level chips, a tag list, search, Pause and Clear. Save writes a masked copy (VIN, GPS position, Wi-Fi names, IP and MAC addresses replaced) or a raw copy after a warning. |
| **Remote** | A tunnel ([tailcat](https://github.com/tailscale/tailcat), no account) to a PC client. A 6-digit code on the car screen, valid for 45 seconds and used once, opens a session. Three permission levels: Test connection, Read only and Allow all. A session time limit, a +30 min extension and a Stop that asks first. |
| **Risky actions** | Restart adbd and Reboot head unit. Both need gear P from the VHAL stream (unknown gear counts as not parked), a confirm and the PIN; Reboot also needs a 3-second hold. The last four risky actions are listed. |

## How it works

- **Root bridge.** The app talks to the head unit's own root helper on `127.0.0.1:57577` (called GMW) to run a few fixed, size-limited
  commands: ADB on/off, the stats scripts behind System, Tasks, Apps and Log, force-stop, clear data, disable/enable, adbd restart, reboot
  and install. Every command is built by tested code;
  none is typed by the user.
- **Car values come from streams.** Signals are read from the VHAL and APVP event streams. The app never writes a car property: a test
  fails the build if car-property setter calls appear in the source.
- **Live only.** A value the car marks unavailable shows as unavailable. Nothing is kept as if it were live, and the live stats and log-view scripts stop a few seconds after their page closes (background log recording is the one thing
  that keeps running, and only when you switch it on).
- **Remote permissions.** A refused request is answered with "Permission denied" and the session stays up. The level is fixed while
  Remote is on, so a change can never cut a live session.

## Build and test

There is no Gradle: `build.sh` uses the Android SDK tools directly.

Needs: Git Bash on Windows, JDK 17, an Android SDK with `platforms/android-33` and `build-tools/37.0.0` (set `ANDROID_SDK` to its folder in
Git Bash style, for example `/c/Users/<you>/tools/android-sdk`; the default is `$HOME/tools/android-sdk`), and the tailcat binary.

```sh
bash build.sh        # JVM tests first, then out/devtool-debug.apk
```

The tailcat binary (about 65 MB) is not committed. Build it from tailscale/tailcat v0.8.0 for `android/arm64`
(`GOOS=android GOARCH=arm64 CGO_ENABLED=0`) and put it at `app/src/main/jniLibs/arm64-v8a/libtailcat.so` before building.

`tools/mock_gmw.py` is a fake root helper for testing on the Android emulator (it refuses anything that is not an emulator).

## Repository layout

| Path | What is in it |
| --- | --- |
| `app/` | The Android app (plain Java, UI built in code). Logic that does not need Android is in its own classes with plain-`main` tests. |
| `test/` | JVM tests, run by `build.sh`. |
| `remote/pc/` | `ex5remote`, the Go client for the Remote tunnel. |
| `tools/` | The emulator mock of the root helper. |
| `design/ui/` | HTML mockups for every page. |
| `docs/screenshots/` | The screenshots above. |
| `PLAN.md`, `DECISIONS.md` | What was checked on the car, and why things are the way they are. |

## Disclaimer

This is an unofficial, independent project. It is not made, endorsed or supported by Geely, ECARX, Zeekr, Flyme or any other
company. All names and trademarks belong to their owners.

**You use this software entirely at your own risk.** It is built for developers and works with root access on the head unit.
It can change settings in the car, restart or switch off ADB, reboot the head unit, move or stop apps, and (with Keep car awake)
write the car's Parking Comfort timer. Things that can go wrong include, among others:

- apps or the head unit stop working, or need a factory reset or a workshop visit;
- loss of data, loss of settings, or a head unit that does not start again;
- the 12 V battery runs flat because the car was kept awake;
- someone on the same network reaches the car while wireless ADB is on;
- changes to the car may void the warranty or break your local rules or insurance terms.

It was built and tested on one EX5 only. Other models, regions and firmware versions may behave differently. Never use it while
driving, and do not use it on a car you do not own or have no permission to change.

The software is provided "as is", without warranty of any kind. To the extent allowed by law, the authors and contributors are not
liable for any damage, loss or claim that comes from using it or from the information in this repository. This is in addition to
sections 15 and 16 of the GPL-3.0 licence that covers the code (see the [LICENSE](LICENSE) file). Nothing here is professional,
legal or safety advice.

## Privacy

Screenshots of the car screen can show the VIN, location and Wi-Fi names. The ones in this repository were cropped and checked by hand
before they were added; keep any new capture out of git until it has been checked the same way.

## License

EX5 Dev Tool is licensed under the GNU General Public License v3.0 (`LICENSE`).
Bundled third-party code keeps its own license; the texts ship in the APK as `app/assets/license-*.txt`:

- tailcat v0.8.0 (Tailscale), BSD-3-Clause, used for the Remote tunnel.
- ZXing core 3.5.3, Apache-2.0 (with its NOTICE), used for QR codes.

Ideas were taken from Geely Custom Profiles and EVCC; no code was copied from them.
