#!/usr/bin/env bash
set -euo pipefail

EXPECTED_BRANCH=arista-vpn-redesign
git config user.name "github-actions[bot]"
git config user.email "41898282+github-actions[bot]@users.noreply.github.com"
[[ "${GITHUB_REF_NAME:-}" == "$EXPECTED_BRANCH" ]] || { echo "Wrong branch"; exit 1; }

SOURCE=hev-socks5-tunnel
DEST=native/hev-socks5-tunnel

if [[ -d "$DEST/src/core" && -d "$DEST/third-part/yaml" && -d "$DEST/third-part/lwip" && -d "$DEST/third-part/hev-task-system" ]]; then
  echo "Hev sources are already vendored."
  exit 0
fi

for path in "$SOURCE/src/core" "$SOURCE/third-part/yaml" "$SOURCE/third-part/lwip" "$SOURCE/third-part/hev-task-system"; do
  [[ -d "$path" ]] || { echo "::error::Required Hev source dependency is missing: $path"; exit 1; }
done

mkdir -p "$DEST"
tar -C "$SOURCE" --exclude='.git' --exclude='.gitmodules' -cf - . | tar -C "$DEST" -xf -

for path in src/core third-part/yaml third-part/lwip third-part/hev-task-system; do
  [[ -d "$DEST/$path" ]] || { echo "::error::Vendoring failed: $DEST/$path"; exit 1; }
done
rm -f "$DEST/.gitmodules"

git rm -f "$SOURCE"
rm -f .gitmodules

git add "$DEST"
git add -A
git diff --cached --quiet && { echo "Nothing to commit"; exit 0; }
git commit -m "Vendor Hev tunnel and native dependencies"
git push origin "HEAD:$EXPECTED_BRANCH"
