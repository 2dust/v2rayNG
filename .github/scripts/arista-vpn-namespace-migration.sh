#!/usr/bin/env bash
set -euo pipefail

EXPECTED_BRANCH="arista-vpn-redesign"
if [[ "${GITHUB_REF_NAME:-}" != "$EXPECTED_BRANCH" ]]; then
  echo "Refusing to run outside $EXPECTED_BRANCH"
  exit 1
fi

git config user.name "github-actions[bot]"
git config user.email "41898282+github-actions[bot]@users.noreply.github.com"

# Rename the app's own namespace and identifiers, while preserving the upstream
# Xray AAR artifact name and upstream download coordinates.
python3 - <<'PY'
from pathlib import Path
import re

root = Path(".")
skip = {".git", ".gradle", "build", ".idea"}
text_ext = {
    ".kt", ".java", ".kts", ".gradle", ".xml", ".properties", ".pro",
    ".json", ".sh", ".yml", ".yaml", ".md", ".txt", ".toml", ".html",
    ".css", ".js", ".py", ". C", ".c", ".h", ".mk", ".cfg"
}
replacements = [
    ("com.v2ray.ang", "com.arista.vpn"),
    ("com/v2ray/ang", "com/arista/vpn"),
    ("V2rayNShareItem", "AristaShareItem"),
    ("V2rayNFmt", "AristaFmt"),
    ("V2rayConfig", "AristaConfig"),
    ("v2ray_config", "arista_config"),
    ("v2rayng", "aristavpn"),
]
for path in root.rglob("*"):
    if not path.is_file() or any(part in skip for part in path.parts):
        continue
    if path.suffix.lower() not in text_ext and path.name not in {"Dockerfile"}:
        continue
    try:
        data = path.read_text(encoding="utf-8")
    except (UnicodeDecodeError, OSError):
        continue
    updated = data
    for old, new in replacements:
        updated = updated.replace(old, new)
    if updated != data:
        path.write_text(updated, encoding="utf-8")
PY

# Move Kotlin source and test packages to match the new namespace.
for root in AristaVPN/app/src/main/java AristaVPN/app/src/test/java AristaVPN/app/src/androidTest/java; do
  if [[ -d "$root/com/v2ray/ang" ]]; then
    mkdir -p "$root/com/arista"
    mv "$root/com/v2ray/ang" "$root/com/arista/vpn"
    find "$root/com/v2ray" -depth -type d -empty -delete 2>/dev/null || true
  fi
done

# Rename files whose own names still carry the old application branding.
while IFS= read -r -d '' file; do
  dir="$(dirname "$file")"
  base="$(basename "$file")"
  new="$base"
  new="${new//V2rayNShareItem/AristaShareItem}"
  new="${new//V2rayNFmt/AristaFmt}"
  new="${new//V2rayConfig/AristaConfig}"
  new="${new//v2ray_config/arista_config}"
  if [[ "$new" != "$base" ]]; then mv "$file" "$dir/$new"; fi
done < <(find AristaVPN/app -type f -print0)

# Keep namespace and application ID aligned for generated R/BuildConfig classes.
grep -q 'namespace = "com.arista.vpn"' AristaVPN/app/build.gradle.kts
grep -q 'applicationId = "com.arista.vpn"' AristaVPN/app/build.gradle.kts

# No old app package, URI scheme, or first-party config/class names may remain.
if git grep -n -I -E 'com[./]v2ray[./]ang|v2rayng|v2ray_config|V2rayConfig|V2rayNShareItem|V2rayNFmt' -- ':!.github/scripts/arista-vpn-namespace-migration.sh'; then
  echo "::error::Legacy app namespace identifiers remain."
  exit 1
fi

git add -A
if git diff --cached --quiet; then
  echo "No migration changes to commit."
  exit 0
fi
git commit -m "Migrate app namespace to com.arista.vpn"
git push origin "HEAD:$EXPECTED_BRANCH"
