#!/usr/bin/env bash
set -euo pipefail

EXPECTED_BRANCH=arista-vpn-redesign
[[ "${GITHUB_REF_NAME:-}" == "$EXPECTED_BRANCH" ]] || { echo "Wrong branch"; exit 1; }

git config user.name "github-actions[bot]"
git config user.email "41898282+github-actions[bot]@users.noreply.github.com"

mapfile -d '' files < <(git grep -Ilz -E 'com[./]v2ray[./]ang|v2rayng|v2ray_config|V2rayConfig|V2rayNShareItem|V2rayNFmt|V2Ray' -- . ':!.github/scripts/arista-vpn-namespace-migration.sh' || true)
if (("${#files[@]}" > 0)); then
  perl -pi -e 's/V2Ray/Xray/g' "${files[@]}"
  perl -pi -e '
    s/com\.v2ray\.ang/com.arista.vpn/g;
    s{com/v2ray/ang}{com/arista/vpn}g;
    s/V2rayNShareItem/AristaShareItem/g;
    s/V2rayNFmt/AristaFmt/g;
    s/V2rayConfig/AristaConfig/g;
    s/v2ray_config/arista_config/g;
    s/v2rayng/aristavpn/g;
  ' "${files[@]}"
fi

for src in AristaVPN/app/src/main/java AristaVPN/app/src/test/java AristaVPN/app/src/androidTest/java; do
  if [[ -d "$src/com/v2ray/ang" ]]; then
    mkdir -p "$src/com/arista"
    mv "$src/com/v2ray/ang" "$src/com/arista/vpn"
    find "$src/com/v2ray" -depth -type d -empty -delete 2>/dev/null || true
  fi
done

while IFS= read -r -d '' file; do
  dir="$(dirname "$file")"
  base="$(basename "$file")"
  case "$base" in
    V2rayNShareItem*) new="${base/V2rayNShareItem/AristaShareItem}" ;;
    V2rayNFmt*) new="${base/V2rayNFmt/AristaFmt}" ;;
    V2rayConfig*) new="${base/V2rayConfig/AristaConfig}" ;;
    v2ray_config*) new="${base/v2ray_config/arista_config}" ;;
    *) continue ;;
  esac
  mv "$file" "$dir/$new"
done < <(find AristaVPN/app -type f -print0)

grep -q 'namespace = "com.arista.vpn"' AristaVPN/app/build.gradle.kts
grep -q 'applicationId = "com.arista.vpn"' AristaVPN/app/build.gradle.kts
if git grep -n -I -E 'com[./]v2ray[./]ang|v2rayng|v2ray_config|V2rayConfig|V2rayNShareItem|V2rayNFmt' -- . ':!.github/scripts/arista-vpn-namespace-migration.sh'; then
  echo "::error::Legacy application identifiers remain."
  exit 1
fi

git add -A
git diff --cached --quiet && { echo "Nothing to commit"; exit 0; }
git commit -m "Migrate app namespace to com.arista.vpn"
git push origin "HEAD:$EXPECTED_BRANCH"
