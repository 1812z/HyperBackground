#!/usr/bin/env bash
set -euo pipefail
PROJECT_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$PROJECT_DIR"
if command -v sdkmanager >/dev/null 2>&1; then
    sdkmanager "platforms;android-37.2" "build-tools;37.0.0" >/dev/null
fi
bash "$PROJECT_DIR/gradlew" --no-daemon :app:assembleRelease
mkdir -p "$PROJECT_DIR/dist"
APK="$(find "$PROJECT_DIR/app/build/outputs/apk/release" -maxdepth 1 -type f -name '*.apk' | head -n 1)"
test -n "$APK"
VERSION="$(sed -n 's/^[[:space:]]*versionName = "\([^"]*\)"/\1/p' "$PROJECT_DIR/app/build.gradle.kts" | head -n 1)"
test -n "$VERSION"
TARGET="$PROJECT_DIR/dist/HyperBackground-v$VERSION.apk"
cp "$APK" "$TARGET"
echo "Built: $TARGET"
