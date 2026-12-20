#!/usr/bin/env bash
# Tests the DSP package, builds the iPhone app without signing, and packs it as an .ipa.
# Usage: ios/scripts/build_ipa.sh 3.3.0 30300
set -euo pipefail

VERSION="${1:?version like 3.3.0}"
CODE="${2:?build number like 30300}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

# GitHub shows ::error lines as annotations, which is how a failed build can be read without the full log.
annotate() { # $1 title, $2 logfile
  grep -E "error:|error\b.*:|Fatal error|failed" "$2" | sed -E 's/%/%25/g' | awk '!seen[$0]++' | head -8 |
    while IFS= read -r line; do echo "::error title=$1::${line:0:400}"; done
}

echo "== DSP tests (swift test)"
if ! (cd Packages/SonaricDSP && swift test) > test.log 2>&1; then
  tail -40 test.log
  annotate "swift test" test.log
  exit 1
fi
grep -E "Executed [0-9]+ tests" test.log | tail -1

echo "== Generate the Xcode project"
xcodegen generate --spec project.yml

echo "== Build for iPhone (unsigned)"
rm -rf build dist
if ! xcodebuild -project Sonaric.xcodeproj -scheme Sonaric -configuration Release \
    -sdk iphoneos -destination 'generic/platform=iOS' -derivedDataPath build \
    MARKETING_VERSION="$VERSION" CURRENT_PROJECT_VERSION="$CODE" \
    CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY="" \
    build > build.log 2>&1; then
  tail -60 build.log
  annotate "xcodebuild" build.log
  exit 1
fi
grep -E "warning:" build.log | awk '!seen[$0]++' | head -20 || true

APP="build/Build/Products/Release-iphoneos/Sonaric.app"
test -d "$APP"
plutil -p "$APP/Info.plist" | grep -E "CFBundleShortVersionString|CFBundleVersion|MinimumOSVersion|CFBundleIdentifier|NSMicrophoneUsageDescription|UIBackgroundModes|UIFileSharingEnabled|audio"
lipo -info "$APP/Sonaric"
test -f "$APP/Assets.car"

# Hard checks: a wrong version, a missing mic text or a missing background mode would only show up on a phone.
PB=/usr/libexec/PlistBuddy
check() { # $1 key, $2 expected
  got="$($PB -c "Print :$1" "$APP/Info.plist" 2>/dev/null || true)"
  if [ "$got" != "$2" ]; then echo "::error title=Info.plist::$1 is '$got', expected '$2'"; exit 1; fi
}
check CFBundleShortVersionString "$VERSION"
check CFBundleVersion "$CODE"
check CFBundleIdentifier "app.sonaric.recorder"
check MinimumOSVersion "16.0"
check UIFileSharingEnabled "true"
check UIBackgroundModes:0 "audio"
$PB -c "Print :NSMicrophoneUsageDescription" "$APP/Info.plist" > /dev/null
lipo -info "$APP/Sonaric" | grep -q arm64
# The icon must really be inside the compiled asset catalog.
xcrun assetutil --info "$APP/Assets.car" | grep -q '"Name" : "AppIcon"'

echo "== Pack the .ipa"
mkdir -p dist/Payload
cp -R "$APP" dist/Payload/
(cd dist && zip -qry "Sonaric-v${VERSION}-unsigned.ipa" Payload && rm -rf Payload)
(cd dist && shasum -a 256 "Sonaric-v${VERSION}-unsigned.ipa" > "Sonaric-v${VERSION}-unsigned.ipa.sha256")
ls -l dist
