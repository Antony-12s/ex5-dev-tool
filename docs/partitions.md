# EX5 head unit partitions

Read from the car (`antora1000_e245_plus`, Android 11, active slot `_a`) over adb on 2026-12-04, read-only.
Total: **75** = 64 physical partitions (`/dev/block/by-name`, disks sda/sdc/sdd/sdf) + 11 logical partitions inside `super`.
Disks sdb, sde, sdg and sdh have no named partitions.

How Used/Free was measured (column *Source*):

- `df`: mounted filesystem, live `df -k`.
- `ext4 sb`: unmounted ext4, block counts from the superblock.
- `lpdump`: space allocated to logical partitions inside `super`.
- `tail`: raw firmware blob, offset of the last non-zero byte. The rest is zero padding, not usable space.

Descriptions marked *(inferred)* come from the partition name only.

## Inside super (sda7, 21 GiB)

| # | Partition | Size | Used | Free | Use | Source | What it holds |
|---|---|---:|---:|---:|---:|---|---|
| 1 | `system_a` | 6.00 GiB | 5.56 GiB | 263.7 MiB | 93% | df | Android system image (/), 96% full, read-only. |
| 2 | `vendor_a` | 1.77 GiB | 1.73 GiB | 5.5 MiB | 98% | ext4 sb | Vendor (hardware HAL) image. A writable overlay sits on top. |
| 3 | `product_a` | 158.2 MiB | 155.1 MiB | 480 KiB | 98% | ext4 sb | Product image (overlay on top). |
| 4 | `system_ext_a` | 342.8 MiB | 336.2 MiB | 1.0 MiB | 98% | ext4 sb | system_ext image (3 pieces, overlay on top). |
| 5 | `scratch` | 2.33 GiB | 234.4 MiB | 2.10 GiB | 10% | df | Writable space that holds the overlays for vendor/product/system_ext/odm (f2fs). |
| 6 | `system_b` | 6.00 GiB | 5.37 GiB | 543.4 MiB | 90% | ext4 sb | Spare system image for slot b. |
| 7 | `vendor_b` | 1.68 GiB | 1.65 GiB | 5.1 MiB | 98% | ext4 sb | Spare vendor image. |
| 8 | `product_b` | 158.2 MiB | 155.1 MiB | 480 KiB | 98% | ext4 sb | Spare product image. |
| 9 | `system_ext_b` | 359.2 MiB | 352.4 MiB | 1.1 MiB | 98% | ext4 sb | Spare system_ext image. |
| 10 | `odm_b` | 900 KiB | 804 KiB | 4 KiB | 89% | ext4 sb | Spare ODM image. |
| 11 | `odm_a` | 900 KiB | 804 KiB | 4 KiB | 89% | ext4 sb | ODM image (tiny, overlay on top). |

## sda (24 partitions, by start sector)

| # | Partition | Size | Used | Free | Use | Source | What it holds |
|---|---|---:|---:|---:|---:|---|---|
| 1 | `misc` | 1.0 MiB | 516 KiB | 508 KiB | 50% | tail | Boot/recovery message block (A/B slot and recovery commands). Mostly empty. |
| 2 | `boot_a` | 128.0 MiB | 100.0 MiB | 28.0 MiB | 78% | tail | Android kernel + ramdisk (header ANDROID!). Slot a is the running one. |
| 3 | `boot_b` | 128.0 MiB | 100.0 MiB | 28.0 MiB | 78% | tail | Same, spare copy for slot b. |
| 4 | `dtb_a` | 1.0 MiB | 193 KiB | 831 KiB | 19% | tail | Device tree: hardware description for the Android side. |
| 5 | `dtb_b` | 1.0 MiB | 193 KiB | 831 KiB | 19% | tail | Spare copy for slot b. |
| 6 | `metadata` | 16.0 MiB | 104 KiB | 11.4 MiB | 1% | df | Android metadata, mounted at /metadata (OTA state, bootstat, password slots). |
| 7 | `super` | 21.00 GiB | 18.77 GiB | 2.23 GiB | 89% | lpdump | Container for the 11 logical partitions below (system, vendor, product, system_ext, odm, scratch). |
| 8 | `vbmeta_a` | 1.0 MiB | 5 KiB | 1019 KiB | 0% | tail | Verified-boot (AVB) hashes and signatures for slot a. |
| 9 | `vbmeta_b` | 1.0 MiB | 5 KiB | 1019 KiB | 0% | tail | Same for slot b. |
| 10 | `kdump` | 1.00 GiB | 12 KiB | 975.9 MiB | 0% | df | Kernel crash-dump area, mounted at /data/vendor/kdump. Empty. |
| 11 | `lcfg_a` | 16.0 MiB | 76 KiB | 11.4 MiB | 0% | df | Local config, mounted at /lcfg (AP_LocalConfig.properties). |
| 12 | `lcfg_b` | 16.0 MiB | 4.6 MiB | 11.4 MiB | 29% | ext4 sb | Spare copy for slot b (ext4, not mounted). |
| 13 | `pki` | 1.0 MiB | 22 KiB | 1002 KiB | 2% | tail | Certificates (X.509 DER data). |
| 14 | `ivres` | 10.00 GiB | 4.48 GiB | 5.30 GiB | 45% | df | In-vehicle resources: TTS voices, voice-recognition data, mmkv, OTA, VR logs. |
| 15 | `private_gkui` | 100.0 MiB | 1.7 MiB | 91.2 MiB | 2% | df | Around-view camera calibration (AroundViewCalib, geely_avm) and map activation. |
| 16 | `ota_download` | 15.00 GiB | 4.7 MiB | 14.70 GiB | 0% | df | OTA download area (.vbf update file, verify, recovery_log). |
| 17 | `ota_master` | 8.00 GiB | 519.9 MiB | 7.30 GiB | 6% | df | OTA master data (assigndata, datafile, log, metadata). |
| 18 | `bigdata` | 2.00 GiB | 565.1 MiB | 1.35 GiB | 28% | df | Diagnostic big-data logs (diagnose_lib). |
| 19 | `diag_app` | 1.00 GiB | 38.6 MiB | 937.3 MiB | 4% | df | Diagnostics app data (app_log, crash logs, caches, kernellog). |
| 20 | `maps` | 40.00 GiB | 16.00 GiB | 23.12 GiB | 40% | df | Navigation map data (neusoft folder). |
| 21 | `persist` | 32.0 MiB | 180 KiB | 26.8 MiB | 1% | df | Persistent factory/security data (mcRegistry, p12, sec_comp, vehicle_hal). |
| 22 | `reserved_a` | 100.0 MiB | 0 B | 100.0 MiB | 0% | tail | Empty reserved space (all zeros). |
| 23 | `reserved_b` | 100.0 MiB | 0 B | 100.0 MiB | 0% | tail | Empty reserved space (all zeros). |
| 24 | `userdata` | 16.36 GiB | 8.03 GiB | 8.33 GiB | 49% | df | /data: apps, settings, user media and obb (f2fs). |

## sdc (19 partitions, by start sector)

| # | Partition | Size | Used | Free | Use | Source | What it holds |
|---|---|---:|---:|---:|---:|---|---|
| 1 | `env` | 1.0 MiB | 0 B | 1.0 MiB | 0% | tail | Bootloader environment. Empty. |
| 2 | `bl22_a` | 1.0 MiB | 181 KiB | 843 KiB | 18% | tail | Boot stage BL2-2 with Trusted Boot certificate. |
| 3 | `bl22_b` | 1.0 MiB | 181 KiB | 843 KiB | 18% | tail | Same, slot b. |
| 4 | `bl31_a` | 1.0 MiB | 69 KiB | 955 KiB | 7% | tail | Boot stage BL31 (secure monitor firmware). |
| 5 | `bl31_b` | 1.0 MiB | 69 KiB | 955 KiB | 7% | tail | Same, slot b. |
| 6 | `bl32_a` | 128.0 MiB | 773 KiB | 127.2 MiB | 1% | tail | Boot stage BL32 (secure OS / TEE). |
| 7 | `bl32_b` | 128.0 MiB | 773 KiB | 127.2 MiB | 1% | tail | Same, slot b. |
| 8 | `bl33_a` | 1.0 MiB | 485 KiB | 539 KiB | 47% | tail | Boot stage BL33 (main bootloader). |
| 9 | `bl33_b` | 1.0 MiB | 485 KiB | 539 KiB | 47% | tail | Same, slot b. |
| 10 | `r52_a` | 48.0 MiB | 797 KiB | 47.2 MiB | 2% | tail | Firmware for the R52 core *(inferred)*. |
| 11 | `r52_b` | 48.0 MiB | 797 KiB | 47.2 MiB | 2% | tail | Same, slot b. |
| 12 | `m4_a` | 1.0 MiB | 213 KiB | 811 KiB | 21% | tail | Firmware for the M4 core *(inferred)*. |
| 13 | `m4_b` | 1.0 MiB | 213 KiB | 811 KiB | 21% | tail | Same, slot b. |
| 14 | `dsp_a` | 66.0 MiB | 1.8 MiB | 64.2 MiB | 3% | tail | DSP firmware (contains DSP code). |
| 15 | `dsp_b` | 66.0 MiB | 1.8 MiB | 64.2 MiB | 3% | tail | Same, slot b. |
| 16 | `fw_metadata` | 1.0 MiB | 4 KiB | 1020 KiB | 0% | tail | Firmware slot table (slot_a / slot_b). |
| 17 | `fw_metadata_bak` | 1.0 MiB | 4 KiB | 1020 KiB | 0% | tail | Backup of the firmware slot table. |
| 18 | `bl31c_a` | 1.0 MiB | 53 KiB | 971 KiB | 5% | tail | BL31 companion image *(inferred)*. |
| 19 | `bl31c_b` | 1.0 MiB | 53 KiB | 971 KiB | 5% | tail | Same, slot b. |

## sdd (13 partitions, by start sector)

| # | Partition | Size | Used | Free | Use | Source | What it holds |
|---|---|---:|---:|---:|---:|---|---|
| 1 | `cp_kernel_a` | 64.0 MiB | 15.5 MiB | 48.5 MiB | 24% | tail | Linux kernel for the cp side (ARM64 image). |
| 2 | `cp_kernel_b` | 64.0 MiB | 15.5 MiB | 48.5 MiB | 24% | tail | Same, slot b. |
| 3 | `cp_rootfs_a` | 1.00 GiB | 721.0 MiB | 303.0 MiB | 70% | tail | Linux root filesystem for the cp side (SELinux-labelled). |
| 4 | `cp_rootfs_b` | 1.00 GiB | 718.7 MiB | 305.3 MiB | 70% | tail | Same, slot b. |
| 5 | `cp_dtb_a` | 1.0 MiB | 133 KiB | 891 KiB | 13% | tail | Device tree for the cp side (antora1000_e245). |
| 6 | `cp_dtb_b` | 1.0 MiB | 133 KiB | 891 KiB | 13% | tail | Same, slot b. |
| 7 | `cp_metadata` | 1.0 MiB | 176 B | 1024 KiB | 0% | tail | cp slot table (slot_a / slot_b). |
| 8 | `cp_metadata_bak` | 1.0 MiB | 176 B | 1024 KiB | 0% | tail | Backup of the cp slot table. |
| 9 | `cp_local_cfg_a` | 16.0 MiB | 8.0 MiB | 8.0 MiB | 50% | tail | cp-side local config image *(inferred)*. |
| 10 | `cp_local_cfg_b` | 16.0 MiB | 8.0 MiB | 8.0 MiB | 50% | tail | Same, slot b. |
| 11 | `cp_user_cfg` | 64.0 MiB | 4.6 MiB | 59.4 MiB | 7% | ext4 sb | cp-side user config (ext4). |
| 12 | `cp_dev_info` | 32.0 MiB | 6.1 MiB | 25.9 MiB | 19% | ext4 sb | cp-side device info (ext4). |
| 13 | `cp_usrdata` | 512.0 MiB | 6.5 MiB | 505.5 MiB | 1% | ext4 sb | cp-side user data (ext4). |

## sdf (8 partitions, by start sector)

| # | Partition | Size | Used | Free | Use | Source | What it holds |
|---|---|---:|---:|---:|---:|---|---|
| 1 | `config_ddr_a` | 1.0 MiB | 256 KiB | 768 KiB | 25% | tail | DDR memory configuration. |
| 2 | `config_ddr_b` | 1.0 MiB | 256 KiB | 768 KiB | 25% | tail | Same, slot b. |
| 3 | `trained_ddr_a` | 2.0 MiB | 112 KiB | 1.9 MiB | 5% | tail | DDR training results. |
| 4 | `trained_ddr_b` | 2.0 MiB | 0 B | 2.0 MiB | 0% | tail | Empty (all zeros). |
| 5 | `fw_ddr_a` | 4.0 MiB | 497 KiB | 3.5 MiB | 12% | tail | DDR firmware. |
| 6 | `fw_ddr_b` | 4.0 MiB | 497 KiB | 3.5 MiB | 12% | tail | Same, slot b. |
| 7 | `seq_ddr_a` | 8.0 MiB | 1.5 MiB | 6.5 MiB | 19% | tail | DDR sequence data. |
| 8 | `seq_ddr_b` | 8.0 MiB | 1.5 MiB | 6.5 MiB | 19% | tail | Same, slot b. |

## Notes

- `system_a` is 96% full (about 264 MiB free) and has no overlay, so `adb remount` cannot add much to `/system`.
- `vendor`, `product`, `system_ext` and `odm` each have an overlayfs upper dir on `scratch` (f2fs, about 2.1 GiB free).
- `userdata` (16 GiB) is the last partition on sda; only about 89 MiB of disk follows it. Growing it means moving its start into `maps`, which wipes `/data`. See `adoptable-storage.md` for the safe alternative.
