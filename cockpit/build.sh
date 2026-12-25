#!/usr/bin/env bash
set -euo pipefail

# DriveCockpit & EcoSport Cockpit two-variant builder
# Usage:
#   ./build.sh --variant ecosport [--emu] [--no-voice-model]
#   ./build.sh --variant general  [--emu] [--abi universal|armeabi-v7a|arm64-v8a|x86_64] [--no-voice-model]
#   ./build.sh --all              (builds ecosport + general release-ready & emu APKs)
#
# Env overrides:
#   VOSK_MODEL_ZIP  Path to a Vosk model .zip to bundle as assets/voice-model.zip
#   VOSK_MODEL_URL  URL to download if models_voice/voice-model.zip is absent

DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$DIR/.." && pwd)"
DIST_DIR="$ROOT/dist"
SDK="${ANDROID_HOME:-/home/dahal/Android/Sdk}"
BT="$SDK/build-tools/${BUILD_TOOLS_VERSION:-35.0.0}"
PLATFORM="$SDK/platforms/android-35/android.jar"
export JAVA_HOME="${JAVA_HOME:-/opt/android-studio/jbr}"
export PATH="$JAVA_HOME/bin:$PATH"
JAVAC="$JAVA_HOME/bin/javac"
KEYTOOL="$JAVA_HOME/bin/keytool"
KEYSTORE="${KEYSTORE_PATH:-$DIR/debug.keystore}"
VOSK_AAR="$ROOT/libs_voice/vosk-android.aar"
JNA_AAR="$ROOT/libs_voice/jna.aar"
VOSK_AAR_URL="${VOSK_AAR_URL:-https://repo1.maven.org/maven2/com/alphacephei/vosk-android/0.3.75/vosk-android-0.3.75.aar}"
JNA_AAR_URL="${JNA_AAR_URL:-https://repo1.maven.org/maven2/net/java/dev/jna/jna/5.19.1/jna-5.19.1.aar}"
MODEL_ZIP="${VOSK_MODEL_ZIP:-$ROOT/models_voice/voice-model.zip}"
VOSK_MODEL_URL="${VOSK_MODEL_URL:-https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip}"

ensure_voice_deps() {
    mkdir -p "$ROOT/libs_voice"
    if [ ! -f "$VOSK_AAR" ] && command -v curl >/dev/null 2>&1; then
        echo "Downloading 16KB-aligned vosk-android AAR..."
        curl -fSL -o "$VOSK_AAR.tmp" "$VOSK_AAR_URL" && mv "$VOSK_AAR.tmp" "$VOSK_AAR"
    fi
    if [ ! -f "$JNA_AAR" ] && command -v curl >/dev/null 2>&1; then
        echo "Downloading 16KB-aligned JNA AAR..."
        curl -fSL -o "$JNA_AAR.tmp" "$JNA_AAR_URL" && mv "$JNA_AAR.tmp" "$JNA_AAR"
    fi
    if [ "$BUNDLE_VOICE_MODEL" -eq 1 ] && [ ! -f "$MODEL_ZIP" ]; then
        if ! command -v curl >/dev/null 2>&1; then
            echo "ERROR: $MODEL_ZIP not found and curl is unavailable. Pass --no-voice-model or set VOSK_MODEL_ZIP." >&2
            exit 1
        fi
        mkdir -p "$(dirname "$MODEL_ZIP")"
        echo "Downloading offline Vosk model from $VOSK_MODEL_URL..."
        curl -fSL -o "$MODEL_ZIP.tmp" "$VOSK_MODEL_URL" && mv "$MODEL_ZIP.tmp" "$MODEL_ZIP"
    fi
}

build_one() {
    local VARIANT="$1"
    local EMU_MODE="$2"
    local ABI_MODE="$3"

    local V_DIR="$DIR/variants/$VARIANT"
    if [ ! -d "$V_DIR" ]; then
        echo "ERROR: Unknown variant '$VARIANT' (expected 'ecosport' or 'general')" >&2
        exit 1
    fi

    local APP_ID OUT_NAME
    if [ "$VARIANT" = "ecosport" ]; then
        APP_ID="com.ecosport.cockpit"
        OUT_NAME="EcoSportCockpit"
    else
        APP_ID="com.drivecockpit.app"
        OUT_NAME="DriveCockpit"
    fi
    if [ "$EMU_MODE" -eq 1 ]; then
        OUT_NAME="${OUT_NAME}_emu"
        ABI_MODE="x86_64"
    fi

    local OUT_APK="$DIST_DIR/${OUT_NAME}.apk"
    local BUILD_DIR="$DIR/build/${VARIANT}_${ABI_MODE}"
    mkdir -p "$BUILD_DIR/res" "$BUILD_DIR/gen" "$BUILD_DIR/obj" "$BUILD_DIR/dex" "$BUILD_DIR/native" "$DIST_DIR"

    if [ ! -f "$KEYSTORE" ]; then
        "$KEYTOOL" -genkeypair -v -keystore "$KEYSTORE" \
            -storepass drivecockpit -alias drivecockpit -keypass drivecockpit \
            -keyalg RSA -keysize 2048 -validity 10000 \
            -dname "CN=DriveCockpit, O=OpenCockpit, C=NP"
    fi

    local KS_ALIAS="${KEY_ALIAS:-}"
    local KS_PASS="${KEYSTORE_PASS:-}"
    local KS_KEY_PASS="${KEY_PASS:-$KS_PASS}"
    if [ -z "$KS_ALIAS" ] || [ -z "$KS_PASS" ]; then
        KS_ALIAS="ecosport"
        KS_PASS="ecosport"
        if ! "$KEYTOOL" -list -keystore "$KEYSTORE" -storepass "$KS_PASS" -alias "$KS_ALIAS" >/dev/null 2>&1; then
            KS_ALIAS="drivecockpit"
            KS_PASS="drivecockpit"
        fi
        KS_KEY_PASS="$KS_PASS"
    fi

    rm -rf "$BUILD_DIR/res/"* "$BUILD_DIR/gen/"* "$BUILD_DIR/obj/"* "$BUILD_DIR/dex/"* "$BUILD_DIR/native/"* "$BUILD_DIR/assets"
    mkdir -p "$BUILD_DIR/assets"
    cp -a "$DIR/assets/." "$BUILD_DIR/assets/"
    if [ "$BUNDLE_VOICE_MODEL" -eq 1 ]; then
        cp "$MODEL_ZIP" "$BUILD_DIR/assets/voice-model.zip"
    fi

    # Compile shared common drawables + variant-specific resources (variant overrides common on conflict)
    "$BT/aapt2" compile --dir "$DIR/res-common" -o "$BUILD_DIR/res/common.zip"
    "$BT/aapt2" compile --dir "$V_DIR/res" -o "$BUILD_DIR/res/variant.zip"

    "$BT/aapt2" link \
        -I "$PLATFORM" \
        --manifest "$V_DIR/AndroidManifest.xml" \
        --rename-manifest-package "$APP_ID" \
        --java "$BUILD_DIR/gen" \
        -A "$BUILD_DIR/assets" \
        -0 .ogg \
        -0 .wav \
        -0 .zip \
        --auto-add-overlay \
        -o "$BUILD_DIR/unaligned.apk" \
        "$BUILD_DIR/res/common.zip" \
        "$BUILD_DIR/res/variant.zip"

    local JAVA_FILES=()
    while IFS= read -r -d '' f; do JAVA_FILES+=("$f"); done < <(
        find "$DIR/src/shared" "$V_DIR/src" "$BUILD_DIR/gen" -name "*.java" -print0
    )

    local LIB_CP="$PLATFORM:$DIR/libs/vosk.jar:$DIR/libs/jna.jar"
    "$JAVAC" --release 11 -Xlint:deprecation -Xlint:unchecked \
        -classpath "$LIB_CP" \
        -d "$BUILD_DIR/obj" \
        "${JAVA_FILES[@]}"

    local CLASS_FILES=()
    while IFS= read -r -d '' f; do CLASS_FILES+=("$f"); done < <(find "$BUILD_DIR/obj" -name "*.class" -print0)

    "$BT/d8" --lib "$PLATFORM" --min-api 26 --output "$BUILD_DIR/dex" \
        "${CLASS_FILES[@]}" \
        "$DIR/libs/vosk.jar" \
        "$DIR/libs/jna.jar"

    cp "$BUILD_DIR/unaligned.apk" "$BUILD_DIR/with_dex.apk"
    (cd "$BUILD_DIR/dex" && zip -q "$BUILD_DIR/with_dex.apk" classes*.dex)

    add_abi() {
        local abi="$1"
        mkdir -p "$BUILD_DIR/native/lib/$abi"
        if [ -f "$VOSK_AAR" ] && [ -f "$JNA_AAR" ]; then
            unzip -p "$VOSK_AAR" "jni/$abi/libvosk.so" > "$BUILD_DIR/native/lib/$abi/libvosk.so"
            unzip -p "$JNA_AAR" "jni/$abi/libjnidispatch.so" > "$BUILD_DIR/native/lib/$abi/libjnidispatch.so"
        elif [ -f "$DIR/jni/$abi/libvosk.so" ] && [ -f "$DIR/jni/$abi/libjnidispatch.so" ]; then
            cp "$DIR/jni/$abi/"*.so "$BUILD_DIR/native/lib/$abi/"
        fi
    }

    if [ "$ABI_MODE" = "universal" ]; then
        add_abi "armeabi-v7a"
        add_abi "arm64-v8a"
    else
        add_abi "$ABI_MODE"
    fi

    if [ -d "$BUILD_DIR/native/lib" ]; then
        (cd "$BUILD_DIR/native" && zip -q -0 -r "$BUILD_DIR/with_dex.apk" lib)
    fi

    "$BT/zipalign" -P 16 -f 4 "$BUILD_DIR/with_dex.apk" "$BUILD_DIR/aligned.apk"

    "$BT/apksigner" sign \
        --ks "$KEYSTORE" \
        --ks-key-alias "$KS_ALIAS" \
        --ks-pass "pass:$KS_PASS" \
        --key-pass "pass:$KS_KEY_PASS" \
        --out "$OUT_APK" \
        "$BUILD_DIR/aligned.apk"

    "$BT/apksigner" verify "$OUT_APK" >/dev/null
    echo "BUILT: $OUT_APK  (variant=$VARIANT id=$APP_ID abi=$ABI_MODE)"
    ls -lh "$OUT_APK"
}

VARIANT="ecosport"
EMU_MODE=0
ABI_MODE=""
BUILD_ALL=0
BUNDLE_VOICE_MODEL=1

while [ $# -gt 0 ]; do
    case "$1" in
        --variant) VARIANT="$2"; shift 2 ;;
        --emu) EMU_MODE=1; shift ;;
        --abi) ABI_MODE="$2"; shift 2 ;;
        --all) BUILD_ALL=1; shift ;;
        --no-voice-model) BUNDLE_VOICE_MODEL=0; shift ;;
        *) echo "Unknown arg: $1" >&2; exit 1 ;;
    esac
done

ensure_voice_deps

if [ "$BUILD_ALL" -eq 1 ]; then
    build_one ecosport 0 armeabi-v7a
    build_one ecosport 1 x86_64
    build_one general 0 universal
    build_one general 1 x86_64
else
    if [ -z "$ABI_MODE" ]; then
        if [ "$VARIANT" = "general" ]; then ABI_MODE="universal"; else ABI_MODE="armeabi-v7a"; fi
    fi
    build_one "$VARIANT" "$EMU_MODE" "$ABI_MODE"
fi
