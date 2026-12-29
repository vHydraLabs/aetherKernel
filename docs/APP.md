# Aether Kernel Manager

Kotlin · Jetpack Compose · MVVM · single activity, edge-to-edge. An
iOS 26/27-style interface built from Compose primitives, with
[Haze](https://github.com/chrisbanes/haze) (Apache-2.0) for backdrop blur.
Independent Gradle project in `app/AetherKernelManager`.

The flashable zip installs the app itself (as a Magisk/KernelSU module, plus a
copy in `/sdcard/AetherKernel/`); see [RECOVERY.md](RECOVERY.md).

## Design

The look follows Apple's published "Liquid Glass" design language from iOS 26
and the iOS 27 refinements. It uses no Apple assets: no SF fonts, no SF Symbols.
The system font and Material Symbols (Rounded) are used instead.

| iOS idea | In the app (`ui/ios/`) |
|---|---|
| Glass material: blur and tint of what is behind, a bright rim on top, a darker edge below (iOS 27 made edges more defined and the default less transparent) | `Modifier.glass()` – Haze blur + tint + gradient rim; a solid translucent fallback where nothing can be blurred |
| Floating tab bar that minimises while scrolling down and comes back on scroll up | `AetherShell` tab bar: a glass capsule with a sliding selection pill; shrinks to a glass circle with the current tab |
| Large title that hands over to a compact glass navigation bar | `Page` + `TopBar`: the bar's glass and title fade in once the large title scrolls under |
| Inset grouped lists, coloured icon badges, inset separators, footers | `InsetGroup`, `ListRow`, `IconBadge` |
| Pop-up menus instead of chips for choices | `PickerRow` (governors, I/O scheduler) |
| Switch, segmented control and slider knobs that react to touch | `IosSwitch` (knob stretches while held), `SegmentedControl` (spring-sliding thumb), `IosSlider`/`IosRangeSlider` (knob swells while dragged; snaps to table entries) |
| Spring animations everywhere | `Motion.bouncy()/smooth()/gentle()`; buttons and tiles shrink slightly when pressed (`pressable`) |
| Alerts and banners | `IosAlert` (pops in with a spring), a glass toast for results |
| iOS 27's Liquid Glass "clear ↔ tinted" slider | System → Kernel → Appearance: one slider with a live preview over the mountain artwork; saved in app settings |
| Grouped backgrounds and label colours | `ui/theme/Theme.kt`: `#F2F2F7`/`#000000` backgrounds, `#FFFFFF`/`#1C1C1E` groups, system accent colours, light and dark |

Sources used for the design study: Apple's "Adopting Liquid Glass" guide and
WWDC25 sessions on the new design; coverage of the WWDC26 iOS 27 changes
(transparency slider, darker edges, brighter highlights, lighter dark-mode glass).

## Screens

| Screen | Shows | Changes (root, SM-G780G only) |
|---|---|---|
| Home | Kernel release, Aether detection, root state, CPU/GPU/battery/memory, device and bootloader | – |
| CPU | Per cluster: current, hardware range, limits, LMh cap, governor, time in state | Governor; min/max from the kernel's table |
| GPU | Adreno model, clock, load, temp, table, thermal level | devfreq governor; min/max from the GPU table; **Overclock** switch (720 MHz level, see below) |
| Profiles | Balanced · Battery Saver · Performance · Gaming · Custom | Apply; save Custom; Apply at boot (opt-in); Restore stock |
| System → Memory | RAM, swap, zram size/ratio/compressor, swappiness, I/O scheduler | Swappiness 0–200; I/O scheduler |
| System → Thermal | Every thermal zone with its passive/hot/critical trip points | Read-only by design |
| System → Kernel | `/proc/version`, compiler, builder, ROM family the kernel was built for (`/sys/kernel/aether/base`, API 2), Aether features, searchable `/proc/config.gz` | Glass appearance (app setting) |

## GPU overclock switch

Shown only when the running kernel reports `gpu_oc=1` with `gpu_oc_hz` in
`/sys/kernel/aether/features` **and** that frequency is in this chip's
`devfreq/available_frequencies` (Aether `un1ca`/`los23`/`los24` kernels on a
670 MHz speed bin). Turning it on asks for confirmation, then writes `0` to
`kgsl-3d0/max_pwrlevel` and raises `devfreq/max_freq` to 720 MHz. Turning it off
lowers `max_freq` to the stock top and writes `1`. `Validator` accepts only `0`
or `1` for that node, and only on such a kernel. Every profile and *Restore
stock settings* switch it off first and never select 720 MHz. The kernel starts
every boot with it off, and *Apply at boot* never turns it on.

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
frequencies **from the kernel's own tables**, never above stock maximum (the
overclock level is excluded and switched off). Governors and thermal behaviour
stay stock.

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
write ordering, apply→restore round trip, parsers, and the GPU overclock:
detection only on an OC kernel with a 670 MHz bin, `max_pwrlevel` limited to
0/1, on/off write order, and profiles switching it off. 11 tests.
