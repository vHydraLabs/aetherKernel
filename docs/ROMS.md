# ROM compatibility

A kernel has to match the ROM's userspace and vendor side: the DTB/DTBO the
ROM's drivers were written against, the HAL ↔ driver interfaces, and features
the ROM's Android version expects from the kernel. No single kernel runs every
SM-G780G ROM, so Aether 27.0 is built four times, each time from the **same
kernel source the ROM family itself ships**, plus Aether's small changes.
All four go into **one zip**, `Aether-Kernel-27.0-RioDeJaneiro-SM-G780G.zip`,
together with the app; the installer flashes the one that matches the ROM:

| Kernel in the zip | For ROMs | Built from | Linux |
|---|---|---|---|
| `stock` | Samsung One UI 5.1 / Android 13 stock firmware, and custom ROMs that keep Samsung's own kernel on that firmware (debloated stock-based ROMs) | Samsung source `G780GXXS7EWH8` | 4.19.113 |
| `un1ca` | **UN1CA 3.x, One UI 8 / Android 16** (`ro.unica.version` set, SDK 36), and ROMs built with UN1CA that keep its kernel | [`UN1CA/kernel_samsung_sm8250`](https://github.com/UN1CA/kernel_samsung_sm8250) `sixteen` @ `86f2504e4af5` (release `20261007-164834`) | 4.19.325-cip136 |
| `los23` | **LineageOS 23.x (Android 16)** and AOSP ROMs that use LineageOS's r8q device trees and kernel | [`LineageOS/android_kernel_samsung_sm8250`](https://github.com/LineageOS/android_kernel_samsung_sm8250) `lineage-23.2` @ `50cffe6c51d9` | 4.19.325-cip136 |
| `los24` | **LineageOS 24.x (Android 17)** and AOSP ROMs on those trees | same repository, `lineage-24.0` @ `9ac73d6d2540` | 4.19.325-cip136 |

What Aether adds on top of each is the same everywhere: `/sys/kernel/aether/`
(now also `base`, the ROM family), the `-Aether-27.0` release string and BFQ
as an extra I/O scheduler. The `un1ca`, `los23` and `los24` kernels also have
the opt-in 720 MHz GPU level, off at every boot ([KERNEL.md](KERNEL.md#5-frequencies-governors-and-overclocking)). Each ROM family's own configuration is kept
as-is, including things its userspace depends on: UN1CA's uname spoof for
the Android 16 BPF loader, LineageOS's FUSE-BPF on 24.x, and the touchscreen
driver changes that differ between the LineageOS branches. The cip targets
also ship the DTB and DTBO built from the same source, as UN1CA and LineageOS
do themselves, so kernel and device tree always match.

## How the installer decides

The zip reads the installed ROM's `system/build.prop` in recovery and picks the
kernel for that family:

| `ro.unica.version` | `ro.build.version.oneui` or `ro.build.PDA` | `ro.build.version.sdk` | Family |
|---|---|---|---|
| set | – | 36 | `un1ca` |
| unset | set | 33 | `stock` |
| unset | unset | 36 | `los23` |
| unset | unset | 37 | `los24` |
| anything else | | | refused |

`ro.unica.version` is the property UN1CA's build scripts write into
`system/build.prop`; the One UI markers are Samsung's. Any other ROM stops
with "This ROM is not one Aether 27.0 supports", before anything is written (a zip built with only some
targets says which family is missing instead). Before flashing it saves `boot`
(and `dtbo` for the cip kernels) to `/sdcard/AetherKernel/backup/`; the
restore zip puts both back. Then it installs the app (see [RECOVERY.md](RECOVERY.md#install)).

## Not supported, and why

* **Raito ROM (One UI 9 / Android 17).** Its README states it works only with
  its own kernel (`YatogamiRaito/s20fe-kernel`): Rust binder replaces the C
  binder, the Android 17 BPF loader needs a kernel that reports ≥ 5.10, and
  its RAM Plus/zram and Chromium sandbox fixes live in that kernel. It also
  runs its GPU at 750 MHz; Aether's opt-in step stops at 720 MHz. The installer
  refuses it (One UI with SDK 37).
* **One UI 6 / 7 ports (SDK 34/35) and older UN1CA releases.** Their kernels
  predate the sources above; not built, refused.
* **LineageOS 22.x and older AOSP (SDK ≤ 35).** Refused; the 23.x kernel was
  not checked against their HALs.
* **ROMs that ship their own heavily modified kernel** (KernelSU-integrated
  builds etc.): installing Aether replaces that kernel and drops whatever it
  added, for example built-in KernelSU root. Root with Magisk (it lives in the
  ramdisk, which Aether keeps) is unaffected.
* **Other models** (SM-G780F Exynos, SM-G781B/N, SM-G7810, US variants):
  always refused.

## Testing status

All four kernels compile from the pinned sources with the checks in
`build.sh` (config fragment applied, thermal/LMh/TSENS/SELinux present, r8q
audio config, no loadable modules, exact release string). **None has been
booted on a phone** for this release. Flash with the backup in place and
keep the ROM zip (or Odin firmware) at hand; see [RECOVERY.md](RECOVERY.md).
