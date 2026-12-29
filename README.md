# Aether Kernel 27.0 – Rio de Janeiro

A custom kernel and companion app for the **Samsung Galaxy S20 FE 4G, SM-G780G**
(Snapdragon 865 / SM8250 "kona", board `r8q`). No other model is supported:
the installer, the restore zip and the app all check for `SM-G780G`.

| Part | Where |
|---|---|
| Kernel patches | [`kernel/patches/stock/`](kernel/patches/stock), [`kernel/patches/cip/`](kernel/patches/cip) |
| Kernel config fragments | [`kernel/config/stock.config`](kernel/config/stock.config), [`kernel/config/cip.config`](kernel/config/cip.config) |
| Reproducible build | [`kernel/build.sh`](kernel/build.sh), [`kernel/Dockerfile`](kernel/Dockerfile) |
| Flashable zip (AnyKernel3) script | [`kernel/anykernel/anykernel.sh`](kernel/anykernel/anykernel.sh) |
| Restore zip | [`kernel/restore/`](kernel/restore) |
| Aether Kernel Manager (Gradle project) | [`app/AetherKernelManager/`](app/AetherKernelManager) |
| Installable APK | [`dist/AetherKernelManager-27.0.apk`](dist) |
| Docs | **[ROM compatibility](docs/ROMS.md)** · [Kernel investigation](docs/KERNEL.md) · [Building](docs/BUILDING.md) · [Flashing & rollback](docs/RECOVERY.md) · [App](docs/APP.md) · [Changelog](CHANGELOG.md) |

## Which zip for which ROM

| Your ROM | Zip |
|---|---|
| Samsung stock One UI 5.1 (Android 13) or a ROM that keeps its kernel | `Aether-Kernel-27.0-RioDeJaneiro-SM-G780G-stock.zip` |
| UN1CA 3.x, One UI 8 (Android 16) | `…-un1ca.zip` |
| LineageOS 23.x or an AOSP ROM on its r8q trees (Android 16) | `…-los23.zip` |
| LineageOS 24.x or an AOSP ROM on its r8q trees (Android 17) | `…-los24.zip` |

Each zip checks the installed ROM and refuses the wrong one. Details, and the
ROMs that are **not** supported (Raito ROM, One UI 6/7 ports, older AOSP):
[docs/ROMS.md](docs/ROMS.md).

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

It does **not** overclock. On SM8250 the CPU frequency/voltage table is read
from firmware-programmed hardware (`qcom-cpufreq-hw` LUT) and the GPU table is
chosen by a silicon speed-bin fuse, so the kernel cannot add frequencies that
are electrically validated for a given chip. Stock frequencies, stock boot
governor and every thermal, LMh, voltage and Samsung security protection
(RKP, KDP, DEFEX, SELinux enforcing) are unchanged.

For the UN1CA and LineageOS targets the changes are the identity
(`4.19.325-cip136-st20-Aether-27.0`, `/sys/kernel/aether/`) and BFQ; CPU_FREQ_STAT and
LZ4 are already on there, and Samsung's RKP/DEFEX are not part of those trees
(their projects removed them; Aether does not add or remove security features).

Everything the app shows comes from a real kernel node that is probed at run
time; controls only appear when the node exists, and the app only writes values
the kernel itself lists as available.

## Status

| Deliverable | State |
|---|---|
| Source identified and inspected | Done ([details](docs/KERNEL.md)) |
| Kernel patches, config, build and packaging scripts | Done |
| Compiled kernels and flashable zips | Built with `kernel/build.sh all` – [`dist/`](dist): `stock` (`4.19.113-Aether-27.0`), `un1ca`, `los23`, `los24` (`4.19.325-cip136-st20-Aether-27.0`); checksums in `dist/SHA256SUMS` |
| App: Gradle project, unit tests (8/8 passing), release APK | Done |
| On-device testing | **Not done** – no SM-G780G was available. Test on your own device with a backup ready ([docs/RECOVERY.md](docs/RECOVERY.md)). |

Quick start:

```sh
docker build -t aether-kernel-build kernel/
docker run --rm -v "$PWD":/aether -w /aether/kernel aether-kernel-build ./build.sh all
# -> dist/Aether-Kernel-27.0-RioDeJaneiro-SM-G780G-{stock,un1ca,los23,los24}.zip, SHA256SUMS
```

Licensing: kernel changes are GPL-2.0 like the kernel they patch. AnyKernel3
is fetched at a pinned commit at build time and keeps its own licence.
