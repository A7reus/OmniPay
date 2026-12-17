#!/usr/bin/env bash
# Publishes the version in gradle.properties as a GitHub release. See "Releases" in README.md.
# With --dry-run it does everything except tagging and publishing.
set -euo pipefail
cd "$(dirname "$0")/.."
fail() { echo "✗ $*" >&2; exit 1; }
dry=${1:-}

version=$(sed -n 's/^omnipay\.version=//p' gradle.properties)
tag="v$version"
apk="dist/OmniPay-$version.apk"
sdk=${ANDROID_HOME:-$(sed -n 's/^sdk\.dir=//p' local.properties)}
tools=$(ls -d "$sdk"/build-tools/* | sort -V | tail -1)

# 1. What is published must be exactly what is on GitHub.
[ -f keystore.properties ] || fail "keystore.properties is missing, so the APK can't be signed"
notes=$(awk -v v="$version" '/^## /{on = ($2 == v); next} on' CHANGELOG.md)
[ -n "${notes//[[:space:]]/}" ] || fail "CHANGELOG.md has no section for $version"
if [ "$dry" != --dry-run ]; then
  [ -z "$(git status --porcelain)" ] || fail "commit your changes first"
  git fetch -q --tags origin
  [ "$(git rev-parse HEAD)" = "$(git rev-parse origin/main)" ] || fail "HEAD isn't origin/main; push or pull first"
  ! git rev-parse -q --verify "refs/tags/$tag" >/dev/null || fail "$tag already exists; raise omnipay.version"
fi

# 2. Test and build. Always against the team's server, whatever local.properties says.
mv local.properties local.properties.release-backup
trap 'mv -f local.properties.release-backup local.properties' EXIT
echo "sdk.dir=$sdk" > local.properties
./gradlew testDebugUnitTest lintRelease assembleRelease -Pabi=arm64-v8a,armeabi-v7a
mkdir -p dist
cp app/build/outputs/apk/release/app-release.apk "$apk"

# 3. Check the file itself.
"$tools/apksigner" verify "$apk" || fail "the APK isn't signed properly"
badging=$("$tools/aapt2" dump badging "$apk")
grep -q "versionName='$version'" <<<"$badging" || fail "the APK has another version"
! grep -q application-debuggable <<<"$badging" || fail "the APK is debuggable"
python3 tools/check_apk_secrets.py "$apk"

(cd dist && sha256sum "$(basename "$apk")" | tee "$(basename "$apk").sha256")
[ "$dry" != --dry-run ] || { echo "✓ Dry run: $apk is ready, nothing was published"; exit 0; }

# 4. Publish.
git tag -a "$tag" -m "OmniPay $version"
git push -q origin "$tag"
gh release create "$tag" "$apk" "$apk.sha256" --verify-tag --title "OmniPay $version" --notes "$notes"
