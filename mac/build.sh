#!/bin/bash
# Builds mac/build/Live News.app. Needs Xcode and xcodegen (brew install xcodegen).
set -euo pipefail
cd "$(dirname "$0")"
xcodegen generate --quiet
xcodebuild -project LiveNews.xcodeproj -scheme LiveNews -configuration Release \
  -derivedDataPath build/derived -quiet build
rm -rf "build/Live News.app"
cp -R "build/derived/Build/Products/Release/Live News.app" build/
echo "Built: $PWD/build/Live News.app"
