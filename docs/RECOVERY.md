# Flashing, recovery and rollback

## Before you start

* Phone: **SM-G780G** only. Check *Settings → About phone → Model*.
* Pick the zip for your ROM ([ROMS.md](ROMS.md)): `-stock`, `-un1ca`, `-los23` or
  `-los24`. The installer reads the installed ROM and refuses the wrong zip, so
  flash the kernel **after** the ROM, never before it in the same session.
* `stock`: latest Android 13 (One UI 5.1) firmware for SM-G780G. The kernel source is
  `G780GXXS7EWH8` (bootloader rev. 7). Later Android 13 builds are expected
  to work because the vendor drivers are built into this kernel, but that has
  not been tested. UN1CA and LineageOS: the firmware/bootloader their own
  instructions require (UN1CA: at least `G780GXXU3DVK5`).
* Bootloader unlocked, custom recovery (TWRP) or Magisk + a kernel flasher app
  (e.g. one that runs AnyKernel3 zips). Unlocking wipes the phone and trips Knox
  permanently (Samsung Pay, Secure Folder stop working); that is Samsung's
  policy, not something this kernel can change.
* Keep a way back that does not depend on Aether: for stock, the **full stock
  firmware for your exact build** and Odin; for a custom ROM, **the ROM zip**
  (it contains `boot.img` and `dtbo.img`; UN1CA's kernel is also published as
  `boot.img`/`dtbo.img` on its kernel repository's releases).

## Install

1. Copy `Aether-Kernel-27.0-RioDeJaneiro-SM-G780G-<target>.zip` and
   `Aether-Kernel-Restore-SM-G780G.zip` to the phone.
2. Flash the Aether zip in TWRP (or a kernel flasher app with root).
   The installer:
   * aborts unless the model is SM-G780G and the bootloader is a G780G build;
   * aborts unless the installed ROM is the family the zip was built for;
   * **backs up the current boot partition** (and for the `un1ca`/`los23`/`los24`
     zips also `dtbo`) to `/sdcard/AetherKernel/backup/boot-YYYYMMDD-HHMMSS.img`
     (`dtbo-…img`), and aborts if it cannot;
   * `stock`: replaces only the kernel; Magisk in the ramdisk, the DTB and DTBO are kept.
     Others: replaces the kernel, the DTB inside `boot` and the `dtbo` partition with
     the ones built from the same source; the ramdisk (Magisk) is kept.
3. Reboot. Check: `uname -r` shows `4.19.113-Aether-27.0` (stock) or
   `4.19.325-cip136-st20-Aether-27.0` (others), and `cat /sys/kernel/aether/base`
   names the ROM family. The app's Home screen says "Aether Kernel detected".

## Roll back

From easiest to most robust:

1. **Restore zip** – flash `Aether-Kernel-Restore-SM-G780G.zip` in TWRP. It
   writes the newest `boot` backup from `/sdcard/AetherKernel/backup/` back, plus
   the `dtbo` backup made in the same run if there is one, after checking the model
   and that each backup's size matches its partition.
2. **TWRP** – *Install → Install Image →* pick the backup `.img` → *Boot*
   (and the `dtbo-…img` of the same time → *DTBO*, if present).
3. **Custom ROM** – flash the ROM's own `boot.img` and `dtbo.img` (or dirty-flash the
   ROM zip). Re-patch with Magisk afterwards if you use it.
4. **Odin (stock)** – extract `boot.img.lz4` from the stock `AP` tar, decompress it
   (`lz4 -d boot.img.lz4 boot.img`), pack it as `tar -H ustar -c boot.img > boot.tar`,
   load it in the **AP** slot and flash. Re-patch with Magisk afterwards if you use it.
5. **Full firmware** – flash the complete stock firmware with Odin (BL, AP, CP, CSC;
   use `HOME_CSC` to keep data).

## Touch or wireless charging firmware

This kernel does not contain the touch (STM/Zinitix) or wireless-charger
(MFC) firmware images; Samsung does not publish them. The drivers then leave
the firmware on the controllers as it is, so flashing Aether never updates or
downgrades it. If touch stops working after flashing, roll back with option 1
or 2 below. The stock kernel contains the images, and at boot it updates a
controller whose firmware is older than its built-in image.

## If the phone does not boot

* Hold **Volume Down + Power** ~10 s to force a reboot, then immediately
  **Volume Up + Power** (with USB connected for some setups) to enter recovery,
  and use options 1 or 2 above.
* For download mode (Odin): power off, hold **Volume Up + Volume Down** and plug
  in USB. Use option 3.

## App settings

Nothing the app does survives a reboot unless *Apply at boot* is on. If a
setting misbehaves: *Profiles → Restore stock settings*, or simply reboot.
If a boot-time apply ever fails to finish, the app turns *Apply at boot* off on
the next boot by itself.
