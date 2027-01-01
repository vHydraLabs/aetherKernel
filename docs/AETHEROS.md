# aetherOS 27 – Río de Janeiro

aetherOS is the official LineageOS 24 build for the Galaxy S20 FE (SM-G780G,
`r8q`), unpacked, rebranded and repacked. Nothing is compiled from Android
source: every change is a file, a system property, a resource overlay (RRO) or
an app placed in the existing images. Status: built and checked image by
image from lineage-24.0-20261226; build 20261230-1600 boots on an SM-G780G
(TWRP, Format Data, coming from UN1CA).

## Building

```sh
aetheros/build.sh --date 20261226        # downloads that nightly from download.lineageos.org
aetheros/build.sh --zip lineage-24.0-20261226-nightly-r8q-signed.zip
```

Linux only (debugfs, e2fsck, brotli, python3, java, javac, the Android SDK with
build-tools 37; optional: skia-python, to compile the liquid glass shader).
About 25 minutes. Output in `out/aetheros/`:
`aetherOS-27-RioDeJaneiro-<build date>-<time>-r8q.zip`, its `.sha256`, and a
`.json` feed entry.

Keys: `aetheros/keys/` (git-ignored, or `$AETHEROS_KEYS`) holds two RSA-4096
keys made on the first run: `aetheros` signs the overlays, `releasekey` signs
the zip. **Keep both.** An installed aetherOS only accepts updates signed with
the same release key; a lost key means the next build can only be installed by
hand from recovery.

Publishing: `aetheros/release.sh out/aetheros/<zip>` (macOS or Linux, with
`gh auth login` done) makes a GitHub release (pre-release until a build has
booted on a phone), uploads the zip and its checksum, checks that the download
link serves the same file, and puts the build in `aetheros/ota/r8q.json` (the
feed holds only the newest build: older ones look the same in the Updater); then
commit and push that file. A release made by hand on github.com works the same
if its tag and file name are the ones in the build's `.json` (the URL there);
`release.sh` then skips what exists and only checks the link and updates the
feed. Each build's entry is kept in `aetheros/ota/builds/`. Cloud sessions of
Claude Code cannot create releases, so this step runs on your own account. The zip
carries LineageOS' vendor image with Samsung's proprietary firmware files, as
LineageOS' own builds on its mirrors do.

What the script checks before it writes the zip, and stops on otherwise:
the download's SHA-256 against LineageOS' API; that the build is LineageOS 24
for r8q; that every overlay string reads back exactly as meant; e2fsck with no
findings; every new file reads back byte for byte with its SELinux label; the
product and system transfer lists rebuild the same images; boot.img reads back
with our kernel and DTB and LineageOS' ramdisk, command line and header; the
signed zip passes a port of `RecoverySystem.verifyPackage()` (what the phone
runs before installing) against the `otacerts.zip` it installs.

## Installing (TWRP or Lineage Recovery)

1. Firmware: Android 13 based bootloader or newer (the installer checks).
2. Coming from One UI or UN1CA: back up, then **Format Data** (encryption differs).
3. Flash `aetherOS-27-RioDeJaneiro-<date>-r8q.zip`. Lineage Recovery says the
   signature does not verify (its keys are LineageOS', the zip is signed with
   aetherOS' release key): choose *Yes* to install anyway. TWRP does not check
   signatures. From build 20261231-1844 on, the zip also flashes the aetherOS
   recovery (see *Updates*), so this question is asked once at most.
4. Optional: flash Magisk for root, which Aether Kernel Manager needs to change
   kernel settings.
5. Reboot. The first boot takes a few minutes.

Going back: flash the official LineageOS zip of the same date (same data, no
format needed), or any other ROM with a format.

## Updates

Settings > System > aetherOS updates asks `aetheros/ota/r8q.json` in this
repository (branch `ccr-91b90d30-rh3imx`, served by raw.githubusercontent.com),
in the format of LineageOS' API. LineageOS nightlies are not offered (they
would remove aetherOS); security updates come as a new aetherOS build from a
newer nightly.

How a new build gets to the phone, as the Updater's code does it:
1. The feed lists it with `datetime` newer than the phone's `ro.build.date.utc`
   (aetherOS sets that to its own build time in `/system/build.prop` and
   `/product/etc/build.prop`: product is loaded last, so its value wins; so a new aetherOS on the same
   nightly is offered too), `type` "nightly" and `os_sdk_level` 37.
2. The Updater downloads the release asset (GitHub answers with one redirect,
   which the downloader follows) and checks the SHA-256 and the signature with
   `RecoverySystem.verifyPackage()` against `/system/etc/security/otacerts.zip`,
   which holds aetherOS' release certificate (and LineageOS').
3. Install: the Updater reboots into recovery with the package, and the
   recovery checks the signature again with its own certificates
   (`/system/etc/security/otacerts.zip` in its ramdisk). An installation the
   Updater starts has no one to ask: Lineage Recovery refuses a zip its keys do
   not verify and shows *Error* (LineageOS `install.cpp`, `verify_package`;
   this is what happened with builds up to 20261231-1745). So the aetherOS zip
   flashes the **aetherOS recovery**: LineageOS' own `recovery.img` of the same
   build (their zip carries it but never flashes it), with only its
   `otacerts.zip` changed to hold aetherOS' certificate as well (the build
   replaces that one file in the ramdisk and checks the kernel, DTB, recovery
   DTBO and header read back unchanged). Once a 20261231-1844 or newer zip is
   installed by hand, the Updater's installs verify. TWRP does not check.
   LineageOS' *Update recovery* option (Developer options,
   `persist.vendor.recovery_update`, off by default) would put LineageOS'
   recovery back from `/vendor/etc/recovery.img` at boot: leave it off.

Not tested yet: nothing of this has run on a phone.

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
| *About phone* (value) | prop `ro.lineage.version` (`vendor/lineage/config/version.mk`) | build.prop → `27 Río de Janeiro (<build id>)` |
| `ro.lineage.display.version` | same | `aetherOS-27-RioDeJaneiro-<build id>-r8q` |
| Settings' legal entry | prop `ro.lineagelegal.url` | build.prop → [Legal and privacy](#legal-and-privacy) below |
| `ro.lineage.build.version` (24.0) | same | **kept**: the Updater compares it |
| "LineageOS updates", "LineageOS System", API level label | `lineage-sdk` strings | RRO, every locale |
| Setup wizard "Welcome to LineageOS", features page title | `SetupWizard` `os_name`, `setup_services` | RRO (`os_name` is untranslated, so one value covers all locales) |
| Setup wizard welcome animation | `SetupWizard` `raw/lottie_welcome` (Lottie, the LineageOS logo) | RRO → `aetheros/overlays/welcome_lottie.py`: "hola", "hello", "olá", "bonjour", "ciao", "hallo", "hej" one after another, about 2 s each (white in dark mode, `raw-night`; near-black in light mode), then "aether" with a white light sweeping across it (20.5 s, loops); in dark mode the wizard's background (`color/sud_system_background_surface`, night) is pure black instead of dark grey |
| Setup wizard statistics checkbox and privacy text | `services_metrics_label`, `services_pp_explanation`, `services_privacy_policy_uri` | RRO: says plainly that the statistics go to LineageOS, the project aetherOS is based on; the link opens [Legal and privacy](#legal-and-privacy) |
| Logos (setup wizard, Updater, LineageParts, Android-version easter egg, platform launcher icon, Twelve) | `drawable/logo`, `lineage_mark_tight`, `logo_lineage`, `platlogo_lineage`, `octo_bg_lineage`, `ic_launcher_lineageos`, `ic_lineage_library` | RRO → vectors drawn by `aetheros/overlays/vectors.py` from Inter Display Light ("aether") and the aether mark; white or the theme's text colour |
| Launcher: opening and closing apps | `interpolator/emphasized_interpolator`, `interpolator/app_open_x` (launch curve, 500 ms hard-coded), `dimen/swipe_up_rect_{x,y}_damping_ratio` (window flying back into its icon) | RRO from `aetheros/overlays/launcher_motion.py`: launch curve of a critically damped spring (no overshoot, as Apple advises for a tap), return springs with damping 0.8 (a short settle on the icon, about 5 dp at most). Duration, home-screen zoom and the icon/window cross-fade are Java constants and stay as they are |
| Launcher: icon size | `xml/device_profiles` (the grid file; no dimen holds the icon size) | RRO, same module: every phone grid's icon size × 1.232 (+12 %, then +10 %; home, dock, app drawer; 5×5: 56 → 69 dp). The file refers to launcher resources, so it is linked against a stub library named `com.android.launcher3` and carries dynamic references, which the runtime maps to the launcher (`AssetManager2::BuildDynamicRefTable`, lineage-24.0). Static, so it cannot be turned off with adb: if the launcher crashed with it, flash the previous build from TWRP (no Format Data needed). A `product/overlay/config/config.xml` to make it switchable would turn every other static overlay of `product` (LineageOS' and ours) into an unconfigured one, so there is none |
| App icons | each app's launcher icon: `mipmap/ic_launcher` (Phone, Messages, Contacts, Camera, Gallery, Music, Files, Clock, Calendar, Calculator, Browser, Recorder; Files also `drawable/launcher_icon`, Calendar also `ic_launcher_round`, in every density it has), Settings' `drawable/ic_launcher_settings` | RRO per app: an adaptive icon whose background is a bitmap of the overlay's own (`drawable-nodpi/aetheros_app_icon.webp`, 432 px, the icon in the middle 288 px) and whose foreground is empty. The overlay refers to its own resource; at run time `OverlayDynamicRefTable` falls back to the overlay package's dynamic table (overlays load as dynamic packages, `LoadedArsc` `PROPERTY_OVERLAY`), so the reference reaches the bitmap. The icons are cut by `aetheros/icons/cut_sheets.py` from three sheets the project owner made with an image generator (`aetheros/icons/sheets/`): frosted glass glyphs on gradient squircles. Aether Kernel Manager and aetherSettings (as an app: Apps, Recents) use the same set. aetherSettings' entry on the Settings home page keeps its glyph: Settings tints home page icons and puts them on a coloured circle, which would turn a picture into a flat square. A launcher that keeps an icon cache (Lawnchair) can show the old icons after an update until it reloads them; a clean install shows the new ones. No monochrome layer: themed icons fall back to the launcher's own |
| App icon shape | framework `string/config_icon_mask`; LineageOS' product overlay (priority 1) sets a circle. The launcher uses it unless a shape is picked in its own settings | RRO: a superellipse (n = 5, continuous rounded corners like iOS), `squircle_path()` in `gen_overlays.py` |
| LineageOS' teal in apps | hard-coded `#167c80` in Updater (`brand_primary`) and the setup wizard (`lineage_accent`); Calendar (Etar) `colorPrimary` `#41c3b1`, `colorPrimaryDark`, `month_week_num_color` | RRO: the accent colour (`system_accent1_600` by day, `_200` at night), so they follow *Color de acento* |
| Lock screen shortcuts | SystemUI `array/config_keyguardQuickAffordanceDefaults` (AOSP's Home controls and Wallet, which stay hidden without Google's apps) and `bool/custom_lockscreen_shortcuts_enabled` (false) | RRO: flashlight (left) and camera (right), and the choice is turned on, so *Wallpaper & style > Lock screen* can change them. A choice made there is kept (SystemUI's shared preferences); slots never chosen use these defaults |
| LineageParts, Settings, AdvancedDisplay, LineageSettingsProvider, Dialer, launcher name | strings that name LineageOS | RRO, every locale; the launcher is "aether Launcher" |
| Updater name, header, list entries | `Updater` `brand_name`, `header_build_version`, `list_build_version*` | RRO |
| Updater server | `Updater` `updater_server_url` = `https://download.lineageos.org/api/v2/devices/{device}/builds` | RRO → our JSON in the same API v2 format (GitHub Releases) |
| Boot animation | `/product/media/bootanimation.zip`, `bootanimation-dark.zip` (`vendor/lineage/bootanimation`: stored zip, `desc.txt` "W H 60" + `part0..2`) | Replaced by `aetheros/bootanimation/gen_bootanimation.py` (everything drawn by the script; Inter Display Light, SIL OFL), 1080x2400 at 60 fps, each frame stored cropped to what it shows (`trim.txt`, so the loop's 84 frames, which bootanimation keeps as textures, take 5 MiB): "aetherOS" fades in, each half of the word gathers and melts into a dot (part0, `c 1`); two white dots circle each other in depth and join like liquid where they cross (part1, loops until boot completes); then they run into one dot, it opens into four that turn, the four run together into a glowing rounded square that grows until its white covers the screen (part2, `c 1`); white (part3, background `#ffffff`, 0.15 s), then the lock screen |
| Shutdown / reboot animation | none in LineageOS; `bootanimation` plays `/product/media/shutdownanimation.zip` when init runs it at shutdown, which it does only with `ro.init.shutdown_animation=true` (`system/core/init/reboot.cpp`) | `shutdownanimation.zip` from the same script: a dot appears, opens into two that turn half a circle, they join again and the dot shrinks away (1.4 s), then black until the screen goes off; the prop is added to `/product/etc/build.prop` |
| Wallpaper | framework `drawable/default_wallpaper`; LineageOS' product overlay (priority 1) defines it for `television`, `hdpi`, `xhdpi`, `xxhdpi`, `xxxhdpi`, `nodpi`, `sw600dp-nodpi`, `sw720dp-nodpi` | `aetheros/wallpaper/gen_wallpaper.py` from `copacabana.jpg`: the photo across the middle, progressive blur to the edges; overlay at priority 10 with the same image in **every** one of those configurations (the first build had only `nodpi`, and the phone picked LineageOS' `xxhdpi` one) |
| System font | `/system/etc/fonts.xml` (`sans-serif` = Roboto) and LineageOS' `/product/etc/fonts_customization.xml` (Google Sans Flex: `google-sans*`, the `variable-*` type scale, clock fonts), which overrides system families of the same name (`FontListParser`) | `/product/etc/fonts_customization.xml` from `aetheros/fonts/gen_fonts.py`: every LineageOS family and alias kept with its weights, styles and fallbacks, each font pointed at Inter (variable, SIL OFL 1.1, `aetheros/fonts/OFL.txt`; `wght` kept, `opsz` clamped to 14–32, other axes dropped), plus `sans-serif` in Inter 100–900 normal and italic, so apps' default text is Inter too. The two clock families (`google-sans-clock`, `google-sans-flex-clock`: SystemUI asks for the latter by name for the lock screen and AOD clock) point at their own file, `AetherClock.ttf`, a copy of Inter. Fonts in `/product/fonts`, with Fraunces and Newsreader (SIL OFL, `aetheros/fonts/OFL-*.txt`); Roboto stays the fallback for characters a font lacks |
| Root (Magisk) | LineageOS has no root; Magisk is installed by patching `boot` | Magisk 31.1, the official APK of the latest stable release, unmodified (`build.sh` checks its SHA-256 and its author's signing certificate), installed by the aetherOS zip in recovery as its last step, after `boot` and `dtbo` are flashed: `aetheros/magisk/install.sh` and `flash.sh` run Magisk's own installer steps with its `util_functions.sh`, `boot_patch.sh` and busybox, except that Magisk's `addon.d` script is not written to `/system` (aetherOS reinstalls Magisk with every update instead). If it fails, the zip prints so and aetherOS is installed without root. Magisk accepts only an app installed in `/data/app`, so the zip leaves the APK in `/data/adb/aetheros` and a Magisk `service.d` script (`magisk-app.sh`) installs it with `pm install` at the first boot, then removes itself. Without `/data` in recovery (encrypted and not unlocked), the app is installed by hand |
| Hidden apps (aetherSettings) | Android's own hidden state for a package (`pm hide`, `setApplicationHiddenSettingAsUser`): not shown by any launcher, not run, data kept | *Ocultar apps* in aetherSettings sets a code of 4–10 digits (only a salted SHA-256 is stored). Dialling `*<code>#` in the Phone app and pressing call opens *Apps ocultas* (not in recents, no screenshots, closed when it leaves the screen). The Phone app knows no such code (it reacts only to `*#*#…#*#*` and a few fixed ones), and in lineage-24.0 Telecom no longer lets apps cancel a call from `NEW_OUTGOING_CALL` (sent non-blocking); so aetherSettings holds the `CALL_REDIRECTION` role (`cmd role add-role-holder`, as root, while hidden apps are on) and its `CallRedirectionService` is asked about every outgoing call that is not an emergency call, MMI codes included, before anything reaches the network (`NewOutgoingCallIntentBroadcaster.processCall`, `CallRedirectionProcessor`). Only the set code is caught: that call is cancelled (nothing is sent to the carrier) and the list is opened with `am start` as root; every other number and code (the carrier's `*123#` too) goes on unchanged at once. Telecom cancels a call whose redirection service does not answer within its timeout, so the service answers before doing anything else. The role is exclusive: another call-redirection app (call blockers, some VPNs) would lose it There apps are hidden or shown as root; the list is `/data/adb/aetheros/hidden-apps.list`, re-applied at boot by a Magisk `service.d` script. *Abrir* unhides an app and starts it; a root watcher hides it again when the screen turns off. Hidden apps get no notifications. The phone, the launcher, Settings and the app itself cannot be hidden. Turning it off shows every app again |
| Charge limit (aetherSettings) | LineageOS has no charge limit (its sm8250-common health HAL only switches fast charging, `/sys/class/sec/switch/afc_disable`). The r8q battery driver has Samsung's own: `/sys/class/power_supply/battery/batt_full_capacity` (`drivers/battery_v2`), 0–100, 0 at every boot | *Límite de carga*: sin límite, 80, 85 or 90 %, written to `batt_full_capacity` as root. `sec_bat_check_full_capacity()` then stops charging at the limit (status *not charging*, the phone runs from the charger) and charges again at 2 % below. A Magisk `service.d` script, `/data/adb/service.d/aetheros-charge-limit.sh`, writes it again after each boot; *Sin límite* writes 0 and deletes it. A battery above the limit is not discharged on purpose: it goes down by use |
| Private DNS (aetherSettings) | Android's own Private DNS (DNS over TLS): `Settings.Global` `private_dns_mode` and `private_dns_specifier`, applied at once by ConnectivityService | *DNS privado*: Automático (Android's default, `opportunistic`), Desactivado, AdGuard (`dns.adguard-dns.com`) or Quad9 (`dns.quad9.net`), set as root with `settings put global`; a host chosen in Android's own setting is shown as such |
| Font choice (aetherSettings) | Android reads the font files once, at boot; no resource names the clock's font, so no overlay can change it | *aetherSettings*, its own system app (`dev.aether.settings`, `/product/app/AetherSettings`, no launcher icon; on the Settings home page, an entry the app injects with `com.android.settings.category.ia.homepage`): clock font (Inter, Outfit, Space Grotesk, Fraunces, Newsreader or Doto, a dot matrix) and system font (Inter, Fraunces, Newsreader or Manrope). A new clock font applies at once: it is written to `Settings.Secure` `aetheros_clock_font` and SystemUI is restarted (aetherOS' SystemUI module reads it, see [SystemUI code changes](#systemui-code-changes)). A choice is also a root boot script, `/data/adb/post-fs-data.d/aetheros-fonts.sh` (Magisk or KernelSU run it before zygote), that bind-mounts the chosen files from `/product/fonts` over `InterVariable(-Italic).ttf` and/or `AetherClock.ttf`; it applies at the next reboot. Inter for both deletes the script; deleting it from TWRP undoes it too. The system font changes every text that uses the system font, apps included; a font with other widths can truncate some labels |
| Lock screen clock and editor | SystemUI's large clock (150/170/200 dp by screen height, shown without notifications; small clock 86 dp), `long_press_keyguard_customize_lockscreen_enabled` false, `config_wallpaperPickerPackage` `com.android.wallpaper` | SystemUI overlay (`gen_overlays.py`, `values{,-h700dp,-h800dp}/aetheros_clock.xml`): large clock 170/200/230 dp, small 100 dp; long press on, picker package `dev.aether.settings`. With the SystemUI module the clock is bold and the long press opens aetherSettings' editor (`LockStyleActivity`, `ACTION_SET_WALLPAPER`) at once: the lock screens as cards (aetherOS' seven wallpapers, 1080x2400, `aetheros/wallpaper/gen_picker_wallpapers.py`, plus a gallery photo via the system photo picker), *Personalizar* opens it full screen with *Cancelar*/*Listo*, the clock framed, a panel with the clock fonts (needs root) and where the wallpaper goes (lock screen, home screen or both; `WallpaperManager`, no root). *Más opciones* opens LineageOS' Wallpaper & style |
| Lawnchair launch animation | Lawnchair asks Android for the remote launch animation (the app grows out of its icon, the home screen blurs and zooms back, `QuickstepTransitionManager`); Android refuses it to an ordinary app, so it falls back to a clip reveal from the icon | Magisk module `aetheros-lawnchair` (`aetheros/lawnchair/build_module.py`): the same APK in `/product/priv-app/Lawnchair` (`/product/app/Lawnchair` hidden), `privapp-permissions-aetheros-lawnchair.xml` granting only `CONTROL_REMOTE_APP_TRANSITION_ANIMATIONS` and denying the other 12 privileged permissions it asks for (computed from the APK and framework-res; `ro.control_privapp_permissions=enforce` stops the boot on a missing entry), `hidden-api-whitelisted-app` for `app.lawnchair` (`/product/etc/sysconfig`), and a motion overlay: launch curve as a critically damped spring (as Trebuchet's), closing springs 0.965/0.95 → 0.8 damping, home blur behind an opening app 23 → 48 px. `check_linkage.py` checks every framework method and field that Lawnchair's launch code names (1,691) against the ROM's `framework.jar`; the build stops if one is missing. Recents and the swipe-home animation stay with LineageOS' launcher: Lawnchair 15 implements Android 15's `IOverviewProxy`, Android 17's SystemUI calls `ILauncherProxy`, so Lawnchair as the recents app would break gestures. The module turns itself off after three failed boots (a Lawnchair update asking for a new privileged permission would stop the boot) or three Lawnchair crashes (`dumpsys dropbox data_app_crash`; within 3 minutes of boot it also restarts the phone). Log: `/data/adb/aetheros/lawnchair-guard.log` |
| Lawnchair | not in LineageOS | Preinstalled in `/product/app/Lawnchair`: the official Lawnchair 15 Beta 3 APK (`app.lawnchair`), downloaded by `build.sh` from Lawnchair's GitHub release and checked against a pinned SHA-256 and Lawnchair's signing certificate, unmodified. A choice, not the default (Settings > Apps > Default apps > Home). The default home app is LineageOS' own launcher (Trebuchet, `com.android.launcher3`, which also runs recents and the gestures): `/product/etc/preferred-apps/aetheros-home.xml` makes it the preferred HOME activity on a new install or after Format Data, which PackageManager passes to RoleManager at system ready (`PreferredActivityHelper.updateDefaultHomeNotLocked`); without it there is no default, as both launchers have the same HOME priority. A phone that already has a home app keeps it, except one still on Lawnchair, the default up to 20270101-1905: `aetheros-setup.sh` moves it back to LineageOS' launcher once (`cmd role add-role-holder`), and a choice made after that stays. Lawnchair's own updates install over it (same signature). Recents and gesture animations stay with LineageOS' launcher (they need the platform key) |
| Accent colour | Monet takes it from the wallpaper by default; SystemUI's `ThemeOverlayController` also reads `Settings.Secure` `theme_customization_overlay_packages` (the JSON the wallpaper picker writes) | *Color de acento* in aetherSettings writes that JSON as root: `color_source` `preset` with a seed (`system_palette`, `accent_color`) and `theme_style`: Blanco (`ffffff`, MONOCHROMATIC), Grafito (`5f6b73`, NEUTRAL), Azul Río (`1e6fd9`), Verde mar (`1f8a78`), Arena (`c9a36a`, all TONAL_SPOT); Automático is `color_source` `home_wallpaper`. Default unchanged (from the wallpaper) |
| Blur | Android's cross-window blur (shade, recents, dialogs) needs `ro.surface_flinger.supports_background_blur=1`, not set for r8q | `/product/etc/build.prop` adds it and `ro.sf.blurs_are_expensive=1` (WindowManager then turns blur off in battery saver). product's build.prop loads last, so it wins over a vendor value. *Desenfoque* in aetherSettings is `Settings.Global` `disable_window_blurs` (the Developer options switch). The glass shade's panel alphas (see [Glass](#glass)) were chosen for a blurred background |
| Frosted glass in SystemUI | Quick Settings tiles, notification cards, the area behind the notifications and the notification buttons take framework `color/customColorSurfaceEffect0..3` (SystemUI `AndroidColorScheme`, `ShadeColors`; lineage-24.0 is built with `notification_row_transparency` and `notification_shade_blur` on), aliases of Monet's `system_surface_effect_*`; shade blur `dimen/max_shade_window_blur_radius` 34 dp | RRO: the aliases become white glass (day 15/72/88/60 % white, night 8/22/32/18 %), so the blur shows through; Monet's own overlay sets `system_*` and does not undo it. Blur 48 dp. With blur off the panel behind is opaque (`shade_panel_fallback`), so they still read |
| Settings palette | SettingsLib page colours (`settingslib_materialColorBackground`, `Surface*`) and cards (`SurfaceBright`), Material's tinted tones | RRO (Settings, LineageParts, AdvancedDisplay): pages neutral light grey `#f3f3f4` and cards white by day; pages black (AMOLED) and cards neutral dark grey `#1f1f21` at night |
| Notifications | SystemUI `dimen/notification_corner_radius` (28 dp), `notification_corner_radius_small` (4 dp, where two cards meet), `notification_divider_height` (2 dp, NotificationStackScrollLayout's padding between elements) | RRO: 30 dp, 30 dp, 8 dp: separate, fully round cards |
| Volume panel | SystemUI `dimen/volume_dialog_*` (the vertical slider 52 × 254 dp in a 60 dp panel) | RRO: slider 64 × 280 dp, panel 72 dp (window 188 dp), panel corner 36 dp (a pill), floating sliders 32 dp, ringer button background 24 dp (a circle) |
| AMOLED shade (optional) | framework `color/shade_panel_fg_color`, `shade_panel_bg_color` | A second, **non-static** overlay on `android` (`dev.aetheros.overlay.amoledShade`, no priority): the glass colours by day, opaque `#000000` at night. Without a `product/overlay/config/config.xml`, a non-static overlay is mutable and starts disabled; *Cortina AMOLED* in aetherSettings runs `cmd overlay enable/disable` as root (OverlayManager keeps the state across reboots) |
| Recovery | LineageOS' recovery, `res/images` in its ramdisk (PNG: `logo_image`, `logo_image_switch`, `fastbootd`, 768 × 480 RGB; `loop00000..00029`, 600 × 600 palette) | `aetheros/recovery/recovery_art.py` draws them again in the same size and PNG kind, white on black: the "aether" wordmark in a pill with RECOVERY / FASTBOOTD under it (the switch image with its R and F marks), and the busy animation: the aether mark with an arc going round it. Only the images change: the menu's colours and texts are in the recovery binary and stay LineageOS' |
| Updater "Recent changes" | `Updater` `menu_changelog_url` (LineageOS' changes page) | RRO → `aetheros/ota/NOVEDADES.md` on GitHub: what each build brings, in Spanish, readable before installing. The update list itself has no field for notes (API v2 format) |
| Settings home entry "aetherOS" | Settings injects tiles (`com.android.settings.action.EXTRA_SETTINGS`, category `com.android.settings.category.ia.homepage`) from **system** apps only | Aether Kernel Manager in `/system_ext/priv-app` declares the tile |
| Quick Settings tiles | `TileService`s in the apps (added by the user from the tile editor) | Aether Kernel Manager: *Kernel profile* (each tap: Balanced, Battery Saver, Performance, Gaming), *Game mode*, *FPS meter*; aetherSettings: *Límite de carga* (each tap: none, 80, 85, 90 %) |
| Per-app profiles and refresh rate, game mode, FPS meter (Aether Kernel Manager, Apps tab) | LineageOS has none | An accessibility service (`AppWatcherService`, turned on from the app as root with `Settings.Secure` `enabled_accessibility_services`) that asks only for window state changes, without window content: on each new front app it applies that app's kernel profile (or the one chosen in Profiles) and refresh rate (`Settings.System` `peak_refresh_rate` and `min_refresh_rate` at 60 or 120, or the user's own values back). Game mode: `cmd notification set_dnd priority`, `heads_up_notifications_enabled` 0, `peak_refresh_rate` 120 and the Gaming profile; off puts the saved values back. Profiles never change thermal limits. FPS meter: a `TYPE_ACCESSIBILITY_OVERLAY` label, fed once a second from `dumpsys SurfaceFlinger --list` (the front app's layers) and `--latency <layer>` (frame present times from SurfaceFlinger's frame timeline): new frames over the time between samples; the old `service call SurfaceFlinger 1013` page-flip counter is "Unused" in lineage-24.0 |
| Statistics (Aether Kernel Manager) | kernel: cpufreq `stats/time_in_state`; `drivers/battery_v2` `fg_asoc` (the max77705 fuel gauge's learned full capacity in % of design) and `battery_cycle` (-1 unless One UI's system writes it); Android: `dumpsys power` wake locks | CPU tab: time at every frequency since boot. Home: battery capacity (and cycles only if known), a temperature graph (hottest CPU sensor and battery, one sample a minute while the screen is on, kept by the app watcher, last 240 samples) and the wake locks held right now with the app holding them |
| aetherKernel | `boot.img`, `dtbo.img` | `los24` build |

Translations and densities: a target's locale or density entry beats an
overlay's default entry, so `aetheros/overlays/gen_overlays.py` reads the
build's own APKs and every static overlay of the ROM (vendor, product,
system_ext) and gives each overlaid resource every configuration that the target
or a lower-ranked overlay defines. It stops if a higher-ranked overlay defines
it, and if any new text still says LineageOS. Every overlay is read back after
signing.

What stays (not visible in normal use, or not changeable by an overlay):
package names (`org.lineageos.*`), `ro.build.fingerprint` and the other build
props that contain `lineage_r8q`, the Lineage Recovery image in the zip (TWRP
users don't flash it), texts that LineageOS hard-codes in Java, and the setup
wizard's page transitions (code in the platform-signed app).

## Legal and privacy

aetherOS is the official LineageOS 24 build for the Galaxy S20 FE (r8q),
repacked: names, logos, animations, wallpaper, font and the kernel are
changed by `aetheros/build.sh`; everything else is LineageOS' and AOSP's code
under their licences. The licences are those of LineageOS:
<https://lineageos.org/legal>. The Inter font is © The Inter Project Authors,
under the SIL Open Font License 1.1 (`aetheros/fonts/OFL.txt`; the licence is
also in the font files' metadata). Magisk is free software under the GNU General Public License v3.0, by John Wu and its contributors; the zip carries its official, unmodified APK, and its source for that version is at https://github.com/topjohnwu/Magisk/tree/v31.1. Fraunces, Newsreader, Manrope, Doto, Outfit and Space Grotesk are under the SIL Open Font License 1.1 (`aetheros/fonts/OFL-Fraunces.txt`, `OFL-Newsreader.txt`, `OFL-Manrope.txt`, `OFL-Doto.txt`, `OFL-Outfit.txt`, `OFL-SpaceGrotesk.txt`; from github.com/google/fonts); `Doto.ttf` is Doto with its roundness axis set to 100 (round dots; fontTools instancer), its weight axis kept.
Lawnchair is free software under the GNU
GPL 3.0; its source for the preinstalled version is the `v15.0.0-beta3.0` tag
of <https://github.com/LawnchairLauncher/lawnchair>.

aetherOS collects nothing. The only statistics on the phone are LineageOS'
own: if *Help improve LineageOS* (shown as "Send anonymous statistics to the
project aetherOS is based on") is on in the setup wizard or in Settings >
System > Privacy, the phone sends LineageOS a hashed device id, the device
name, the build version, the country and the carrier, at most once a day
(`lineagestats/ReportingServiceManager.java`). LineageOS'
privacy policy: <https://lineageos.org/legal>. Turn it off in the setup wizard
or in Settings at any time.

## Kernel control without Magisk

A clean aetherOS install has no `su`. Two options for the app:

1. Keep root (Magisk) as today: no system change, works now.
2. Root-free: the app (platform-signed or privileged) sets `persist.aether.*`
   properties and `init` writes the sysfs nodes on `on property:` triggers.
   Needs a property context and an allow rule added to the system_ext
   SELinux CIL; `init` then recompiles the policy at boot because the
   precompiled hash no longer matches. Planned for a later version.

## Platform key

Android gives an app the platform's `signature` permissions only if it is signed
with the framework's certificate (`framework-res.apk`). LineageOS signs the
framework and its platform apps with its own key, which aetherOS does not have,
so a changed SystemUI or Settings could not be installed in their place. The
build therefore signs the whole platform again with aetherOS' own key
(`$KEYS/platform.pk8`, made on the first run like the other keys; **keep it**):

- `aetheros/tools/resign_platform.py` finds every APK of system, system_ext and
  product signed with LineageOS' platform certificate (its SHA-256 is pinned in
  `build.sh`; a LineageOS build with another one stops the build) and signs it
  with the aetherOS key: same schemes (v3 only, as LineageOS'), ZIP entries
  untouched (`--alignment-preserved`, checked entry by entry), new signature
  verified. On lineage-24.0-20261226: 71 APKs (43 system, 25 system_ext, 3
  product): the framework, lineage-sdk, SystemUI, Settings, the phone stack,
  Updater, LineageParts, the setup wizard and the rest of the platform set.
  Preopted code (odex/vdex) stays valid: it is tied to the dex files, not the
  signature.
- Left with LineageOS' certificate, because they cannot be signed again without
  rebuilding their container: three apps inside APEXes (PermissionController,
  DeviceLockController, OnDevicePersonalization; Mainline modules that Google
  signs with its own keys on its phones, so they need no platform signature:
  PermissionController's signature permissions come through its `installer`,
  `privileged`, `role` and `preinstalled` flags) and two Qualcomm apps on vendor
  (CACertService, TimeService). The build stops if one of them has a
  `sharedUserId`: Android stops at boot when the members of a shared user have
  different signatures (`ReconcilePackageUtils`, lineage-24.0). Every
  platform-signed shared user (system, phone, systemui, shell, se, emergency) is
  entirely on the re-signed partitions.
- SELinux: `plat_mac_permissions.xml` maps LineageOS' platform certificate to
  seinfo `platform` (so platform apps run in `platform_app`/`system_app`). The
  same entry is added for aetherOS' certificate; LineageOS' stays, as do
  `vendor_mac_permissions.xml`'s, so the apps above keep their domain
  (`aetheros/tools/mac_permissions.py`).
- Updating from an earlier aetherOS or from LineageOS without wiping: when a
  system app's signature changes in an update, Android takes the new one and
  keeps the app's data ("System package … signature changed; retaining data.",
  `ReconcilePackageUtils`), shared users included, as long as all their members
  agree within one boot. Not yet tried on the phone: have a backup, and if it does
  not boot, Format Data.

## SystemUI code changes

With the platform key, SystemUI itself can be changed. `aetheros/systemui`:

- `patches.py`: the changes, as exact smali text replacements; each must match
  exactly once, so a new LineageOS SystemUI stops the build until they are looked
  at again. Now: the Quick Settings brightness slider as a thick ColorOS-like
  pill (`BrightnessSliderDimensions.Default`, `InternalDimensions` of
  `brightness/ui/compose/BrightnessSlider.kt`: track 40 → 52 dp, no thin handle,
  no gap between the filled part and the rest, track corners 12 → 26 dp, frame
  corners 24 → 32 dp). The lock screen clock in weight 700 (`FlexClockController`,
  500 → 700). The clock's typeface from `ClockFont.typeface` in place of
  `Typeface.create` (`DefaultClockProvider`'s lazy `FLEX_TYPEFACE`). A long press
  on the lock screen opens the wallpaper and style editor straight away
  (`KeyguardTouchHandlingInteractor.onLongPress` sets `_shouldOpenSettings`, which
  `KeyguardSettingsViewBinder` answers with `navigateToLockScreenSettings`, in
  place of `_isMenuVisible`, the small "Customize" pill). The media player's
  background artwork blurred 28 dp and refracted at the card's edge, liquid glass
  (`Glass.artwork`, called where `MediaControlPanel` binds the artwork;
  `RenderEffect`, so text and buttons stay sharp). Notification cards get a thin
  glass rim (`Glass.rim`, after `NotificationBackgroundView.onDraw` draws the
  card). See [Glass](#glass). The Now Bar added to the lock screen (`KeyguardRootView`'s constructor
  calls `NowBar.attach`).
- `java/`: classes written in Java (`JAVA` in `patches.py`), compiled by the build
  against the SDK's `android.jar` (javac, d8 `--min-api 34`, baksmali) and added
  like the smali ones. `NowBar`: a frosted glass pill on the lock screen, as
  One UI 7's Now Bar, for what is going on now: media playing (cover, title,
  artist, a play/pause button; from `MediaSessionManager`, which SystemUI may
  read), then charging (level as a fill across the pill), then paused media;
  hidden with nothing to show, with the screen off (always-on display) and in
  landscape. It sits 40 dp above the lock screen's indication text (r8q's overlay
  puts that 180 dp from the bottom, above the fingerprint sensor under the
  screen). Glass: the lock screen wallpaper under the pill, blurred and refracted
  (see [Glass](#glass)); with a live wallpaper, Android's own window blur behind
  the pill (`ViewRootImpl.createBackgroundBlurDrawable`, 24 dp, by reflection;
  its alpha follows the lock screen's fade) under 22 % white; without either, the
  plain translucent pill. It is a full-size, non-clickable frame with its
  own view id (ConstraintSet needs one); only the play/pause button takes
  touches. Every error is logged (`aetherOS`) and hides the pill. Not in it:
  timers, calls and navigation (they need the notification listener).
- `smali/`: classes that are added (`ADD` in `patches.py`; the build stops if the
  class already exists). `com/android/systemui/aetheros/ClockFont`: reads
  `Settings.Secure` `aetheros_clock_font`; a file name of `[A-Za-z0-9_-]{1,64}.ttf`
  that exists in `/product/fonts` is loaded with `Typeface.Builder(File)`; anything
  else, or any error, gives `Typeface.create(family, style)` as before.
- The shade header clock (with the shade pulled down) is 3.2 times the 14 sp
  status bar clock instead of 2.57 (`qqs_expand_clock_scale`, SystemUI overlay).
  The Wi-Fi, Bluetooth and mobile data tiles are already the wide ones in
  Android 17's Quick Settings (`quick_settings_large_tiles_default_split`), so
  they are unchanged.
- `build_systemui.py`: baksmali, patch, smali (Google's smali 3.0.10, with its
  dependencies pinned by SHA-256 in `smali.deps`), read back, same class count;
  only `classes*.dex` change, every other APK entry is copied byte for byte
  (checked); zipalign, v3 signature with the platform key, verified.
- Shipped as a Magisk module, not in system_ext, so it can be undone from the
  phone: `/data/adb/modules/aetheros-systemui` (`system/system_ext/priv-app/SystemUI`,
  `.replace`), installed by the zip after Magisk (`aetheros/magisk/flash.sh`,
  which first removes the previous build's) or, when it cannot, at the first
  boot (see [aetherOS' Magisk modules](#aetheros-magisk-modules)). Off switch: the module in the Magisk
  app. It turns itself off (Magisk's `disable` flag) when the system fingerprint
  is not the build's, when three boots in a row did not reach a stable SystemUI,
  or when SystemUI restarts three times within two minutes of boot (then it
  reboots once, into LineageOS' SystemUI). Log: `/data/adb/aetheros/systemui-guard.log`.
- Not tested on the phone yet.

## aetherOS' Magisk modules

Three, installed by default: `aetheros-systemui` (SystemUI above),
`aetheros-lawnchair` (Lawnchair launch animation) and `aetheros-liquidglass`
(dialogs and menus, see [Glass](#glass)). Each is built for one aetherOS build:
it turns itself off on any other (`aetherosFingerprint` in its `module.prop`).

The zip installs them in recovery only when `/data/adb` is there and readable
(Magisk's `check_data`): not after Format Data (the directory does not exist
yet), nor when recovery cannot decrypt `/data`. The first build (20261231-2205)
and 20270101-1721 skipped them then without a word, and the Magisk app too.
Since then:

- `/product/etc/aetheros/` holds the modules, the Magisk APK and the build id.
- `flash.sh` runs Magisk's `boot_patch.sh` itself (as Magisk's `install_magisk`
  does) and, before flashing, adds `aetheros-setup.rc` and `aetheros-setup.sh` to
  the ramdisk's `overlay.d`, Magisk's documented way to add init scripts
  (docs/guides.md, Root Directory Overlay System). magiskinit writes them into
  init.rc ahead of Magisk's own rc (`native/src/init/rootdir.cpp`), in Magisk's
  SELinux domain.
- At `post-fs-data`, before Magisk loads its modules, `aetheros-setup.sh`
  installs every module of this build that is not there (`/data/adb/modules`),
  so they are active at that same boot. At `boot_completed` it installs the
  Magisk app if missing. Once per build: a module or the app removed by hand
  stays removed until the next build. Log: `/data/adb/aetheros/setup.log`.
- Each module zip carries Magisk's module installer (`META-INF`, from the APK's
  `module_installer.sh`), so it can also be installed from the Magisk app
  (Modules → Install from storage).

Only a boot with Magisk runs it: if Magisk could not be installed, nothing of
this runs and aetherOS stays without root and modules.

## Not changed

Vendor and its blobs, odm, the ramdisk, firmware, thermal and voltage
limits, SELinux enforcing (the policy itself; only `plat_mac_permissions.xml`
gets one entry, see [Platform key](#platform-key)), the recovery's code.
system_ext changes only by the platform re-signing (the changed SystemUI is a
Magisk module on /data, see [SystemUI code changes](#systemui-code-changes)). dtbo: aetherKernel's is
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
| `system.new.dat.br`, `system.transfer.list` | `/system/build.prop`: `ro.build.date`, `ro.build.date.utc` = build time; `/system/etc/security/otacerts.zip` + aetherOS release certificate; hashtree regenerated |
| `product.new.dat.br`, `product.transfer.list` | `/etc/build.prop` (4 props), 13 overlays, `/etc/fonts_customization.xml` and Inter in `/fonts`, `/app/Lawnchair`, `/etc/preferred-apps/aetheros-home.xml`, 4 fingerprint overlays, boot (light and dark) and shutdown animations, `/app/AetherKernelManager`; hashtree regenerated (no FEC; vbmeta has verification disabled) |
| `boot.img` | aetherKernel Image + DTB; AVB hash footer regenerated with LineageOS' salt and props |
| `updater-script` | 5 `ui_print` lines |
| `META-INF/com/android/metadata`, `metadata.pb` | `post-timestamp` = build time; `ota-property-files` recomputed for the new zip |
| archive comment | whole-file signature (aetherOS release key), the format of AOSP's `signapk -w` |
| `system_ext.new.dat.br`, `system_ext.transfer.list` | platform APKs re-signed ([Platform key](#platform-key)); hashtree regenerated |
| everything else | byte-identical to LineageOS' zip |

About phone shows "aetherOS version: 27 Río de Janeiro (<build id>)"; the
Updater header "aetherOS 27 Río de Janeiro".

## Glass

LineageOS 24 already has SurfaceFlinger's real background blur on for this
phone (`ro.surface_flinger.supports_background_blur=1` in vendor) and Android's
blur design (`config_enableBlurExpansion`, app-launch blur, translucent power
menu). SystemUI paints the shade / Quick Settings panel with
`ShadeColors.shadePanel()`: `shade_panel_fg` over `shade_panel_bg` over
`shade_panel_scrim`, all framework colours. `AetherOSGlassOverlay` keeps their
colours and lowers their alpha (fg 0.32 → 0.20, bg 0.32 → 0.22, scrim 0.40 →
0.28, light and dark): the panel goes from about 72 % to about 55 % opaque, so
more of the blurred content shows through. Blur radius and GPU cost unchanged.

Liquid glass (refraction: content near a glass edge sampled from further in, as
a thick edge bends light, plus a specular rim lit from the top left) is one AGSL
runtime shader, in two copies: `aetheros/systemui/java/.../Glass.java` (SystemUI)
and `common/.../ui/ios/Glass.kt` (aetherSettings, Aether Kernel Manager).
`aetheros/systemui/check_agsl.py` compiles it with Skia (skia-python), the
engine that runs it on Android, and checks the copies are the same; build.sh
runs it when skia-python is installed. A shader can only refract pixels its own
window draws. What is behind a window (the shade's blur of the apps, a dialog's
background) is SurfaceFlinger's, which only blurs, and no API (checked on the
Android 17 SDK) lets a view read it; changing that means rebuilding
SurfaceFlinger from source. So it refracts:

| Where | What is refracted |
|---|---|
| Now Bar (lock screen) | the lock screen wallpaper under the pill (WallpaperManager, decoded off the main thread, centre-cropped as the lock screen shows it, box-blurred), tint 14 % white; window blur instead with a live wallpaper |
| Media player (shade) | its own artwork, blurred 28 dp, refracted at the card's 30 dp corners (`RenderEffect` chain) |
| aetherSettings, Aether Kernel Manager | every rounded `glass()` surface (tab bar, buttons, sheets, cards): the Haze-blurred page behind and, within the bezel (at most 14 dp), the content near the edge; edge-to-edge bars only blur |
| Notification cards | no refraction (the blur behind is SurfaceFlinger's): a thin glass rim, brighter at the top (`Glass.rim`) |
| Android's dialogs and menus, every app that uses them | no refraction: module `aetheros-liquidglass` (`aetheros/glass/build_module.py`), an overlay on framework-res: dialog background at 90 %, menus at 94 % with 16 dp corners, a sheen at the top and a thin rim. framework-res declares no overlayable resources, so a preinstalled overlay may change them. Turns itself off after three boots that did not complete. Apps with their own dialogs (AppCompat, Material, Compose) keep theirs |

## Still open

- Checked on the phone so far: it boots. Not yet checked there: About phone,
  the kernel version, the glass shade, Aether Kernel Manager, an update through
  the Updater.
- Settings homepage entry and Quick Settings tile for Aether Kernel Manager.
- Lineage Recovery keeps LineageOS' keys, so it asks before installing an
  aetherOS zip.
