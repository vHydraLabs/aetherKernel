#!/usr/bin/env bash
# Aether Kernel 27.0 - Rio de Janeiro: build everything with one command.
#
#   ./build.sh            app + all four kernels -> one flashable zip
#   ./build.sh --no-app   kernels only (the zip then installs no app)
#   ./build.sh un1ca      app + only the listed kernel(s), see kernel/build.sh
#
# Output in dist/:
#   Aether-Kernel-27.0-RioDeJaneiro-SM-G780G.zip   flash in recovery: detects the
#       installed ROM (stock One UI 5.1, UN1CA One UI 8, LineageOS 23.x / 24.x),
#       backs up boot/dtbo, flashes the matching kernel and installs the app
#   Aether-Kernel-Restore-SM-G780G.zip               puts the backup back
#   AetherKernelManager-27.0.apk, *.config, SHA256SUMS
#
# Requirements: docs/BUILDING.md (kernel toolchains; JDK 17+ and the Android
# SDK for the app). Environment: WORK, JOBS as in kernel/build.sh.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

app=1; args=()
for a in "$@"; do
  case "$a" in
    --no-app) app=0 ;;
    *) args+=("$a") ;;
  esac
done

if [ "$app" = 1 ]; then
  printf '\033[1;36m==>\033[0m [app] Building Aether Kernel Manager\n'
  APP_DIR="$ROOT/app/AetherKernelManager"
  if [ ! -f "$APP_DIR/local.properties" ]; then
    sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
    [ -n "$sdk" ] || { echo "error: set ANDROID_HOME, or use --no-app" >&2; exit 1; }
    echo "sdk.dir=$sdk" > "$APP_DIR/local.properties"
  fi
  (cd "$APP_DIR" && ./gradlew -q --no-daemon testDebugUnitTest assembleRelease)
  mkdir -p "$ROOT/dist"
  cp "$APP_DIR/app/build/outputs/apk/release/app-release.apk" "$ROOT/dist/AetherKernelManager-27.0.apk"
fi

exec bash "$ROOT/kernel/build.sh" "${args[@]}"
