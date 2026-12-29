# Aether Kernel Manager

Kotlin · Jetpack Compose · Material 3 1.5 (Expressive theme and motion,
dynamic colour on Android 12+) · MVVM · single activity, edge-to-edge,
adaptive navigation (bottom bar on phones, rail on wide screens).
Independent Gradle project in `app/AetherKernelManager`.

## Screens

| Screen | Shows | Changes (root, SM-G780G only) |
|---|---|---|
| Home | Kernel release, Aether detection, root state, CPU/GPU/battery/memory, device and bootloader | – |
| CPU | Per cluster: current, hardware range, limits, LMh cap, governor, time in state | Governor; min/max from the kernel's table |
| GPU | Adreno model, clock, load, temp, table, thermal level | devfreq governor; min/max from the GPU table |
| Profiles | Balanced · Battery Saver · Performance · Gaming · Custom | Apply; save Custom; Apply at boot (opt-in); Restore stock |
| System → Memory | RAM, swap, zram size/ratio/compressor, swappiness, I/O scheduler | Swappiness 0–200; I/O scheduler |
| System → Thermal | Every thermal zone with its passive/hot/critical trip points | Read-only by design |
| System → Kernel | `/proc/version`, compiler, builder, ROM family the kernel was built for (`/sys/kernel/aether/base`, API 2), Aether features, searchable `/proc/config.gz` | – |

## How it talks to the kernel

* One persistent `su` shell; many files are read in one batched command.
  Without root it falls back to plain reads (SELinux hides most nodes from
  apps, so expect "not readable" without root).
* Every directory is listed before use (`policy*`, `kgsl-3d0`, `sd*`,
  `thermal_zone*`); a missing node hides its control.
* `Validator` is the only gate to a write: the path must be a node discovered
  in the current snapshot, and the value must be in the list the kernel
  published for it (frequency table, governor list, scheduler list) or within
  0–200 for swappiness. Any other path – thermal, voltage, anything – is refused.
  Values are restricted to `[A-Za-z0-9_.-]` and shell-quoted.
* The whole plan is validated before the first write. Frequency limits are
  written in the order min→floor, max, min so the kernel never sees min > max.
* Each write is read back. If the kernel holds a different value (thermal or
  LMh cap, Samsung's limit framework) the app says so instead of claiming success.
* Writes are disabled unless `Build.MODEL == "SM-G780G"`.

## Profiles

Every profile starts from the stock values recorded at boot and picks
frequencies **from the kernel's own tables**, never above stock maximum.
Governors and thermal behaviour stay stock.

| Profile | CPU | GPU |
|---|---|---|
| Balanced | Stock values recorded at boot | Stock |
| Battery Saver | Max ≤ 85 % (little), 70 % (big), 60 % (prime) of the table top | Max ≤ 60 % |
| Performance | Big/prime min ≥ 35 % of table top | Stock range |
| Gaming | Little min ≥ 30 %, big/prime min ≥ 45 % | Min ≥ 50 % |
| Custom | Your saved values | Your saved values |

## Defaults and restore

Before the app writes anything in a boot, it records the current value of every
node it can change (`boot_id`-keyed). *Restore stock settings* writes those back.
A reboot restores stock too, unless *Apply at boot* is on. *Apply at boot* has a
guard: a flag is set before the boot-time apply and cleared after; if it is
still set on the next boot, the feature turns itself off.

## Tests

`./gradlew testDebugUnitTest` runs JVM tests against a fake sysfs shaped like
SM8250 (three cpufreq-hw policies, Adreno 650 table): discovery, validator
refusals (out-of-table frequency, foreign governor, thermal node, shell
metacharacters, other speed-bin GPU clock, swappiness > 200), profile bounds,
write ordering, apply→restore round trip, and parsers.
