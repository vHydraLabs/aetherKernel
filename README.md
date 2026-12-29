# Aether Kernel 27.0 – Rio de Janeiro

A custom kernel and companion app for the **Samsung Galaxy S20 FE 4G, SM-G780G**
(Snapdragon 865 / SM8250 "kona", board `r8q`). No other model is supported:
the installer, the restore zip and the app all check for `SM-G780G`.

| Part | Where |
|---|---|
| Kernel patches | [`kernel/patches/stock/`](kernel/patches/stock), [`kernel/patches/cip/`](kernel/patches/cip) |
| Kernel config fragments | [`kernel/config/stock.config`](kernel/config/stock.config), [`kernel/config/cip.config`](kernel/config/cip.config) |
| One build script (app + 4 kernels + zip) | [`build.sh`](build.sh) → [`kernel/build.sh`](kernel/build.sh) → [`kernel/package.sh`](kernel/package.sh); [`kernel/Dockerfile`](kernel/Dockerfile) |
| Flashable zip (AnyKernel3) script | [`kernel/anykernel/anykernel.sh`](kernel/anykernel/anykernel.sh) |
| Restore zip | [`kernel/restore/`](kernel/restore) |
| Aether Kernel Manager (Gradle project) | [`app/AetherKernelManager/`](app/AetherKernelManager) |
| Installable APK (also inside the zip) | [`dist/AetherKernelManager-27.0.apk`](dist) |
| Docs | **[ROM compatibility](docs/ROMS.md)** · [Kernel investigation](docs/KERNEL.md) · [Building](docs/BUILDING.md) · [Flashing & rollback](docs/RECOVERY.md) · [App](docs/APP.md) · [Changelog](CHANGELOG.md) |

## One zip for every supported ROM

`Aether-Kernel-27.0-RioDeJaneiro-SM-G780G.zip` carries four kernels. In recovery it
reads the installed ROM and flashes the matching one:

| Installed ROM | Kernel it flashes |
|---|---|
| Samsung stock One UI 5.1 (Android 13) or a ROM that keeps its kernel | `stock` – 4.19.113 |
| UN1CA 3.x, One UI 8 (Android 16) | `un1ca` – 4.19.325-cip136 + DTB/DTBO |
| LineageOS 23.x or an AOSP ROM on its r8q trees (Android 16) | `los23` – 4.19.325-cip136 + DTB/DTBO |
| LineageOS 24.x or an AOSP ROM on its r8q trees (Android 17) | `los24` – 4.19.325-cip136 + DTB/DTBO |

It also installs **Aether Kernel Manager**: as a Magisk/KernelSU module
(`/data/adb/modules/aether_manager`, a system app after the next boot) when a
root manager is set up, and always as a copy in `/sdcard/AetherKernel/` for a
manual install. Any other ROM is refused before anything is written. Details,
and the ROMs that are **not** supported (Raito ROM, One UI 6/7 ports, older
AOSP): [docs/ROMS.md](docs/ROMS.md).

## What Aether is, and is not

Aether is a **source-first** kernel: each zip is the kernel source its ROM
family already ships (Samsung's `G780GXXS7EWH8` for stock One UI 5.1; UN1CA's and
LineageOS's 4.19.325-cip136 trees for the others) with a small, auditable set of
changes. For the stock target:

* a kernel identity: `uname -r` = `4.19.113-Aether-27.0`, built by
  `aether@rio-de-janeiro`, and a read-only `/sys/kernel/aether/` interface;
* per-cluster CPU frequency statistics (`CONFIG_CPU_FREQ_STAT`);
* BFQ as an extra I/O scheduler choice, LZ4 as an extra zram compressor;
* Samsung's compiler-plugin CFI (JOPP/ROPP) turned off, because it needs
  Samsung's unpublished compiler (see [docs/KERNEL.md](docs/KERNEL.md#cfp)).

**Overclock.** The CPU cannot be overclocked on SM8250: its frequency/voltage
table lives in hardware programmed by signed firmware (`qcom-cpufreq-hw` LUT).
The GPU can, through the device tree. The `un1ca`, `los23` and `los24` kernels add
one **opt-in 720 MHz GPU level** (stock top: 670 MHz) on chips whose speed bin
has the 670 MHz table, at Qualcomm's own RPMh TURBO voltage level, which is the
next one up. It is **off at every boot** (kgsl starts capped at 670 MHz), is
switched on in the app (GPU → Overclock) and is switched off by every profile.
Thermal mitigation and LMh keep working unchanged. It is not validated by
Qualcomm or Samsung for your chip: see [docs/KERNEL.md](docs/KERNEL.md#5-frequencies-governors-and-overclocking).
The `stock` kernel keeps Samsung's DTB, so it has no overclock. Stock boot
governor and every thermal, LMh, voltage and Samsung security protection
(RKP, KDP, DEFEX, SELinux enforcing) are unchanged.

For the UN1CA and LineageOS targets the changes are the identity
(`4.19.325-cip136-st20-Aether-27.0`, `/sys/kernel/aether/`), BFQ and the opt-in GPU level; CPU_FREQ_STAT and
LZ4 are already on there, and Samsung's RKP/DEFEX are not part of those trees
(their projects removed them; Aether does not add or remove security features).

**Aether Kernel Manager** has an iOS 26/27-style interface: a floating
glass tab bar that shrinks while you scroll, large titles that hand over to a
glass top bar, inset grouped lists, springy switches, sliders and segmented
controls, and an adjustable clear↔tinted glass look ([docs/APP.md](docs/APP.md)).
Everything the app shows comes from a real kernel node that is probed at run
time; controls only appear when the node exists, and the app only writes values
the kernel itself lists as available.

## Status

| Deliverable | State |
|---|---|
| Source identified and inspected | Done ([details](docs/KERNEL.md)) |
| Kernel patches, config, build and packaging scripts | Done |
| Compiled kernels and the universal flashable zip | Built with `./build.sh` – [`dist/`](dist): `stock` (`4.19.113-Aether-27.0`), `un1ca`, `los23`, `los24` (`4.19.325-cip136-st20-Aether-27.0`) in one zip with the APK; checksums in `dist/SHA256SUMS` |
| App: Gradle project, unit tests (11/11 passing), release APK | Done |
| On-device testing | **Not done** – no SM-G780G was available. Test on your own device with a backup ready ([docs/RECOVERY.md](docs/RECOVERY.md)). The 720 MHz GPU level in particular is untested on real silicon. |

Quick start (one command builds the app, all four kernels and the zip; on a
Mac use `./build-mac.sh`, which runs the kernel build in Docker, see
[docs/BUILDING.md](docs/BUILDING.md#on-a-mac)):

```sh
./build.sh                       # needs the tools in docs/BUILDING.md, or:
docker build -t aether-kernel-build kernel/
docker run --rm -v "$PWD":/aether -w /aether/kernel aether-kernel-build ./build.sh all   # kernels + zip, with the APK already in dist/
# -> dist/Aether-Kernel-27.0-RioDeJaneiro-SM-G780G.zip, Aether-Kernel-Restore-SM-G780G.zip, SHA256SUMS
```

Licensing: kernel changes are GPL-2.0 like the kernel they patch. AnyKernel3
is fetched at a pinned commit at build time and keeps its own licence.
