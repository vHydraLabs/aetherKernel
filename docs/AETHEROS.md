# aetherOS 27 – Río de Janeiro

aetherOS is the official LineageOS 24 build for the Galaxy S20 FE (SM-G780G,
`r8q`), unpacked, rebranded and repacked. Nothing is compiled from Android
source: every change is a file, a system property, a resource overlay (RRO) or
an app placed in the existing images. Status: built and checked image by
image from lineage-24.0-20261226; **not yet booted on a phone**.

## Building

```sh
aetheros/build.sh --date 20261226        # downloads that nightly from download.lineageos.org
aetheros/build.sh --zip lineage-24.0-20261226-nightly-r8q-signed.zip
```

Linux only (debugfs, e2fsck, brotli, python3, java, the Android SDK with
build-tools 37). About a minute. Output: `out/aetheros/aetherOS-27-RioDeJaneiro-<date>-r8q.zip`
and its `.sha256`. The overlay signing key is created in `aetheros/keys/`
(git-ignored) on the first run; keep it for later builds.

The zip is never committed or published from this repository: it contains
LineageOS' vendor image with Samsung's proprietary blobs. Anyone builds their
own from the official LineageOS download.

What the script checks before it writes the zip, and stops on otherwise:
the download's SHA-256 against LineageOS' API; that the build is LineageOS 24
for r8q; that every overlay string reads back exactly as meant; e2fsck with no
findings; every new file reads back byte for byte with its SELinux label; the
product transfer list rebuilds the same image; boot.img reads back with our
kernel and DTB and LineageOS' ramdisk, command line and header.

## Installing (TWRP or Lineage Recovery)

1. Firmware: Android 13 based bootloader or newer (the installer checks).
2. Coming from One UI or UN1CA: back up, then **Format Data** (encryption differs).
3. Flash `aetherOS-27-RioDeJaneiro-<date>-r8q.zip`. Lineage Recovery says the
   signature does not verify (it is no longer LineageOS' signature): choose
   *Yes* to install anyway. TWRP does not check signatures.
4. Optional: flash Magisk for root, which Aether Kernel Manager needs to change
   kernel settings.
5. Reboot. The first boot takes a few minutes.

Going back: flash the official LineageOS zip of the same date (same data, no
format needed), or any other ROM with a format.

## Updates

The Updater asks `aetheros/ota/r8q.json` in this repository (branch
`ccr-91b90d30-rh3imx`), which is an empty list: no aetherOS OTA is offered,
and the LineageOS nightlies are not offered either, since they would remove
aetherOS. Security updates come as a new aetherOS build from a newer nightly.

## What the base looks like (lineage-24.0 sources)

| Fact | Source | Consequence |
|---|---|---|
| Non-A/B, dynamic partitions in `super` (10 292 822 016 bytes, group `qti_dynamic_partitions`: system, system_ext, odm, product, vendor) | `sm8250-common/BoardConfigCommon.mk` | Installed from recovery; the zip carries `dynamic_partitions_op_list` and one block image per partition |
| system, system_ext, product, odm: **ext4**; vendor: **EROFS** | same | The ext4 images are edited in place; vendor (Samsung blobs) is not touched |
| `vbmeta` built with `--flags 3` (verity and verification off) | same | Edited images still boot |
| Boot header v2, DTB inside `boot`, separate `dtbo` | same | aetherKernel `los24` (`Image` + `dtb`) goes into `boot`, its `dtbo.img` replaces the ROM's |
| No kernel modules (`TARGET_KERNEL_CONFIG` only, no `*_KERNEL_MODULES`) | device trees | Swapping the kernel needs no `vendor_dlkm` changes |
| The updater script asserts an Android 13 bootloader (`version-bootloader-min`) | `sm8250-common/releasetools.py` | Same firmware requirement as LineageOS; kept |
| Full OTA layout from `non_ab_ota.py`: `<part>.new.dat.br` + `<part>.transfer.list` (+ `.patch.dat`), `boot.img`, `dtbo.img`, `vbmeta.img`, edify `updater-script` | `build/tools/releasetools` | Repack reuses AOSP's own `blockimgdiff.py`/`sparse_img.py` from these sources |

## Branding map

Overlays are static RROs in `/product/overlay`, the same mechanism the device
tree's `rro_overlays` use. None of the target packages below declares
`<overlayable>`, so their resources can be overlaid.

| Where the user sees it | Defined in | Change |
|---|---|---|
| *About phone → "LineageOS version"* (title) | `lineage-sdk` `lineage/res/res/values*/strings.xml` → `lineage_version` (package `lineageos.platform`) | RRO, every locale |
| *About phone* (value) | prop `ro.lineage.version` (`vendor/lineage/config/version.mk`) | build.prop → `aetherOS 27.0 (24.0-<date>)` |
| `ro.lineage.display.version` | same | `aetherOS 27.0 Rio de Janeiro` |
| `ro.lineage.build.version` (24.0) | same | **kept**: the Updater compares it |
| "LineageOS updates", "LineageOS System", API level label | `lineage-sdk` strings | RRO, every locale |
| Setup wizard "Welcome to LineageOS", features page title | `SetupWizard` `os_name`, `setup_services` | RRO (`os_name` is untranslated, so one value covers all locales) |
| Updater name, header, list entries | `Updater` `brand_name`, `header_build_version`, `list_build_version*` | RRO |
| Updater server | `Updater` `updater_server_url` = `https://download.lineageos.org/api/v2/devices/{device}/builds` | RRO → our JSON in the same API v2 format (GitHub Releases) |
| Boot animation | `/product/media/bootanimation.zip`, `bootanimation-dark.zip` (`vendor/lineage/bootanimation`: stored zip, `desc.txt` "W H 60" + `part0..2`) | Replaced by `aetheros/bootanimation/gen_bootanimation.py`: "aether" in Inter Display Light (SIL OFL) with a highlight sweep, 1080x360 at 30 fps, loops until boot completes |
| Wallpaper | framework `drawable/default_wallpaper` (LineageOS overlays it at priority 1) | `aetheros/wallpaper/gen_wallpaper.py` from `copacabana.jpg`: the photo across the middle, progressive blur to the edges; overlay at priority 10 |
| Accent colour | Monet takes it from the wallpaper by default | Blue/teal from the photo; a fixed `#0A84FF` would need a first-boot secure setting |
| Settings home entry "aetherOS" | Settings injects tiles (`com.android.settings.action.EXTRA_SETTINGS`, category `com.android.settings.category.ia.homepage`) from **system** apps only | Aether Kernel Manager in `/system_ext/priv-app` declares the tile |
| Quick Settings profile tile | `TileService` in the app | App change |
| aetherKernel | `boot.img`, `dtbo.img` | `los24` build |

Translations: a target locale string beats an overlay's default string, so the
overlays are generated from the LineageOS sources: every `values*/strings.xml`
entry that names the product is copied with "LineageOS" replaced by "aetherOS".

Kept on purpose (they describe LineageOS itself, and renaming them would be
false): *LineageOS legal* (licences), the privacy-policy and statistics texts
of the setup wizard, *Lineage Recovery*, wiki and bug-report links. The About
screen will also say "Based on LineageOS".

## Kernel control without Magisk

A clean aetherOS install has no `su`. Two options for the app:

1. Keep root (Magisk) as today: no system change, works now.
2. Root-free: the app (platform-signed or privileged) sets `persist.aether.*`
   properties and `init` writes the sysfs nodes on `on property:` triggers.
   Needs a property context and an allow rule added to the system_ext
   SELinux CIL; `init` then recompiles the policy at boot because the
   precompiled hash no longer matches. Planned for a later version.

## Not changed

Vendor and its blobs, system, system_ext, odm, the ramdisk, firmware, thermal
and voltage limits, SELinux enforcing, the recovery. dtbo: aetherKernel's is
byte-identical to LineageOS' for this build, so it is kept (the script replaces
it only if they differ). The installer keeps every LineageOS check.

aetherKernel's los24 Image is built from the same kernel commit as this
nightly's kernel (`9ac73d6d2`, android_kernel_samsung_sm8250 lineage-24.0),
plus the two aetherKernel commits; the defconfig differs only in
`CONFIG_AETHER_*`, BFQ and the version string.

## Confirmed on the real build (lineage-24.0-20261226-nightly-r8q-signed.zip)

SHA-256 `b6932284cfedf1e8…` as published by download.lineageos.org.

- Zip: `<part>.new.dat.br` + `.transfer.list` (+ empty `.patch.dat`) for system,
  system_ext, product, odm, vendor; `dynamic_partitions_op_list`,
  `unsparse_super_empty.img`, `boot.img`, `dtbo.img`, `recovery.img`,
  `install/bin/backuptool.*`. No `vbmeta.img`. `updater-script` asserts `r8q` and
  bootloader ≥ "E" (Android 13 firmware) and runs backuptool around the flash.
- Partition sizes (op list): system 1 188 933 632, product 2 544 594 944,
  system_ext 629 489 664, vendor 426 561 536, odm 1 867 776.
- ext4 without `metadata_csum`/`shared_blocks`: editable with debugfs.
  `system.img` is system-as-root (`/system/...` inside).
- Free space: system ~91 MB, system_ext ~90 MB, **product ~1.87 GB**: all
  aetherOS files go into product, no partition has to grow.
- Props: `ro.lineage.version`, `ro.lineage.display.version`,
  `ro.lineage.build.version`, `ro.lineagelegal.url` are in
  `/product/etc/build.prop`. `ro.product.system.model` is already SM-G780G.
- Overlay targets and their APKs: `lineageos.platform`
  (`/system/framework/org.lineageos.platform-res.apk`, 258 "LineageOS" strings
  across locales), `com.android.settings`, `org.lineageos.setupwizard`
  (`LineageSetupWizard`), `org.lineageos.updater` (all in `/system_ext/priv-app`).
  The build already ships 25 static RROs in `/product/overlay`.
- Boot animation: `/product/media/bootanimation.zip` and `bootanimation-dark.zip`.
- Overlay strings are generated from these compiled APKs (`aapt2 dump
  resources`), not from source, so they match the strings the phone shows.

`aetheros/tools/sdat2img.py` rebuilds each image from its transfer list
(checked: block counts match and a second run gives an identical image).

## What the build changes (checked on the output zip)

| Entry | Change |
|---|---|
| `product.new.dat.br`, `product.transfer.list` | `/etc/build.prop` (2 props), 5 overlays, both boot animations, `/app/AetherKernelManager`; hashtree regenerated (no FEC; vbmeta has verification disabled) |
| `boot.img` | aetherKernel Image + DTB; AVB hash footer regenerated with LineageOS' salt and props |
| `updater-script` | 5 `ui_print` lines |
| everything else | byte-identical to LineageOS' zip |

About phone shows "aetherOS version: 27 Río de Janeiro (LineageOS
24.0-20261226-NIGHTLY-r8q)"; the Updater header "aetherOS 27 Río de Janeiro".

## Still open

- Booting it on a phone.
- Settings homepage entry and Quick Settings tile for Aether Kernel Manager.

- Zip signature: TWRP does not check it; Lineage Recovery shows "signature
  verification failed" and offers to install anyway. Own release keys and a
  matching `otacerts.zip` come with OTA support.
