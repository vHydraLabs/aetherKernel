#!/usr/bin/env bash
# Aether Kernel 27.0 - Rio de Janeiro: build everything on a Mac (Intel or Apple Silicon).
#
#   ./build-mac.sh                 app + the four kernels -> dist/Aether-Kernel-27.0-RioDeJaneiro-SM-G780G.zip
#   ./build-mac.sh un1ca           only some kernels (stock, un1ca, los23, los24)
#   ./build-mac.sh --no-app        do not build the app (reuse dist/AetherKernelManager-27.0.apk)
#   ./build-mac.sh --clean         delete the kernel sources/objects kept in Docker, then exit
#
# What you need
#   * Docker: Docker Desktop, OrbStack or colima. Give it at least 8 GB of RAM and
#     about 45 GB of disk (Docker Desktop: Settings > Resources).
#   * For the app (optional): Android Studio (it brings the JDK and the Android SDK),
#     or a JDK 17+ plus ANDROID_HOME. Without them the script reuses the APK in dist/.
#
# Why Docker: the kernels need Linux toolchains (clang 14 + GNU binutils, LLVM 20),
# and Samsung's source has files whose names differ only in upper/lower case,
# which the default macOS disk (APFS, case-insensitive) cannot hold. The sources
# and build objects live in the Docker volume "aether-work" (a Linux disk);
# only the results are written to dist/ in this folder.
#
# On Apple Silicon the container runs as linux/amd64 through Rosetta/QEMU: slower,
# but the same toolchain as on a PC. Set AETHER_PLATFORM=linux/arm64 to try native
# arm64 instead (not tested). JOBS=N limits parallel compile jobs.
# AETHER_DOCKER_ARGS adds arguments to "docker run", e.g. behind a company proxy
# that re-signs HTTPS: AETHER_DOCKER_ARGS="-v /path/ca.pem:/ca.pem:ro -e GIT_SSL_CAINFO=/ca.pem"
# (split on spaces, so no spaces inside paths).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
IMAGE="aether-kernel-build:27.0"
VOLUME="aether-work"
PLATFORM="${AETHER_PLATFORM:-linux/amd64}"
APK="$ROOT/dist/AetherKernelManager-27.0.apk"

say()  { printf '\033[1;36m==>\033[0m %s\n' "$*"; }
warn() { printf '\033[1;33mwarning:\033[0m %s\n' "$*" >&2; }
die()  { printf '\033[1;31merror:\033[0m %s\n' "$*" >&2; exit 1; }

app=1; clean=0; args=()
for a in "$@"; do
  case "$a" in
    --no-app) app=0 ;;
    --clean) clean=1 ;;
    -h|--help) sed -n '2,25p' "$0"; exit 0 ;;
    *) args+=("$a") ;;
  esac
done

# --- Docker -------------------------------------------------------------------
command -v docker >/dev/null || die "Docker not found. Install Docker Desktop (https://www.docker.com/products/docker-desktop/), OrbStack or colima, start it, and run this again."
docker info >/dev/null 2>&1 || die "Docker is installed but not running. Open Docker Desktop (or run 'colima start') and try again."

if [ "$clean" = 1 ]; then
  docker volume rm "$VOLUME" >/dev/null 2>&1 && say "Removed the Docker volume $VOLUME" || say "Nothing to clean"
  exit 0
fi

mem=$(docker info --format '{{.MemTotal}}' 2>/dev/null || echo 0)
if [ "${mem:-0}" -gt 0 ] && [ "$mem" -lt 7500000000 ]; then
  warn "Docker has $((mem / 1024 / 1024 / 1024)) GB of RAM. Linking the kernels (LTO) needs about 8 GB; raise it in Docker's settings if the build gets killed."
fi

# --- App (on the Mac itself) --------------------------------------------------
find_java() {
  if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then echo "$JAVA_HOME"; return; fi
  for d in "/Applications/Android Studio.app/Contents/jbr/Contents/Home" \
           "$HOME/Applications/Android Studio.app/Contents/jbr/Contents/Home"; do
    [ -x "$d/bin/java" ] && { echo "$d"; return; }
  done
  if [ -x /usr/libexec/java_home ]; then /usr/libexec/java_home -v 17+ 2>/dev/null && return; fi
  command -v java >/dev/null && dirname "$(dirname "$(readlink -f "$(command -v java)" 2>/dev/null || command -v java)")"
}
find_sdk() {
  for d in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "$HOME/Library/Android/sdk"; do
    [ -n "$d" ] && [ -d "$d/platforms" ] && { echo "$d"; return; }
  done
}

if [ "$app" = 1 ]; then
  java_home="$(find_java || true)"; sdk="$(find_sdk || true)"
  if [ -n "$java_home" ] && [ -n "$sdk" ]; then
    say "[app] Building Aether Kernel Manager (JDK: $java_home, SDK: $sdk)"
    APP_DIR="$ROOT/app/AetherKernelManager"
    [ -f "$APP_DIR/local.properties" ] || echo "sdk.dir=$sdk" > "$APP_DIR/local.properties"
    (cd "$APP_DIR" && JAVA_HOME="$java_home" ANDROID_HOME="$sdk" ./gradlew -q --no-daemon testDebugUnitTest assembleRelease)
    mkdir -p "$ROOT/dist"
    cp "$APP_DIR/app/build/outputs/apk/release/app-release.apk" "$APK"
    say "[app] $APK"
  elif [ -f "$APK" ]; then
    warn "No JDK + Android SDK found (install Android Studio to build the app). Reusing $APK."
  else
    warn "No JDK + Android SDK found and no APK in dist/: the zip will not install the app."
  fi
fi

# --- Kernels (in Docker) ------------------------------------------------------
say "[docker] Preparing the build image ($PLATFORM; the first time downloads ~1.5 GB)"
docker build --platform "$PLATFORM" -t "$IMAGE" "$ROOT/kernel"
docker volume create "$VOLUME" >/dev/null

targets="stock un1ca los23 los24"; [ ${#args[@]} -gt 0 ] && targets="${args[*]}"
say "[docker] Building kernels: $targets (first run clones ~6 GB of source; one to several hours)"
tty=(); [ -t 1 ] && tty=(-t)
# ${a[@]+"${a[@]}"}: empty arrays are an error under set -u in macOS's bash 3.2.
docker run --rm ${tty[@]+"${tty[@]}"} --platform "$PLATFORM" \
  -v "$ROOT":/aether \
  -v "$VOLUME":/work \
  -e WORK=/work ${JOBS:+-e JOBS="$JOBS"} \
  -e APK=/aether/dist/AetherKernelManager-27.0.apk \
  -w /aether/kernel \
  ${AETHER_DOCKER_ARGS:-} \
  "$IMAGE" bash build.sh ${args[@]+"${args[@]}"}

say "Done. Flash this in TWRP:"
ls -1 "$ROOT"/dist/Aether-Kernel-27.0-RioDeJaneiro-SM-G780G*.zip 2>/dev/null | sed 's/^/    /'
say "Rollback zip: $ROOT/dist/Aether-Kernel-Restore-SM-G780G.zip"
