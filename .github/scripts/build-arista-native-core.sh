#!/usr/bin/env bash
set -euo pipefail

SOURCE_DIR="$RUNNER_TEMP/arista-native-core-source"
SOURCE_COMMIT="2588aa7d8eb8879a05ba98f263d13faf4facdaf1"
SOURCE_URL="https://github.com/2dust/AndroidLibXrayLite.git"
OUTPUT="$GITHUB_WORKSPACE/AristaVPN/app/libs/libarista.aar"

rm -rf "$SOURCE_DIR"
git clone --filter=blob:none "$SOURCE_URL" "$SOURCE_DIR"
git -C "$SOURCE_DIR" checkout --detach "$SOURCE_COMMIT"

GO_FILES_COUNT=$(find "$SOURCE_DIR" -maxdepth 1 -type f -name '*.go' | wc -l)
if [[ "$GO_FILES_COUNT" -eq 0 ]]; then
  echo "::error::No native Go source files were found."
  exit 1
fi

for source_file in "$SOURCE_DIR"/*.go; do
  sed -i 's/^package [[:alnum:]_][[:alnum:]_]*$/package aristacore/' "$source_file"
done

MIGRATED_COUNT=$(grep -l '^package aristacore$' "$SOURCE_DIR"/*.go | wc -l)
if [[ "$MIGRATED_COUNT" -ne "$GO_FILES_COUNT" ]]; then
  echo "::error::The native package namespace migration was incomplete."
  exit 1
fi

export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/29.0.14206865"
export PATH="$(go env GOPATH)/bin:$PATH"

go install golang.org/x/mobile/cmd/gomobile@v0.0.0-20261117202452-47699113848a
gomobile init

mkdir -p "$(dirname "$OUTPUT")"
(
  cd "$SOURCE_DIR"
  gomobile bind -v -androidapi 24 -trimpath \
    -javapkg com.arista.nativecore -ldflags='-s -w -buildid= -checklinkname=0' \
    -o "$OUTPUT" ./
)

test -s "$OUTPUT"
unzip -p "$OUTPUT" classes.jar > "$RUNNER_TEMP/arista-native-classes.jar"
jar tf "$RUNNER_TEMP/arista-native-classes.jar" > "$RUNNER_TEMP/arista-native-classes.txt"

for class_name in Aristacore CoreController CoreCallbackHandler ProcessFinder; do
  if ! grep -Fxq "com/arista/nativecore/aristacore/$class_name.class" "$RUNNER_TEMP/arista-native-classes.txt"; then
    echo "::error::Expected generated API class is missing: $class_name"
    exit 1
  fi
done

if ! grep -q '^com/arista/nativecore/aristacore/' "$RUNNER_TEMP/arista-native-classes.txt"; then
  echo "::error::The generated AAR does not expose the new native package."
  exit 1
fi

echo "Arista native core built and API namespace verified."
