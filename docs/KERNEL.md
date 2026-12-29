# Kernel investigation (stages 1–5)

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

## 3. Baseline

`./build.sh --stock` builds Samsung's defconfig with only the required CFP
change below, as a reference image to compare against the Aether build.

<a id="cfp"></a>
### The one required deviation: CFP (JOPP/ROPP)

`CONFIG_CFP_JOPP` / `CONFIG_CFP_ROPP` make the top-level Makefile switch the
compiler to `toolchain/llvm-arm-toolchain-ship/10.0/bin/clang` and pass
`-mllvm -cfp-jopp` / `-mllvm -cfp-ropp`. These are passes of Samsung's private
compiler, which is not in the published source. With any public compiler the
flags are unavailable, so CFP cannot be built correctly and is turned off.
Nothing else in Samsung's security stack is changed.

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
  `name`, `version`, `codename`, `device`, `api`, `build`, `features`.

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
the chip's speed-bin fuse (bins with 670 MHz exist for faster parts; bin 0 tops
out at 587 MHz). Copying a higher entry into a slower chip's bin would run it at
a frequency/voltage corner it was never qualified for. Not done.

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
| I/O | `/sys/block/sd*/queue/scheduler`, `mmcblk*` | read/write |
| Memory | `/proc/sys/vm/swappiness` (0–200) | read/write |
| Memory info | `/proc/meminfo`, `/sys/block/zram0/{comp_algorithm,disksize,mm_stat}` | read |
| Thermal | `/sys/class/thermal/thermal_zone*/{type,temp,trip_point_*}` | read only |
| Config | `/proc/config.gz` | read |
