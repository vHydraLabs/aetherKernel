# Building

## Kernel

There are four build targets, one per ROM family ([ROMS.md](ROMS.md)):
`stock`, `un1ca`, `los23`, `los24`. `./build.sh all` builds all of them.

### Toolchain

| Tool | Version | Used for |
|---|---|---|
| clang | 14.0.6 (Ubuntu 24.04 `clang-14`) | `stock`. `build.sh` refuses any other major.minor |
| GNU binutils (aarch64) | 2.42 (`binutils-aarch64-linux-gnu`) | `stock`: assembler and linker, as Samsung's own build uses GNU ld |
| LLVM | 20.1 (Ubuntu 24.04 `clang-20`, `lld-20`, `llvm-20`) | `un1ca`, `los23`, `los24` with `LLVM=1` (clang, ld.lld, llvm-ar …). UN1CA and LineageOS use AOSP clang r547379, a clang 20 snapshot; LLVM 20.1 is its closest public release |
| dtc, make, bc, bison, flex, python3, git, zip | distro | Kernel build and packaging |

The easiest reproducible route is the Dockerfile:

```sh
docker build -t aether-kernel-build kernel/
docker run --rm -v "$PWD":/aether -w /aether/kernel aether-kernel-build ./build.sh all
```

On an Ubuntu 24.04 host instead:

```sh
sudo apt install clang-14 lld-14 llvm-14 clang-20 lld-20 llvm-20 \
  binutils-aarch64-linux-gnu gcc-aarch64-linux-gnu \
  make bc bison flex cpio libssl-dev libelf-dev device-tree-compiler python-is-python3 git zip
cd kernel && ./build.sh un1ca        # or stock, los23, los24, all
```

Build on a **case-sensitive** filesystem (see [KERNEL.md](KERNEL.md#1-source)).

### What `build.sh` does

1. Checks the toolchain (exact clang version for the target).
2. Clones the target's source and checks out the pinned commit, then `git clean`.
3. Applies the target's patches with `git am`: `kernel/patches/stock/` (identity
   interface + Samsung source repairs and build fixes) or `kernel/patches/cip/`
   (identity interface only; UN1CA and LineageOS already carry those fixes).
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
6. Packages AnyKernel3 (pinned commit `41f04bd`) with `kernel/anykernel/anykernel.sh`
   (target name filled in), the `Image`, and for the cip targets `dtb` + `dtbo.img`;
   builds the restore zip and writes `SHA256SUMS`.

Outputs in `dist/`:

* `Aether-Kernel-27.0-RioDeJaneiro-SM-G780G-<target>.zip` – flashable kernel per ROM family
* `Aether-Kernel-27.0-RioDeJaneiro-SM-G780G-<target>.config` – the exact config
* `Aether-Kernel-Restore-SM-G780G.zip` – puts the previous boot (and dtbo) image back
* `SHA256SUMS`

`./build.sh <target> --baseline` builds the target's kernel without the Aether
identity patch and fragment into `dist/Image-<target>-baseline`, for comparison
(for `stock`: Samsung's defconfig with only the CFP change and patches 0002–0009).

Options: `WORK=/path` (workspace, default `kernel/work`), `JOBS=N`.

### Device tree

No device-tree changes. `stock` replaces only the kernel inside the existing
`boot.img`; Samsung's DTB (in `boot.img`) and DTBO stay. The cip targets
replace the DTB in `boot.img` and the `dtbo` partition with the ones built from
the same, unmodified source, as UN1CA's and LineageOS's own builds do.

### Boot image integration (manual)

If you don't use the zip:

```sh
magiskboot unpack boot.img          # the boot.img of your ROM (Magisk-patched is fine)
unzip -p dist/Aether-…-<target>.zip Image > kernel     # replace the kernel
unzip -p dist/Aether-…-<target>.zip dtb > dtb          # cip targets only
magiskboot repack boot.img aether-boot.img
# flash aether-boot.img to boot; cip targets: also flash dtbo.img from the zip to dtbo
```

## App

Requirements: JDK 17+ (21 tested), Android SDK with `platforms;android-37.1`
and `build-tools;37.0.0`. Gradle 9.9.4 is fetched by the wrapper; AGP 9.5.3,
Kotlin 2.2.21, Compose BOM 2026.12.00 (Material 3 1.5.0).

```sh
cd app/AetherKernelManager
echo "sdk.dir=$ANDROID_HOME" > local.properties
./gradlew testDebugUnitTest assembleRelease
# app/build/outputs/apk/release/app-release.apk
```

Release signing: create `app/AetherKernelManager/keystore.properties`
(`storeFile`, `storePassword`, `keyAlias`, `keyPassword`; never committed).
Without it the release APK is signed with the local debug key so it still
installs. The APK in `dist/` was built that way.
