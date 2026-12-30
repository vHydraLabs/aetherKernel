# aetherOS 27.0 – Rio de Janeiro (design)

aetherOS is the official LineageOS 24 build for the Galaxy S20 FE (SM-G780G,
`r8q`), unpacked, rebranded and repacked. Nothing is compiled from Android
source: every change is a file, a system property, a resource overlay (RRO) or
an app placed in the existing images. Status: design, researched against the
`lineage-24.0` sources; the repack scripts are written once the official zip is
in hand (its exact layout is the last thing to confirm).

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
| Wallpaper | framework `default_wallpaper` | RRO on `android`; Copacabana photo |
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

Vendor and its blobs, firmware, thermal and voltage limits, SELinux enforcing,
the recovery. The installer keeps the bootloader check.

## Still to confirm with the real zip

- Where each prop lives (`system/build.prop` vs `product/etc/build.prop`).
- Free space in each ext4 image (`resize2fs` + new `dynamic_partitions_op_list`
  sizes if they must grow; `super` has room).
- Zip signature: TWRP does not check it; Lineage Recovery shows "signature
  verification failed" and offers to install anyway. Own release keys and a
  matching `otacerts.zip` come with OTA support.
