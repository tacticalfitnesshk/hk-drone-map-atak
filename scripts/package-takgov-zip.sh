#!/usr/bin/env bash
set -euo pipefail

# Packages a clean source ZIP ready for upload to the TAK.gov Third-Party Plugin Pipeline
# (https://tak.gov/user_builds) for official ATAK-CIV 5.7.0 release signing.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PLUGIN_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
PLUGIN_NAME="$(basename "$PLUGIN_DIR")"
OUT_DIR="${1:-/Users/jy/Projects/ATAK/dist}"
OUT_ZIP="${OUT_DIR}/${PLUGIN_NAME}-takgov-pipeline.zip"

mkdir -p "$OUT_DIR"
rm -f "$OUT_ZIP"

STAGE_DIR="$(mktemp -d)"
trap 'rm -rf "$STAGE_DIR"' EXIT

mkdir -p "$STAGE_DIR/$PLUGIN_NAME"

# Copy strictly the clean Android/Gradle plugin project files required by TAK.gov
cp -R "$PLUGIN_DIR/app" "$STAGE_DIR/$PLUGIN_NAME/"
cp -R "$PLUGIN_DIR/gradle" "$STAGE_DIR/$PLUGIN_NAME/"
cp "$PLUGIN_DIR/build.gradle" \
   "$PLUGIN_DIR/settings.gradle" \
   "$PLUGIN_DIR/gradle.properties" \
   "$PLUGIN_DIR/gradlew" \
   "$PLUGIN_DIR/gradlew.bat" \
   "$PLUGIN_DIR/template.local.properties" \
   "$PLUGIN_DIR/README.md" \
   "$STAGE_DIR/$PLUGIN_NAME/"

# Ensure gradlew is executable
chmod +x "$STAGE_DIR/$PLUGIN_NAME/gradlew"

# Strip any build outputs, caches, generated files, or macOS metadata
rm -rf \
  "$STAGE_DIR/$PLUGIN_NAME/app/build" \
  "$STAGE_DIR/$PLUGIN_NAME/app/proguard-gradle-repackage.txt" \
  "$STAGE_DIR/$PLUGIN_NAME/local.properties" \
  "$STAGE_DIR/$PLUGIN_NAME/.gradle" \
  "$STAGE_DIR/$PLUGIN_NAME/.takdev"
find "$STAGE_DIR" -name '.DS_Store' -delete
find "$STAGE_DIR" -name '*.apk' -delete
find "$STAGE_DIR" -name '*.keystore' -delete

(cd "$STAGE_DIR" && zip -rq "$OUT_ZIP" "$PLUGIN_NAME")

echo "Created TAK.gov Third-Party Pipeline archive:"
echo "  $OUT_ZIP"
ls -lh "$OUT_ZIP"
