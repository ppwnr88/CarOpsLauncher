#!/usr/bin/env bash
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}"
sdk_version="${CAROPS_BUILD_TOOLS:-35.0.0}"
tools="$sdk/build-tools/$sdk_version"
android="$sdk/platforms/android-35/android.jar"
src="$root/app/src/main"
dist="$root/dist"
keys="$root/keys"
if [[ -z "${JAVA_HOME:-}" && -x /usr/libexec/java_home ]]; then
    export JAVA_HOME="$(/usr/libexec/java_home -v 17)"
fi
java_bin="${JAVA_HOME:+$JAVA_HOME/bin/}"
if [[ ! -x "$tools/aapt2" || ! -f "$android" ]]; then
    echo "Install Android SDK Platform 35 and Build Tools $sdk_version, then set ANDROID_SDK_ROOT." >&2
    exit 1
fi

build="$(mktemp -d "${TMPDIR:-/tmp}/carops-build.XXXXXX")"
trap 'rm -rf "$build"' EXIT
mkdir -p "$build"/{generated,classes,dex} "$dist"
(umask 077 && mkdir -p "$keys")

"$tools/aapt2" compile --dir "$src/res" -o "$build/res.zip"
version="$(date -u +%Y.%m.%d.%H%M)"
code="$(( ($(date -u +%s) - 1577836800) / 60 ))"
"$tools/aapt2" link -I "$android" --manifest "$src/AndroidManifest.xml" \
    --java "$build/generated" --custom-package io.github.homelouis.carops -A "$src/assets" --min-sdk-version 28 --target-sdk-version 34 \
    --version-code "$code" --version-name "$version" -o "$build/base.apk" "$build/res.zip"

find "$src/java" "$build/generated" -name '*.java' -print0 > "$build/sources"
sources=()
while IFS= read -r -d '' source; do sources+=("$source"); done < "$build/sources"
"${java_bin}javac" -encoding UTF-8 -source 11 -target 11 -classpath "$android" \
    -d "$build/classes" "${sources[@]}"
"${java_bin}jar" -cf "$build/classes.jar" -C "$build/classes" .
"$tools/d8" --release --min-api 28 --lib "$android" --output "$build/dex" "$build/classes.jar"
(cd "$build/dex" && zip -q "$build/base.apk" ./*.dex)
"$tools/zipalign" -f 4 "$build/base.apk" "$build/aligned.apk"

# Match the Windows build key so both builds can update the same installation.
key="$keys/alpha-home.jks"
if [[ ! -f "$key" ]]; then
    (umask 077 && "${java_bin}keytool" -genkeypair -keystore "$key" -storepass alphahome \
        -keypass alphahome -alias home -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Alpha Home')
fi
"$tools/apksigner" sign --ks "$key" --ks-pass pass:alphahome --out "$build/carops-launcher.apk" "$build/aligned.apk"
"$tools/apksigner" verify "$build/carops-launcher.apk"
mv "$build/carops-launcher.apk" "$dist/carops-launcher.apk"
printf '%s\n' "$dist/carops-launcher.apk"
