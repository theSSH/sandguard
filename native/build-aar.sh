#!/usr/bin/env bash
# Builds sandguard-proxy.aar from the Go tunnel package and drops it where the
# Android module expects it (app/libs/). Requires the Android NDK: gomobile
# compiles the Go runtime for each ABI.
#
#   ANDROID_HOME=~/Android/Sdk ANDROID_NDK_HOME=~/Android/Sdk/ndk/26.1.10909125 ./build-aar.sh
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
out="${1:-$here/../app/libs/sandguard-proxy.aar}"
targets="${SANDGUARD_TARGETS:-android/arm64,android/arm,android/amd64}"

if [[ -z "${ANDROID_NDK_HOME:-}" && -z "${ANDROID_NDK_ROOT:-}" ]]; then
  echo "set ANDROID_NDK_HOME (or ANDROID_NDK_ROOT) to an installed NDK" >&2
  exit 1
fi

cd "$here/sandguardproxy"

echo "==> go test"
go test ./...

# `go install`, not `go run`: `gomobile init` builds gobind and puts it beside
# whichever gomobile binary ran it, and `go run` builds a fresh one in a fresh
# cache directory each time - so a `go run ... bind` afterwards looks in a place
# nothing was installed into and says "gobind was not found".
echo "==> installing gomobile"
go install golang.org/x/mobile/cmd/gomobile@latest
go install golang.org/x/mobile/cmd/gobind@latest
export PATH="$(go env GOPATH)/bin:$PATH"
gomobile init

mkdir -p "$(dirname "$out")"
echo "==> gomobile bind -> $out"
gomobile bind \
  -target="$targets" \
  -androidapi 24 \
  -o "$out" \
  -trimpath \
  -ldflags="-s -w" \
  .

echo "built $out for $targets"
