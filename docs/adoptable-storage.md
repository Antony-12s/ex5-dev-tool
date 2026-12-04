# More app space on the EX5: USB adoptable storage

`/data` (the `userdata` partition) is 16 GiB and cannot grow in place (see `partitions.md`). Android's adoptable
storage turns a USB drive into encrypted internal storage that apps can be moved to. The car ships with it disabled;
it can be forced on.

Tested on the car on 2026-12-04 (Android 11, `antora1000_e245_plus`, root adb shell) with a 32 GB SanDisk 3.2 Gen1.

## What we found

- `sm has-adoptable` = `false` out of the box. `fstab.se1000` lists both USB ports and the SD slot as
  `voldmanaged=usb:auto` / `sdcard1:auto` (portable only).
- `sm set-force-adoptable true` works on this build and is persistent (survives reboot).
- Setting it makes vold re-scan storage: `emulated;0` and `emulated;11` went unmounted/ejecting for about 10 s, then
  came back by themselves. Foreground apps may stutter during that window.
- `sm partition disk:8,128 private` formatted the drive as private storage (27.6 GiB usable, mounted at
  `/mnt/expand/<uuid>`, dm-crypt).
- `pm move-package com.vivaldi.browser <uuid>` returned `Success`; the APK moved to `/mnt/expand/<uuid>/app/...` and the
  app launched from there for user 11 with no crash in logcat.
- Not yet tested: a reboot with the drive in place, moving apps with a manifest that forbids external install,
  and pulling the drive while an app runs.

## Procedure (root adb shell)

```sh
sm set-force-adoptable true          # persistent; storage re-mounts for ~10 s
sm list-disks adoptable              # e.g. disk:8,128
sm partition disk:8,128 private      # WIPES the USB drive
sm list-volumes                      # private:8,130 mounted <uuid>
pm move-package <package> <uuid>     # move one app; Success = done
pm path <package>                    # should start with /mnt/expand/<uuid>/
```

## Risks

- Formatting wipes the drive, and the drive is encrypted with a key held by this car: it cannot be read elsewhere
  until reformatted.
- Apps moved to the drive do not start while it is missing; losing the drive loses their APKs.
- A slow drive makes moved apps slow. Prefer a USB 3 drive.
- Do not move system apps, root services (Custom Profiles `svc`, `profilesu`) or Dev Tool itself: if the drive is
  missing at boot they are the tools needed to recover.

## Undo

```sh
pm move-package <package> internal   # for each moved app
sm forget <uuid>                     # drop the drive's key
sm partition disk:8,128 public       # optional: back to a FAT drive
sm set-force-adoptable false
```
