# Flashing, recovery and rollback

## Before you start

* Phone: **SM-G780G** only. Check *Settings → About phone → Model*.
* Firmware: latest Android 13 (One UI 5.1) for SM-G780G. The kernel source is
  `G780GXXS7EWH8` (bootloader rev. 7). Later Android 13 builds are expected
  to work because the vendor drivers are built into this kernel, but that has
  not been tested; check `ro.build.PDA` and keep the stock `boot.img` of your
  build at hand.
* Bootloader unlocked, custom recovery (TWRP) or Magisk + a kernel flasher app
  (e.g. one that runs AnyKernel3 zips). Unlocking wipes the phone and trips Knox
  permanently (Samsung Pay, Secure Folder stop working); that is Samsung's
  policy, not something this kernel can change.
* Download the **full stock firmware for your exact build** (the `AP` file
  contains `boot.img`) and keep Odin at hand. This is the guaranteed way back.

## Install

1. Copy `Aether-Kernel-27.0-RioDeJaneiro-SM-G780G.zip` and
   `Aether-Kernel-Restore-SM-G780G.zip` to the phone.
2. Flash the Aether zip in TWRP (or a kernel flasher app with root).
   The installer:
   * aborts unless the model is SM-G780G and the bootloader is a G780G build;
   * **backs up the current boot partition** to
     `/sdcard/AetherKernel/backup/boot-YYYYMMDD-HHMMSS.img`, and aborts if it cannot;
   * replaces only the kernel; Magisk in the ramdisk, the DTB and DTBO are kept.
3. Reboot. Check: `uname -r` shows `4.19.113-Aether-27.0`, and
   `cat /sys/kernel/aether/name` prints the kernel name. The app's Home screen
   says "Aether Kernel detected".

## Roll back

From easiest to most robust:

1. **Restore zip** – flash `Aether-Kernel-Restore-SM-G780G.zip` in TWRP. It
   writes the newest backup from `/sdcard/AetherKernel/backup/` back to `boot`
   after checking the model and that the backup size matches the partition.
2. **TWRP** – *Install → Install Image →* pick the backup `.img` → *Boot*.
3. **Odin** – extract `boot.img.lz4` from the stock `AP` tar, decompress it
   (`lz4 -d boot.img.lz4 boot.img`), pack it as `tar -H ustar -c boot.img > boot.tar`,
   load it in the **AP** slot and flash. Re-patch with Magisk afterwards if you use it.
4. **Full firmware** – flash the complete stock firmware with Odin (BL, AP, CP, CSC;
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
