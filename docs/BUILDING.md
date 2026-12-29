# Building

## Kernel

### Toolchain

| Tool | Version | Why |
|---|---|---|
| clang | 14.0.6 (Ubuntu 24.04 `clang-14`) | Public, pinned; `build.sh` refuses any other major.minor |
| GNU binutils (aarch64) | 2.42 (`binutils-aarch64-linux-gnu`) | Assembler and linker, as Samsung's own build uses GNU ld |
| dtc, make, bc, bison, flex, python3, git, zip | distro | Kernel build and packaging |

The easiest reproducible route is the Dockerfile:

```sh
docker build -t aether-kernel-build kernel/
docker run --rm -v "$PWD":/aether -w /aether/kernel aether-kernel-build ./build.sh
```

On an Ubuntu 24.04 host instead:

```sh
sudo apt install clang-14 lld-14 llvm-14 binutils-aarch64-linux-gnu gcc-aarch64-linux-gnu \
  make bc bison flex cpio libssl-dev libelf-dev device-tree-compiler python-is-python3 git zip
cd kernel && ./build.sh
```

Build on a **case-sensitive** filesystem (see [KERNEL.md](KERNEL.md#1-source)).

### What `build.sh` does

1. Checks the toolchain (exact clang version).
2. Clones the Samsung SM-G780G source and checks out the pinned commit, then `git clean`.
3. Applies `kernel/patches/*.patch` with `git am`.
4. `make vendor/r8q_eur_open_defconfig`, merges `kernel/config/aether.config`,
   `olddefconfig`, then **verifies every line of the fragment landed**, that the
   config is kona and not Exynos, and that thermal/RKP/SELinux options are intact.
5. `make Image` with `KBUILD_BUILD_USER=aether`, `KBUILD_BUILD_HOST=rio-de-janeiro`,
   `KBUILD_BUILD_VERSION=1` and `KBUILD_BUILD_TIMESTAMP` from `SOURCE_DATE_EPOCH`
   (the last commit that touched `kernel/`), so rebuilds of the same kernel inputs give the
   same banner. It also passes `PROJECT_NAME=r8q`, which selects the S20 FE audio config.
   After the build it checks that the audio objects used `kona_r8.h` and that the objects
   were compiled by the pinned `clang-14`.
6. Packages AnyKernel3 (pinned commit `41f04bd`) with `kernel/anykernel/anykernel.sh`
   and the `Image`, builds the restore zip, writes `SHA256SUMS`.

Outputs in `dist/`:

* `Aether-Kernel-27.0-RioDeJaneiro-SM-G780G.zip` – flashable kernel
* `Aether-Kernel-Restore-SM-G780G.zip` – puts the previous boot image back
* `Image` – raw kernel, `aether-27.0-r8q.config` – the exact config, `SHA256SUMS`

`./build.sh --stock` builds the baseline into `dist/Image-stock-baseline`:
Samsung's defconfig with only the CFP change, and patches 0002–0009 (source
repairs and build fixes) but not 0001 or `aether.config`. Comparing the two
configurations (`scripts/diffconfig`) shows exactly the fragment's options plus
the LZ4 library it pulls in.

Options: `WORK=/path` (workspace, default `kernel/work`), `JOBS=N`.

### Device tree

No device-tree changes. The flashable zip replaces only the kernel inside the
existing `boot.img`; the stock DTB (in `boot.img`) and DTBO (in the `dtbo`
partition) are kept as they are.

### Boot image integration (manual)

If you don't use the zip:

```sh
magiskboot unpack boot.img          # stock or Magisk-patched boot.img from your firmware
cp dist/Image kernel                 # replace only the kernel
magiskboot repack boot.img aether-boot.img
# flash aether-boot.img to the boot partition (TWRP "Install Image", or Odin as boot.img in a tar)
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
