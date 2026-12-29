# Kernel investigation (stages 1–5)

Sections 1–5 describe the `stock` target. The UN1CA and LineageOS targets are
covered in [section 7](#7-un1ca-and-lineageos-targets) and [ROMS.md](ROMS.md).

## 1. Source

| | |
|---|---|
| Device | Galaxy S20 FE 4G, **SM-G780G**, board `r8q`, Qualcomm SM8250 (`kona`) |
| Kernel | Linux 4.19.113 (Samsung does not bump SUBLEVEL), non-GKI |
| Firmware of the source | `G780GXXS7EWH8` (Aug 2023 security release, Android 13 / One UI 5.1, bootloader rev. 7) |
| Mirror used | `github.com/SavedByLight/android_kernel_samsung_r8q`, branch `G780GXXS7EWH8`, commit `a7a0c1b7173d709d98f9f12d60e58e0387fc5877` |
| Defconfig | `arch/arm64/configs/vendor/r8q_eur_open_defconfig` (`CONFIG_ARCH_KONA=y`, `CONFIG_SEC_R8Q_PROJECT=y`) |

Why this source: the kernel must match the vendor firmware on the phone. The
2021 drop (`G780GXXU1AUCB`, Android 11) was also inspected and is too old for a
device on its final Android 13 firmware. Bootloader rev. 7 cannot be
downgraded, so a source from the rev. 7 era was chosen.

**Provenance.** Samsung publishes this source as `SM-G780G_..._Opensource.zip`
on opensource.samsung.com; that site was not reachable from the build
environment, so a GitHub mirror of the tarball was used and pinned by commit.
Before releasing a build, check it against Samsung's file:

```sh
unzip SM-G780G_*_Opensource.zip && tar xf Kernel.tar.gz -C samsung/
diff -r -x .git -x toolchain samsung/ kernel/work/src/   # expect no differences
```

One difference already seen between drops: the mirror's defconfig has
`CONFIG_FIVE=n` while the 2021 drop had `CONFIG_FIVE=y` with paths into
Samsung's internal build servers. FIVE (file integrity signing) needs Samsung's
signing tools either way, so builds outside Samsung cannot use it; confirm the
value against the official tarball.

**Traps in the tarball that the build avoids:**

* `build_kernel.sh` builds `exynos9830-r8slte_defconfig` (an S20 Exynos
  config). It is a Samsung copy-paste error; it is not used, and `build.sh`
  fails if any `CONFIG_ARCH_EXYNOS*`/`CONFIG_SOC_EXYNOS*` ends up enabled.
* The mirror was evidently copied through a **case-insensitive filesystem**:
  of 12 kernel file pairs that differ only in case (`xt_MARK.h`/`xt_mark.h`,
  `xt_TCPMSS.c`/`xt_tcpmss.c`, …) one file of each is missing, and `xt_MARK.h`
  holds `xt_mark.h`'s contents. Patch 0003 restores them byte-for-byte from
  Samsung's `G780GXXU1AUCB` drop (the surviving twins match that drop
  exactly). Build on a case-sensitive filesystem (Linux ext4/btrfs, or the
  Docker image), never on a default macOS/Windows volume.
* It also has stray `include/scsi/scsi_ioctl.h` and `include/scsi/sg.h` that
  shadow the uapi headers and break the build; their only user
  (`drivers/scsi/scsi_srpmb.c`) is not in any Makefile. Patch 0002 removes
  them, matching the 2021 layout.
* Every file is stored without its execute bit; `build.sh` restores `+x` on
  scripts (files starting with `#!`).
* `toolchain/` holds Samsung's compiler binaries. They are not run: the build
  uses a public, pinned clang (Ubuntu 24.04 `clang-14` 14.0.6 + GNU binutils 2.42).

## 2. Device configuration (what is actually there)

| Area | Stock state (from the defconfig and the tree) |
|---|---|
| CPU frequency driver | `CONFIG_ARM_QCOM_CPUFREQ_HW=y`. 3 policies: cpu0–3 (A55), cpu4–6 (A77), cpu7 (A77 prime) |
| CPU governors built in | schedutil, performance, powersave, userspace, ondemand, conservative. Boot default: performance (Android init switches to schedutil, as on every kona device) |
| Scheduler | WALT (`CONFIG_SCHED_WALT=y`), SchedTune, energy model, `PREEMPT`, `HZ=250` |
| GPU | Adreno 650 via kgsl, devfreq governor `msm-adreno-tz`; devfreq governors simple_ondemand, performance, powersave, userspace also built |
| I/O | UFS on blk-mq (`SCSI_MQ_DEFAULT=y`): mq-deadline, kyber, none. BFQ not built |
| Memory | zram (lzo only), zsmalloc, PSI, `INCREASE_MAXIMUM_SWAPPINESS` (0–200) |
| Thermal | tsens, step_wise + low_limits + user_space governors, QTI LMh DCVS, Samsung ext monitor |
| Touch | Samsung input booster (`SEC_INPUT_BOOSTER`) already boosts on touch |
| Modules | `CONFIG_UH_LKM_BLOCK=y`: Samsung blocks **all** loadable modules; Wi‑Fi (qca6390/qcacld-3.0) and everything else is built in. So the release string can change without breaking vendor modules |
| Boot image | Uncompressed `Image`, no appended DTB (`BUILD_ARM64_APPENDED_DTB_IMAGE_NAMES=""`), no DT overlay build. DTB lives in `boot.img`, DTBO in the `dtbo` partition |
| Security | Samsung UH/RKP, KDP, DEFEX, PROCA, DSMS, SELinux enforcing, CFP JOPP/ROPP |

### Patches

| # | Patch | Kind |
|---|---|---|
| 0001 | `misc: add Aether Kernel identity interface` | Feature (`/sys/kernel/aether`) |
| 0002 | `scsi: drop stale headers that shadow the uapi definitions` | Source repair |
| 0003 | `netfilter: restore files lost to case-insensitive copying` | Source repair |
| 0004 | `input: booster: give is_ib_init_succeed() a prototype-style definition` | clang 14 build fix |
| 0005 | `kbuild: keep size_append out of the environment of every recipe` | Build speed (output unchanged) |
| 0006 | `firmware: embed only the device firmware present in the source` | Source repair (see below) |
| 0007 | `lib/string.c: implement stpcpy` | clang 14 build fix (upstream 1e1b6d63d634) |
| 0008 | `arm64: vmlinux.lds: keep .bss.rtic inside the kernel image` | Link fix (see below) |
| 0009 | `msm: gsi: write __packed where genksyms can parse it` | Link fix, no code change (see below) |

**0006, built-in firmware.** The defconfig asks to embed four blobs that are
not in the published source: `mfc/mfc_fw_flash.bin` (wireless charger) and
the touch firmware `tsp_zinitix/zt7650_r8.bin`, `zt7650m_r8.bin`,
`tsp_stm/fts5cu56a_r8.bin`. The patch embeds what exists and leaves these out
with a warning. The drivers handle a missing built-in image by skipping the
update (`fts_fwu.c`, `zinitix_ts.c`), so the controllers keep the firmware
they already have. Older blobs from the 2021 drop were deliberately **not**
used: an Aether build must never reflash the touch or charger controllers.

**0008, RTIC data.** Samsung's linker script puts `.bss.rtic` (it holds
`selinux_state`) in a second `.bss` statement after `_end` and the debug
sections. With binutils 2.42 that becomes a separate section at address
`0x1000` and the link fails (`relocation truncated to fit … selinux_state`).
Even where a linker accepted it, the data would sit past `_end`, outside the
memory the kernel maps and reserves, and outside the range `head.S` zeroes.
The patch puts it inside `.bss`, page aligned and in its own pages as before.

**0009, GSI CRCs.** `genksyms` cannot parse `union __packed tag` and drops the
CRC of `gsi_write_channel_scratch`; the undefined weak `__crc_` symbol then
breaks the `-shared` vmlinux link. The patch moves `__packed` after the
closing brace (same meaning) and drops it from references to already-defined
types (ignored there). The `.text` of all 582 objects including these headers
disassembles identically before and after.

## 3. Baseline

`./build.sh --stock` builds Samsung's defconfig with only the required CFP
change below and the repair/build patches 0002–0009 (not 0001), as a reference
image to compare against the Aether build. Both build with the pinned
toolchain; their configurations differ only in `stock.config`'s options and
the LZ4 library that `CRYPTO_LZ4` selects.

<a id="cfp"></a>
### The one required deviation: CFP (JOPP/ROPP)

`CONFIG_CFP_JOPP` / `CONFIG_CFP_ROPP` make the top-level Makefile switch the
compiler to `toolchain/llvm-arm-toolchain-ship/10.0/bin/clang` and pass
`-mllvm -cfp-jopp` / `-mllvm -cfp-ropp`. These are passes of Samsung's private
compiler, which is not in the published source. With any public compiler the
flags are unavailable, so CFP cannot be built correctly and is turned off.
`CONFIG_CFP` itself is turned off too: Kconfig says it must only be selected
by JOPP/ROPP, but the defconfig sets it directly, and when set the Makefile
switches `CC` to the private compiler and `link-vmlinux.sh` runs the (Python 2)
CFP instrumenter. `build.sh` checks afterwards that the objects were compiled
by the pinned `clang-14`. Nothing else in Samsung's security stack is changed.

**`PROJECT_NAME=r8q` is required.** Samsung's build system sets it, and
`techpack/audio/Makefile` uses it to choose the device's audio configuration.
When it is empty the first test (`ifeq ($(PROJECT_NAME),$(filter …,x1q y2q z3q))`)
is true, so the S20 (x1q, "picassoq") config is silently used, which lacks
`CONFIG_SEC_AFE_REMOTE_MIC`. `build.sh` passes `PROJECT_NAME=r8q` and, after
building, checks that the audio objects were compiled with `kona_r8.h`.

Known non-reproducible input: `techpack/audio` embeds `BUILD_TIMESTAMP` from
`date` at build time, so audio objects differ between rebuilds; everything
else follows `SOURCE_DATE_EPOCH`.

The other build-only adjustment: clang 13+ added `-Wunused-but-set-variable`,
which Qualcomm's audio (`techpack/audio`) and Wi‑Fi (`qcacld-3.0`) code trips
under its own `-Werror`. `build.sh` passes `KCFLAGS=-Wno-unused-but-set-variable
-Wno-unused-but-set-parameter`; this only silences a diagnostic. `build.sh` checks that
RKP, SELinux and the thermal options are still enabled and aborts otherwise.

## 4. Optimisations: what was added and what was left alone

Added (all upstream or already in this tree, none changes default behaviour):

* `CONFIG_CPU_FREQ_STAT=y` — `stats/time_in_state` per policy, shown in the app.
* `CONFIG_IOSCHED_BFQ=y` — extra blk-mq scheduler choice. The default scheduler is unchanged.
* `CONFIG_CRYPTO_LZ4=y` — extra zram compressor. The active one is still chosen by Android.
* `/sys/kernel/aether/` (`drivers/misc/aether_info.c`, `CONFIG_AETHER_INFO`), all 0444:
  `name`, `version`, `codename`, `device`, `api` (2), `base` (ROM family the
  kernel was built for: `samsung-stock`, `un1ca`, `lineage-23.2`, `lineage-24.0`),
  `build`, `features`.

Deliberately **not** changed, and why:

* CPU/GPU frequency tables, voltages — see below.
* Thermal zones, trip points, LMh, cooling — thermal safety comes first.
* Boot governor and scheduler tunables — WALT and Samsung's perf HAL are tuned
  together; changing defaults blind (without a device to measure on) would be guessing.
* Samsung debug and security features — some are expected by the bootloader
  and hypervisor; removing them risks boot failures for little gain.

"Performance", "battery", "touch" and "background overhead" improvements are
therefore delivered as **user-selectable profiles in the app** that move the
existing, stock-validated limits (min/max frequency within the kernel's table,
GPU limits, I/O scheduler, swappiness), never beyond stock.

## 5. Frequencies, governors and overclocking

**CPU.** `qcom-cpufreq-hw` builds its table by reading the LUT registers
(`REG_FREQ_LUT_TABLE`, `REG_VOLT_LUT_TABLE`) that firmware programmed into the
CPU's hardware DCVS block (OSM/EPSS). The kernel does not own the voltage plan
and cannot add a step to it; the cpufreq core resolves every request to an entry
of that table, and the hardware only accepts a LUT index. There is therefore no way for
the kernel to expose additional, validated CPU frequencies on this SoC.
Aether keeps the stock table, and the app only offers `scaling_available_frequencies`.

**GPU.** `kona-v2-gpu.dtsi` holds several `qcom,gpu-pwrlevel-bins`, picked by
the chip's speed-bin fuse: bins 1, 2 and 4 top out at 670 MHz, bin 0 at 587 MHz,
bin 3 at 525 MHz. Unlike the CPU, the GPU's frequency list *and* its voltage
are chosen by the kernel: each frequency has an OPP entry naming an RPMh
voltage level (`RPMH_REGULATOR_LEVEL_*`), and the GMU votes for that level
before switching. 670 MHz uses `NOM_L1`; the `TURBO` (384) and `TURBO_L1` (416)
levels exist in the rail's table but are unused by stock. This is how tools
such as KonaBess (which edit the DTB inside the boot image) and ROM kernels
such as Raito's (750 MHz) raise the Adreno 650 clock.

Aether's GPU overclock (`cip/0002`, generated by
[`kernel/tools/gpuoc.py`](../kernel/tools/gpuoc.py); `un1ca`, `los23`, `los24` only):

* one new step, **720 MHz at `RPMH_REGULATOR_LEVEL_TURBO`**, the next rated
  voltage level above stock, added as level 0 to bins 1, 2 and 4 only. The
  587/525 MHz bins (slower silicon) are left alone. Bus votes and the ACD
  setting are copied from the 670 MHz level; the other levels, the initial
  level and the throttle level shift down by one, so they keep the same
  frequencies;
* a new DT property `aether,oc-pwrlevels = <1>` in those bins. kgsl reads it and
  starts with `max_pwrlevel = 1`, so **the GPU never goes above 670 MHz unless
  the user asks**. Writing `0` to `/sys/class/kgsl/kgsl-3d0/max_pwrlevel` (what
  the app's switch does, as root) lifts the cap; writing `1`, a reboot, or any
  profile puts it back. Raising `devfreq/max_freq` alone cannot pass the cap;
* `/sys/kernel/aether/features` reports `gpu_oc=1` and `gpu_oc_hz=720000000`;
  the app offers the switch only when that frequency is also in this chip's
  `available_frequencies` (i.e. a 670 MHz bin).

What stays: kgsl thermal mitigation (`thermal_pwrlevel`, driven by the stock
cooling maps, which are relative to the top level and so still reach the same
low clocks), LMh, the GPU temperature trips and the GMU's own limits.
What is *not* known: whether your chip is stable at 720 MHz/TURBO. That is a
per-chip lottery Qualcomm did not qualify; heavier heat and drain are certain.
The `stock` target keeps Samsung's boot-image DTB untouched, so it has no
overclock, and no CPU overclock exists on any target.

**Safeguards that remain in force:** cpufreq limits are clamped to
`cpuinfo_min/max_freq`; LMh DCVS (`dcvsh_freq_limit`) and thermal cooling
devices can still cap clocks below any limit the user sets; kgsl's
`thermal_pwrlevel` caps the GPU. The app validates every value against the
tables first and reports when the kernel holds a value at a lower cap.

**Governors.** The app lists exactly `scaling_available_governors` and
`devfreq/available_governors` as read from the running kernel, so only
compiled-in governors are ever offered.

## 6. sysfs interface used by the app

| Feature | Node(s) | Access |
|---|---|---|
| Kernel identity | `/sys/kernel/aether/*`, `/proc/version` | read |
| CPU | `/sys/devices/system/cpu/cpufreq/policy*/scaling_{governor,min_freq,max_freq}` | read/write |
| CPU info | `…/scaling_available_{frequencies,governors}`, `cpuinfo_{min,max}_freq`, `scaling_cur_freq`, `stats/time_in_state`, `cpuN/dcvsh_freq_limit` | read |
| GPU | `/sys/class/kgsl/kgsl-3d0/devfreq/{governor,min_freq,max_freq}` | read/write |
| GPU info | `…/devfreq/{available_frequencies,available_governors,cur_freq}`, `kgsl-3d0/{gpu_model,gpu_busy_percentage,temp,thermal_pwrlevel}` | read |
| GPU overclock | `/sys/class/kgsl/kgsl-3d0/max_pwrlevel`: `0` (OC allowed) or `1` (stock cap), only when `features` has `gpu_oc=1` and the OC frequency is in the table | read/write |
| I/O | `/sys/block/sd*/queue/scheduler`, `mmcblk*` | read/write |
| Memory | `/proc/sys/vm/swappiness` (0–200) | read/write |
| Memory info | `/proc/meminfo`, `/sys/block/zram0/{comp_algorithm,disksize,mm_stat}` | read |
| Thermal | `/sys/class/thermal/thermal_zone*/{type,temp,trip_point_*}` | read only |
| Config | `/proc/config.gz` | read |

## 7. UN1CA and LineageOS targets

ROMs that run Android 16/17 on this phone do not use Samsung's 4.19.113 kernel.
UN1CA and LineageOS both maintain a 4.19.325-cip136 kernel for SM8250 (CIP's
long-term 4.19 branch plus Samsung's drivers), with Samsung's RKP/DEFEX/UH
code removed and fixes their userspace depends on. Building Aether on Samsung's
kernel for these ROMs would not boot or would lose those fixes, so each target
is built from the source the ROM itself ships:

| Target | Source | Commit | Notes |
|---|---|---|---|
| `un1ca` | `UN1CA/kernel_samsung_sm8250`, branch `sixteen` | `86f2504e4af5c878d327a225682ad988d78016e4` (tag `20261007-164834`, the kernel UN1CA 3.2.1 downloads) | `FAKE_UNAME_5_10` (uname reports 5.10.200 only to the BPF loader/netd as root), Samsung input booster and perf manager |
| `los23` | `LineageOS/android_kernel_samsung_sm8250`, `lineage-23.2` | `50cffe6c51d966229ba80656e70210ce8c396655` | |
| `los24` | same, `lineage-24.0` | `9ac73d6d2540da4708564b26e6e8a800136523e4` | 100 commits after 23.2: touchscreen proximity/FOD changes, r8q DTS (ZT7650 supply), `FUSE_BPF=y`, `CMA_SYSFS=y` |

Common to all three, and kept as-is: defconfigs `vendor/kona-perf_defconfig` +
`vendor/samsung/kona-sec-common.config` + `vendor/samsung/r8q.config`; ThinLTO;
SELinux enforcing; thermal, LMh (`QTI_THERMAL_LIMITS_DCVS`) and TSENS on;
`CPU_FREQ_STAT` and LZ4 already on; no `=m` options (all drivers built in);
`dtbs` and `dtbo.img` built from the tree. The GPU table is the same speed-bin
table as stock (670 MHz on bins 1/2/4, 587 MHz on bin 0), plus Aether's opt-in
720 MHz level (section 5); there is no 750 MHz level.

Aether adds patch `cip/0001` (the identity driver, the same code as the
stock 0001), `cip/0002` (the opt-in GPU level) and `config/cip.config`
(release suffix, `AETHER_INFO`, `AETHER_BASE`, BFQ). The ROMs' projects build with AOSP clang r547379
(a clang 20 snapshot); Aether uses the public LLVM 20.1 release.
