#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd -- "${SCRIPT_DIR}/.." && pwd)"
TOOLS_DIR="${ANDROID_BUILD_TOOLS_DIR:-${XDG_DATA_HOME:-${HOME}/.local/share}/android-build-tools}"
SDK_ROOT="${ANDROID_SDK_ROOT:-${HOME}/Android/Sdk}"
JAVA_HOME="${JAVA_HOME:-${TOOLS_DIR}/jdk21}"
GRADLE_BIN="${GRADLE_BIN:-${TOOLS_DIR}/gradle/gradle-8.5/bin/gradle}"
BUILD_TYPE="${1:-debug}"

case "${BUILD_TYPE}" in
  debug|release) ;;
  *) echo "Uso: $0 [debug|release]" >&2; exit 2 ;;
esac

if [[ ! -x "${GRADLE_BIN}" ]]; then
  if command -v gradle >/dev/null 2>&1; then
    GRADLE_BIN="$(command -v gradle)"
  else
    echo "No encuentro Gradle 8.5. Instálalo o define GRADLE_BIN." >&2
    exit 1
  fi
fi
if [[ ! -x "${JAVA_HOME}/bin/java" ]]; then
  echo "No encuentro JDK 21 en ${JAVA_HOME}. Define JAVA_HOME o instala el entorno local." >&2
  exit 1
fi
if [[ ! -x "${SDK_ROOT}/platform-tools/adb" && ! -x "${SDK_ROOT}/cmdline-tools/latest/bin/sdkmanager" ]]; then
  echo "No encuentro Android SDK en ${SDK_ROOT}. Define ANDROID_SDK_ROOT." >&2
  exit 1
fi

export JAVA_HOME ANDROID_HOME="${SDK_ROOT}" ANDROID_SDK_ROOT="${SDK_ROOT}"
export PATH="${JAVA_HOME}/bin:${SDK_ROOT}/platform-tools:${PATH}"

if [[ "${BUILD_TYPE}" == "release" ]]; then
  for name in ANDROID_KEYSTORE ANDROID_STORE_PASSWORD ANDROID_KEY_ALIAS ANDROID_KEY_PASSWORD; do
    if [[ -z "${!name:-}" ]]; then
      echo "Falta la variable ${name} requerida para firmar release." >&2
      exit 1
    fi
  done
  export ANDROID_KEYSTORE ANDROID_STORE_PASSWORD ANDROID_KEY_ALIAS ANDROID_KEY_PASSWORD
  "${GRADLE_BIN}" --no-daemon -p "${SCRIPT_DIR}" assembleRelease
  APK_PATH="${SCRIPT_DIR}/app/build/outputs/apk/release/app-release.apk"
else
  "${GRADLE_BIN}" --no-daemon -p "${SCRIPT_DIR}" assembleDebug
  APK_PATH="${SCRIPT_DIR}/app/build/outputs/apk/debug/app-debug.apk"
fi

if [[ ! -f "${APK_PATH}" ]]; then
  echo "Gradle terminó, pero no encuentro el APK esperado: ${APK_PATH}" >&2
  exit 1
fi
echo "APK generado: ${APK_PATH}"
