# Building

## Everything at once

```sh
./build.sh            # app (tests + release APK) → 4 kernels → one flashable zip
./build.sh --no-app   # reuse dist/AetherKernelManager-27.0.apk
./build.sh un1ca      # only some kernels; the zip then contains only those
```

The root [`build.sh`](../build.sh) builds the app into
`dist/AetherKernelManager-27.0.apk`, then runs `kernel/build.sh` with the same
arguments. That builds each kernel target and finally runs
[`kernel/package.sh`](../kernel/package.sh), which puts every kernel and the APK
into one AnyKernel3 zip. The zip decides at install time which kernel to flash
(ROM detection, see [ROMS.md](ROMS.md#how-the-installer-decides)).

## On a Mac

```sh
./build-mac.sh              # app + the four kernels -> dist/Aether-Kernel-27.0-RioDeJaneiro-SM-G780G.zip
./build-mac.sh un1ca        # only the kernels you name
./build-mac.sh --no-app     # reuse dist/AetherKernelManager-27.0.apk
./build-mac.sh --clean      # delete the kernel sources/objects kept in Docker
```

Needs Docker (Docker Desktop, OrbStack or colima) with at least 8 GB of RAM
and about 45 GB of disk for it. Intel and Apple Silicon both work; on Apple
Silicon the container runs as `linux/amd64` through emulation, so it is slower
(`AETHER_PLATFORM=linux/arm64` tries native arm64, untested). Behind a proxy that re-signs HTTPS, pass its CA with `AETHER_DOCKER_ARGS` (see the script header). The app is
built on the Mac itself when Android Studio (or a JDK 17+ and `ANDROID_HOME`)
is installed; otherwise the APK already in `dist/` goes into the zip.

The kernels are built in the Dockerfile's image, with the sources and objects
in the Docker volume `aether-work`. That keeps them off the macOS disk, which is
case-insensitive by default and cannot hold Samsung's source (files that differ
only in case). Only the results are written to `dist/`. Runs with bash 3.2,
the version macOS ships.

## Kernel

There are four build targets, one per ROM family ([ROMS.md](ROMS.md)):
`stock`, `un1ca`, `los23`, `los24`. `kernel/build.sh` (no argument, or `all`) builds all of them.

### Toolchain

| Tool | Version | Used for |
|---|---|---|
| clang | 14.0.6 (Ubuntu 24.04 `clang-14`) | `stock`. `build.sh` refuses any other major.minor |
| GNU binutils (aarch64) | 2.42 (`binutils-aarch64-linux-gnu`) | `stock`: assembler and linker, as Samsung's own build uses GNU ld |
| LLVM | 20.1 (Ubuntu 24.04 `clang-20`, `lld-20`, `llvm-20`) | `un1ca`, `los23`, `los24` with `LLVM=1` (clang, ld.lld, llvm-ar …). UN1CA and LineageOS use AOSP clang r547379, a clang 20 snapshot; LLVM 20.1 is its closest public release |
| dtc, make, bc, bison, flex, python3, git, zip, xz | distro | Kernel build and packaging (kernels are stored xz-compressed in the zip) |

The easiest reproducible route is the Dockerfile:

```sh
docker build -t aether-kernel-build kernel/
docker run --rm -v "$PWD":/aether -w /aether/kernel aether-kernel-build ./build.sh all
```

On an Ubuntu 24.04 host instead:

```sh
sudo apt install clang-14 lld-14 llvm-14 clang-20 lld-20 llvm-20 \
  binutils-aarch64-linux-gnu gcc-aarch64-linux-gnu \
  make bc bison flex cpio libssl-dev libelf-dev device-tree-compiler python-is-python3 git zip xz-utils
cd kernel && ./build.sh un1ca        # or stock, los23, los24, all
```

Build on a **case-sensitive** filesystem (see [KERNEL.md](KERNEL.md#1-source)).

### What `build.sh` does

1. Checks the toolchain (exact clang version for the target).
2. Clones the target's source and checks out the pinned commit, then `git clean`.
3. Applies the target's patches with `git am`: `kernel/patches/stock/` (identity
   interface + Samsung source repairs and build fixes) or `kernel/patches/cip/`
   (identity interface and the opt-in 720 MHz GPU level; UN1CA and LineageOS
   already carry the source fixes).
4. Configures with the tree's own defconfig(s), merges `kernel/config/stock.config`
   or `kernel/config/cip.config` plus `CONFIG_AETHER_BASE`, runs `olddefconfig`, then
   **verifies every line of the fragment landed**, that the config is kona/r8q and not
   Exynos, that thermal, LMh, TSENS and SELinux (and RKP for `stock`) are intact, and
   that no loadable module can depend on the changed release string.
5. Builds `Image` (and the DTBs and `dtbo.img` for the cip targets) with
   `KBUILD_BUILD_USER=aether`, `KBUILD_BUILD_HOST=rio-de-janeiro`, `KBUILD_BUILD_VERSION=1`
   and a fixed `SOURCE_DATE_EPOCH` (the 27.0 release date), so the banner does not depend on
   when the build runs. `stock` also passes `PROJECT_NAME=r8q` (S20 FE audio config).
   Afterwards it checks the audio objects used `kona_r8.h`, that the objects came from the
   pinned clang, and that the release string is exactly the expected one.
6. Stages `Image` (and for the cip targets `dtb` + `dtbo.img`) as `.xz` files in
   `$WORK/kernels/<target>/`.

After the last target, `kernel/package.sh` builds the zip from AnyKernel3 (pinned
commit `41f04bd`), `kernel/anykernel/anykernel.sh`, `kernels/<target>/*.xz` for
every staged target and `app/AetherKernelManager.apk` (from `$APK`, default
`dist/AetherKernelManager-27.0.apk`). The zip is deterministic (sorted, fixed
timestamps) and must stay under 100 MB. Then it builds the restore zip and
writes `SHA256SUMS`.

Outputs in `dist/`:

* `Aether-Kernel-27.0-RioDeJaneiro-SM-G780G.zip` – the universal flashable zip
  (all four kernels + the app); a partial build is named `…-SM-G780G-<t1-t2>.zip`
* `Aether-Kernel-27.0-<target>.config` – the exact config of each kernel
* `Aether-Kernel-Restore-SM-G780G.zip` – puts the previous boot (and dtbo) image back
* `AetherKernelManager-27.0.apk`, `SHA256SUMS`

`./build.sh <target> --baseline` builds the target's kernel without the Aether
identity patch and fragment into `dist/Image-<target>-baseline`, for comparison
(for `stock`: Samsung's defconfig with only the CFP change and patches 0002–0009).

Options: `WORK=/path` (workspace, default `kernel/work`), `JOBS=N`.

### Device tree

`stock` replaces only the kernel inside the existing `boot.img`; Samsung's DTB
(in `boot.img`) and DTBO stay. The cip targets replace the DTB in `boot.img` and
the `dtbo` partition with the ones built from the same source, as UN1CA's and
LineageOS's own builds do. Their only DT change is the opt-in GPU level in
`kona-v2-gpu.dtsi` (patch `cip/0002`, see [KERNEL.md](KERNEL.md#5-frequencies-governors-and-overclocking)).

### Boot image integration (manual)

If you don't use the zip:

```sh
magiskboot unpack boot.img          # the boot.img of your ROM (Magisk-patched is fine)
unzip -p dist/Aether-…-SM-G780G.zip kernels/<target>/Image.xz | xz -d > kernel   # replace the kernel
unzip -p dist/Aether-…-SM-G780G.zip kernels/<target>/dtb.xz | xz -d > dtb        # cip targets only
magiskboot repack boot.img aether-boot.img
# flash aether-boot.img to boot; cip targets: also flash kernels/<target>/dtbo.img.xz (decompressed) to dtbo
```

## App

Requirements: JDK 17+ (21 tested), Android SDK with `platforms;android-37.1`
and `build-tools;37.0.0`. Gradle 9.9.4 is fetched by the wrapper; AGP 9.5.3,
Kotlin 2.2.21, Compose BOM 2026.12.00, Haze 1.7.1 (backdrop blur).

```sh
cd app/AetherKernelManager
echo "sdk.dir=$ANDROID_HOME" > local.properties
./gradlew testDebugUnitTest assembleRelease
# app/build/outputs/apk/release/app-release.apk            Aether Kernel Manager
# settings/build/outputs/apk/release/settings-release.apk  aetherSettings (aetherOS only)
```

The project has two apps: `app` (Aether Kernel Manager, the kernel) and
`settings` (aetherSettings: fonts, hidden apps, fingerprint style, AOD with
the subject, ONNX Runtime 1.32.0). Both compile `common/` (the iOS-style
components, the theme and the root shell). aetherOS' `build.sh` takes them as
`dist/AetherKernelManager-27.0.apk` and `dist/AetherSettings-27.0.apk`.

Release signing: create `app/AetherKernelManager/keystore.properties`
(`storeFile`, `storePassword`, `keyAlias`, `keyPassword`; never committed).
Without it the release APK is signed with the local debug key so it still
installs. The APK in `dist/` was built that way.
