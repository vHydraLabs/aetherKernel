# Changelog

## aetherOS 27 – Río de Janeiro (2026-12-30)

### Next build
- Blur behind the shade, recents and dialogs (Android's cross-window blur,
  now turned on; off in battery saver; switch in aetherSettings).
- Notifications as separate, fully round cards with 8 dp between them.
- Volume panel: wider and taller pill slider.
- AMOLED shade (optional, aetherSettings): pure black, opaque shade in dark mode.
- Accent colour presets in aetherSettings: Blanco, Grafito, Azul Río, Verde
  mar, Arena or from the wallpaper.
- Recovery: aetherOS logo, fastbootd screen and busy animation.
- Aether Kernel Manager, new Apps tab: kernel profile and 60/120 Hz per app
  (app watcher, an accessibility service that only learns which app is in
  front), game mode (Do not disturb, no pop-ups, up to 120 Hz, Gaming
  profile), FPS meter.
- Quick Settings tiles: kernel profile, game mode, FPS meter; charge limit
  (aetherSettings).
- Statistics: battery capacity from the fuel gauge, temperature history,
  wake locks held now, CPU time at every frequency.
- Updater: "Recent changes" opens aetheros/ota/NOVEDADES.md (Spanish).
- LineageOS' teal in Updater, the setup wizard and Calendar replaced by the
  accent colour.
- Lock screen: flashlight and camera shortcuts, changeable in Wallpaper & style.
- Frosted glass: Quick Settings tiles and notification cards in white glass
  over a stronger shade blur (48 dp).
- Settings and the system settings apps: neutral light grey pages with white
  cards by day, black pages with dark grey cards at night.
- Lock screen: bigger (230 dp) bold clock; a long press opens aetherSettings'
  editor (wallpapers as cards, gallery photo, clock font, lock/home/both).
  The clock font applies at once (SystemUI reads Settings.Secure
  aetheros_clock_font). New clock fonts: Outfit and Space Grotesk (SIL OFL).
- The whole platform (framework, SystemUI, Settings and the other platform
  apps, 71 APKs) is signed with aetherOS' own platform key instead of
  LineageOS', so SystemUI and Settings can be changed beyond overlays.
  Updating without a wipe should work (Android keeps the data of system apps
  whose signature changed); if it does not boot, Format Data.
- New boot animation: "aetherOS" melts into two white dots that circle each
  other while the phone starts; at the end they become four, run together into
  a glowing square that fills the screen with white, then the lock screen. New
  shutdown animation with the same dots.
- SystemUI code changes, as a Magisk module that turns itself off after
  repeated crashes: ColorOS-style thick pill brightness slider in Quick Settings.
- Now Bar on the lock screen: a frosted glass pill with the music playing
  (cover, title, play/pause) or the charge level.
- Media player in frosted glass (blurred cover behind it).
- Liquid glass (refraction and a light rim, one AGSL shader): the Now Bar
  refracts the lock screen wallpaper, the media player its cover, and every
  glass surface of aetherSettings and Aether Kernel Manager the page behind.
  Notification cards get a glass rim.
- New Magisk module aetheros-liquidglass, installed by default: Android's own
  dialogs and menus in glass, in every app that uses them.
- Lawnchair removed (with its animation module): LineageOS' own launcher is
  the home app again, with aetherOS' spring launch and close motion and its
  home-screen blur. A phone still on Lawnchair goes back to it once and the
  Lawnchair left in /data is uninstalled.
- Software update page: aetherOS' picture at the top, over the version chips,
  and iOS 26 blue buttons (check for updates, download/install, changelog).
- aetherKernel removed: boot and dtbo are LineageOS' own, with LineageOS'
  kernel (open source, built for this nightly). Aether Kernel Manager works
  with it through the standard kernel interfaces and shows only what that
  kernel has (no GPU overclock, no bfq).
- Fix: aetherOS' Magisk modules and the Magisk app were skipped without a word
  when recovery could not reach /data/adb (after Format Data, or with /data
  encrypted). The boot image now carries aetherOS setup (Magisk's overlay.d),
  which installs them at the first boot from /product/etc/aetheros, before
  Magisk loads its modules. The module zips can also be installed from the
  Magisk app.
- Bigger clock in the shade header (3.2x).
- Not tested on the phone yet.

### Build 20261231-2205
- Hidden apps: the code is now `*code#` (then press call) instead of
  `*#*#code#*#*`. That call does not go out: aetherSettings cancels it before
  it reaches the carrier. Other numbers and the carrier's codes work as before.
  Open aetherSettings once after updating so it takes the call redirection
  role (it does so by itself).
- New app icons: frosted glass symbols on gradient squircles, for Phone,
  Messages, Contacts, Camera, Gallery, Music, Files, Clock, Calendar,
  Calculator, Browser, Recorder, Settings, Aether Kernel Manager and
  aetherSettings. After an update without Format Data, Lawnchair can keep
  showing the old icons from its icon cache (not tested on the phone).

### Build 20261231-2027
- Fonts in aetherSettings: Manrope for the system font, Doto (dot matrix,
  round dots) for the lock screen clock. Both SIL Open Font License.
- Removed: AOD con sujeto and the fingerprint icon styles. On the phone the
  AOD did not look as set up, and on the lock screen the photo showed small
  on a black background. After the update the lock screen goes back to the
  normal wallpaper and LineageOS' fingerprint icon. aetherSettings no longer
  carries ONNX Runtime and the cut-out model: 2 MB instead of 43 MB.
- Charge limit in aetherSettings: no limit, 80, 85 or 90 %, with the battery
  driver's own control (stops at the limit, charges again 2 % below), kept
  across reboots. Needs root.
- Private DNS in aetherSettings: Automático, Desactivado, AdGuard or Quad9
  (Android's DNS over TLS setting). Needs root.
- Fixed: aetherSettings, Estilo de huella and AOD con sujeto crashed the app
  ("Unable to find explicit activity class"). Android kept the parsed
  manifest of the previous Aether Kernel Manager, because every aetherOS
  build carried LineageOS' system fingerprint; each build now has its own
  (`ro.system.build.fingerprint` ends in `.aetheros.<build>`), so the first
  boot after an update reads the apps again, as after any system update.
- aetherSettings is its own app now (`dev.aether.settings`, a system app
  with no launcher icon), opened from its entry on the Settings home page.
  Aether Kernel Manager is only the kernel manager again (its System tab no
  longer links fonts, fingerprint style or AOD) and is 2.4 MB instead of 43 MB.
  Moving over: set the hidden-apps code again (the hidden apps stay hidden
  until then). Font choices are kept.
- Fixed: updates from Settings > System > aetherOS updates failed in Lineage
  Recovery with *Error* (the recovery only accepted LineageOS' keys, and an
  automatic install cannot ask "install anyway"). The zip now flashes the
  aetherOS recovery: LineageOS' own recovery, which also accepts the aetherOS
  release key. This build has to be installed by hand once (sideload, *Yes*
  to "install anyway"); later updates install from Settings.
- Quick Settings: round toggles, on and off (wide tiles are pills, icon-only
  tiles circles), like the look of ColorOS 17's control center; round icon
  backgrounds.
- AMOLED dark mode in Settings, LineageParts and Advanced display: the page
  backgrounds are pure black at night.

### Build 20261231-1745
- Lawnchair 15 Beta 3 preinstalled (the official APK, unmodified) and the
  default home app on a new install; a phone that already has one keeps it.
- Fingerprint icon styles for the lock screen: Remolino, Burbuja, Polvo de
  estrellas, Halo (still images, white), or LineageOS'. Chosen in Settings >
  aetherSettings > Estilo de huella, or in Aether Kernel Manager > System;
  needs root.
- AOD with the subject of your photo: choose a photo in Settings >
  aetherSettings > AOD con sujeto; the subject is cut out on the phone (no
  network) and, with Always-on Display on, it is all the AOD shows besides
  the clock and notifications.
- Hidden apps: aetherSettings > Ocultar apps sets a code; dial
  *#*#<code>#*#* in the Phone app to see the hidden apps, hide more, or open
  one (it hides again when the screen turns off). Needs root.
- Root out of the box: the zip installs Magisk 31.1 (the latest stable,
  official and unmodified) after the system; the Magisk app installs itself
  at the first boot. Every aetherOS update installs it again. If Magisk fails
  to install, aetherOS is installed anyway, without root.
- aetherSettings, a new entry on the Settings home page: clock font (lock
  screen and AOD) and system font, each Inter, Fraunces or Newsreader;
  applied at the next reboot, needs root (Magisk or KernelSU).
- The aetherOS sounds of build 1826 are removed: LineageOS' default ringtone,
  notification and alarm sounds are back. Phones that picked one of them fall
  back to the default sound.

### Build 20261230-1826
- Setup wizard: pure black background in dark mode (AMOLED); the greetings
  move slower (about 2 s each, 20.5 s loop instead of 11.7 s).
- System font: Inter everywhere (Settings, notifications, Quick Settings,
  clock and apps' default text) instead of Google Sans Flex and Roboto.
- New default sounds made for aetherOS: Copacabana (ringtone), Arpoador
  (notification), Amanhecer (alarm). LineageOS' sounds remain selectable.

### Build 20261230-1757
- App icons are rounded squares (a superellipse, like iOS) instead of
  LineageOS' circles, in the launcher and the rest of the system.
- Launcher icons another 10 % bigger: 1.232 times LineageOS' size (5x5 grid:
  56 -> 69 dp).

### Build 20261230-1733
- Updates: `ro.build.date.utc` is also set in `/product/etc/build.prop`, which
  Android loads last. Builds 1600 and 1708 changed it only in `/system`, so the
  phone kept LineageOS' date and the Updater listed builds that were already
  installed. Phones on those builds: flash this one from TWRP or the Updater.
- Wallpaper: the aetherOS wallpaper is now the default on the phone (the first
  build had it in one screen density only, and the phone used LineageOS' one).
- No LineageOS name or logo on screen: texts in every language, logos redrawn
  as "aether" or the aether mark, About phone shows "27 Río de Janeiro (build)".
  The statistics option says plainly that it reports to LineageOS.
- Animations: boot ends with "aether" turning white and fading out; a shutdown
  and reboot animation; the setup wizard greets in seven languages, then shows
  "aether" with a light sweeping across it. White and grey only.
- Launcher: spring curves for opening and closing apps, icons 12 % bigger.
- Not yet checked on the phone.

Build 20261230-1600 boots on an SM-G780G (installed from TWRP after Format
Data, coming from UN1CA). Features one by one are still being checked.


- `aetheros/build.sh` turns the official LineageOS 24 nightly for r8q into
  aetherOS: names in every language, "aether" boot animation, Copacabana
  wallpaper, Aether Kernel Manager as a system app, aetherKernel in boot.
  See docs/AETHEROS.md.
- Glass shade: `AetherOSGlassOverlay` lowers the alpha of the shade / Quick
  Settings panel colours (about 72 % to 55 % opaque) over the real blur that
  LineageOS already runs. Frosted glass, not refraction: refraction needs
  changes to SystemUI's code, which is signed with LineageOS' platform key.
- Updates: the zip is signed with an aetherOS release key, `/system` trusts it
  (`otacerts.zip`) and carries the aetherOS build time, and
  `aetheros/release.sh` publishes a build as a GitHub release and adds it to
  `aetheros/ota/r8q.json`, the feed of Settings > System > aetherOS updates.

## 27.0 – Rio de Janeiro (2026-12-29)

First release.

### One zip, one build script
- `Aether-Kernel-27.0-RioDeJaneiro-SM-G780G.zip` contains all four kernels
  (xz-compressed) and the app. It detects the ROM, flashes the matching kernel
  and installs Aether Kernel Manager as a Magisk/KernelSU module, with a copy in
  `/sdcard/AetherKernel/`.
- `./build.sh` at the repository root builds the app, the four kernels and the zip.
- Installer fix: the zip set AnyKernel3's boot variables in lower case
  (`block=boot`), which the pinned AnyKernel3 does not read, so every install
  stopped with "Unable to determine partition" before touching the phone. They
  are now `BLOCK`, `IS_SLOT_DEVICE`... It also ended with status 1 when no note
  was printed. Both found by running the real `ak3-core.sh` against fake
  partitions; earlier tests had replaced it.
- New installer screen: a plain-ASCII panel (device, ROM, Android, kernel, GPU
  OC) and a checklist (backup, kernel/DTB, dtbo, app), in English, driving
  TWRP's progress bar. AnyKernel3's own banner and "Installing..." lines are
  removed from the screen; its copyright stays in the scripts and `LICENSE`.
- The installer stops before writing if the boot image has no DTB section,
  instead of leaving the un1ca/los kernel with the old DTB.

### GPU overclock (opt-in)
- `un1ca`/`los23`/`los24`: a 720 MHz Adreno 650 level at RPMh TURBO on 670 MHz
  speed bins (1/2/4), via the device tree. kgsl boots capped at 670 MHz
  (`aether,oc-pwrlevels`); the app's switch lifts the cap through `max_pwrlevel`.
  Thermal mitigation and LMh unchanged. `features` reports `gpu_oc`, `gpu_oc_hz`.
- No CPU overclock (impossible on SM8250's firmware-owned LUT); no overclock on
  `stock` (Samsung's DTB is kept).

### ROM families
- Four kernels, one per ROM family, each from the kernel source that family ships
  ([docs/ROMS.md](docs/ROMS.md)): `stock` (Samsung One UI 5.1, 4.19.113), `un1ca`
  (UN1CA One UI 8 / Android 16), `los23` (LineageOS 23.x / Android 16) and `los24`
  (LineageOS 24.x / Android 17), the last three on 4.19.325-cip136-st20 with LLVM 20.
- The installer reads the installed ROM (`ro.unica.version`, One UI markers,
  `ro.build.version.sdk`) and refuses ROMs it does not support.
- `un1ca`/`los23`/`los24` ship the DTB and DTBO built from the same source; the
  installer backs up `dtbo` too and the restore zip puts it back.
- `/sys/kernel/aether/api` is 2, with the new `base` node naming the ROM family; the
  app shows it on the Kernel screen.
- Not supported: Raito ROM (needs its own Rust-binder kernel and a 750 MHz GPU
  level), One UI 6/7 ports, LineageOS ≤ 22.

### Kernel (stock target; the identity, BFQ and packaging items apply to all targets)
- Base: Samsung SM-G780G kernel source, firmware G780GXXS7EWH8
  (Linux 4.19.113, Android 13 / One UI 5.1), `vendor/r8q_eur_open_defconfig`.
- New: `/sys/kernel/aether/` read-only identity and feature interface (`CONFIG_AETHER_INFO`).
- New: kernel release `4.19.113-Aether-27.0`, builder `aether@rio-de-janeiro`.
- New: `CONFIG_CPU_FREQ_STAT` (per-cluster time in state).
- New: BFQ I/O scheduler available (default unchanged).
- New: LZ4 available for zram (default unchanged).
- Fixed (source repair): restored 13 netfilter files damaged when the source mirror
  was copied through a case-insensitive filesystem; removed two stray SCSI headers
  that broke the build.
- Fixed (link): `.bss.rtic` (holds `selinux_state`) is now kept inside the kernel image
  and zeroed with `.bss`; Samsung's script left it past `_end`.
- Fixed (link): genksyms CRC for `gsi_write_channel_scratch` (attribute placement only,
  identical code).
- Fixed (build): `stpcpy` backport for clang 14, `is_ib_init_succeed(void)`, `PROJECT_NAME=r8q`
  so the S20 FE audio configuration is used.
- Firmware: the four device firmware blobs missing from Samsung's source (wireless charger
  MFC, STM and Zinitix touch) are not embedded. The drivers then keep the firmware already
  on the controllers; this kernel never reflashes them.
- Changed: Samsung CFP (`CONFIG_CFP`, JOPP/ROPP) disabled — requires Samsung's unpublished compiler.
- Unchanged by design: CPU/GPU frequency tables and voltages on `stock`, boot
  governor, thermal/LMh configuration, RKP/KDP/DEFEX/SELinux.
- Packaging: AnyKernel3 zip with model + bootloader + ROM checks and mandatory boot
  (and dtbo) backup; separate restore zip.

### Aether Kernel Manager 27.0
- Dashboard, CPU, GPU, Profiles, Memory, Thermal and Kernel screens.
- iOS 26/27-style design: floating glass tab bar that shrinks on scroll, large
  titles with a glass top bar, inset grouped lists, iOS-like switch, segmented
  control and sliders, spring animations, clear↔tinted glass setting, light/dark.
  No Apple assets.
- GPU overclock switch (with confirmation), shown only on kernels and chips that
  have the level; profiles and restore switch it off.
- New launcher icon: the Aether mark over a blurred mountain.
- Root via a persistent `su` shell, batched reads, validated writes with read-back.
- Five profiles derived from the kernel's own tables; stock snapshot and restore;
  opt-in Apply at boot with a boot-loop guard.

### Not verified
- No on-device test was possible while preparing this release.
