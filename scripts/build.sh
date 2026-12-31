#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROM_BUILDER_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
ORG_DIR="$(cd "${ROM_BUILDER_DIR}/.." && pwd)"

AOSP_DIR="${AOSP_DIR:-}"
VARIANT="userdebug"
INSTALLCLEAN=0
PREFLIGHT=0
KEYS_DIR="${KEYS_DIR:-}"
MODULES="${MODULES:-}"
UPDATE_OTA=0
RELEASE_TAG="${RELEASE_TAG:-}"
GITHUB_REPO="${GITHUB_REPO:-polaris-pixelos/builder}"
OTA_URL="${OTA_URL:-}"
OTA_BASE_URL="${OTA_BASE_URL:-}"

usage() {
  cat <<'EOF'
Usage: build.sh [--aosp-dir <path>] [options]

Build PixelOS seventeen-qpr2 (17.2) for Xiaomi Mi MIX 2S (polaris):
  - Checks total RAM + Swap (recommends >= 48 GB total on 32 GB machines)
  - Configures ccache and _JAVA_OPTIONS=-Xmx16g
  - Verifies vendor/xiaomi/{polaris,sdm845-common} and device trees are present
  - Runs breakfast polaris <variant> && m pixelos
  - Prints output zip path, size, and SHA256 (optionally updates ota/polaris.json)

Options:
  --aosp-dir <path>      Path to PixelOS seventeen-qpr2 source root (default: $AOSP_DIR or ../pixelos)
  --variant <v>          Build variant: userdebug (default), user, or eng
  --installclean         Run 'm installclean' before building
  --preflight            Build selinux_policy + XiaomiParts + USB HAL first to fail fast
  --keys-dir <path>      Optional signing keys directory (default: ../keys if releasekey.pk8 exists)
  --modules "<m1 m2>"    Build only specific Soong/Make module(s) instead of full 'm pixelos'
  --update-ota           Update ota/polaris.json with output artifact metadata
  --release-tag <tag>    GitHub release tag used in OTA download URL
  --github-repo <o/r>    GitHub owner/repo for OTA URL (default: polaris-pixelos/builder)
  --ota-url <url>        Explicit download URL to write into ota/polaris.json
  --ota-base-url <url>   Base URL prefix; final OTA URL becomes <url>/<zip_name>
  -h, --help             Show this help
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --aosp-dir) AOSP_DIR="$2"; shift 2 ;;
    --variant) VARIANT="$2"; shift 2 ;;
    --installclean) INSTALLCLEAN=1; shift ;;
    --preflight) PREFLIGHT=1; shift ;;
    --keys-dir) KEYS_DIR="$2"; shift 2 ;;
    --modules) MODULES="$2"; shift 2 ;;
    --update-ota) UPDATE_OTA=1; shift ;;
    --release-tag) RELEASE_TAG="$2"; shift 2 ;;
    --github-repo) GITHUB_REPO="$2"; shift 2 ;;
    --ota-url) OTA_URL="$2"; shift 2 ;;
    --ota-base-url) OTA_BASE_URL="$2"; shift 2 ;;
    -h|--help) usage; exit 0 ;;
    *) echo "Unknown option: $1" >&2; usage; exit 1 ;;
  esac
done

if [[ -z "${AOSP_DIR}" && -d "${ORG_DIR}/pixelos" ]]; then
  AOSP_DIR="${ORG_DIR}/pixelos"
fi

if [[ -z "${AOSP_DIR}" || ! -f "${AOSP_DIR}/build/envsetup.sh" ]]; then
  echo "Error: AOSP_DIR ('${AOSP_DIR}') does not look like an Android source tree." >&2
  exit 1
fi

# 1. Memory + Swap sanity check (critical for 32 GB RAM machines building Android 17)
if [[ -r /proc/meminfo ]]; then
  RAM_KB=$(awk '/^MemTotal:/ {print $2}' /proc/meminfo)
  SWAP_KB=$(awk '/^SwapTotal:/ {print $2}' /proc/meminfo)
  TOTAL_GB=$(( (RAM_KB + SWAP_KB) / 1024 / 1024 ))
  RAM_GB=$(( RAM_KB / 1024 / 1024 ))
  SWAP_GB=$(( SWAP_KB / 1024 / 1024 ))
  echo "[*] Memory check: RAM=${RAM_GB} GB, Swap=${SWAP_GB} GB, Total=${TOTAL_GB} GB"
  if [[ ${TOTAL_GB} -lt 48 ]]; then
    echo "[!] WARNING: Total RAM+Swap (${TOTAL_GB} GB) < 48 GB. R8/Soong may OOM on Android 17!" >&2
    echo "    Recommended fix:" >&2
    echo "      sudo fallocate -l 32G /swapfile && sudo chmod 600 /swapfile && sudo mkswap /swapfile && sudo swapon /swapfile" >&2
  fi
  if [[ ${TOTAL_GB} -le 64 ]]; then
    GOMEM_GB=$(( TOTAL_GB * 62 / 100 ))
    if [[ ${GOMEM_GB} -lt 24 ]]; then
      GOMEM_GB=24
    fi
    export SOONG_GOGC="${SOONG_GOGC:-25}"
    export SOONG_GOMEMLIMIT="${SOONG_GOMEMLIMIT:-${GOMEM_GB}GiB}"
    echo "[*] Soong GC tuned for ${TOTAL_GB} GB total memory: SOONG_GOGC=${SOONG_GOGC}, SOONG_GOMEMLIMIT=${SOONG_GOMEMLIMIT}"
  fi
fi

# 2. Verify required device/vendor trees exist
for req in \
  "${AOSP_DIR}/device/xiaomi/polaris/custom_polaris.mk" \
  "${AOSP_DIR}/device/xiaomi/sdm845-common/BoardConfigCommon.mk" \
  "${AOSP_DIR}/vendor/xiaomi/polaris/BoardConfigVendor.mk" \
  "${AOSP_DIR}/vendor/xiaomi/sdm845-common/BoardConfigVendor.mk"; do
  if [[ ! -f "${req}" ]]; then
    echo "Error: Missing required file: ${req}" >&2
    echo "       Run sync-trees.sh and extract proprietary blobs into vendor/xiaomi/ first." >&2
    exit 1
  fi
done

# 3. Configure ccache & JVM heap
export USE_CCACHE=1
export CCACHE_SLOPPINESS="${CCACHE_SLOPPINESS:-time_macros,include_file_mtime,include_file_ctime}"
if [[ -z "${CCACHE_DIR:-}" && -d "${ORG_DIR}/pixelos" ]]; then
  export CCACHE_DIR="${ORG_DIR}/ccache"
fi
if command -v ccache >/dev/null 2>&1; then
  export CCACHE_EXEC="$(command -v ccache)"
  mkdir -p "${CCACHE_DIR:-$(ccache -k cache_dir 2>/dev/null || echo "${HOME}/.cache/ccache")}"
  ccache --set-config=compression=true >/dev/null 2>&1 || true
  ccache --set-config=compression_level=1 >/dev/null 2>&1 || true
fi
if [[ -z "${_JAVA_OPTIONS:-}" ]]; then
  if [[ "${RAM_GB:-0}" -ge 64 ]]; then
    export _JAVA_OPTIONS="-Xmx20g"
  else
    export _JAVA_OPTIONS="-Xmx16g"
  fi
fi

if [[ -z "${KEYS_DIR}" && -f "${ORG_DIR}/keys/releasekey.pk8" ]]; then
  KEYS_DIR="${ORG_DIR}/keys"
fi

if [[ -n "${KEYS_DIR}" ]]; then
  if [[ ! -f "${KEYS_DIR}/releasekey.pk8" || ! -f "${KEYS_DIR}/releasekey.x509.pem" ]]; then
    echo "Error: KEYS_DIR ('${KEYS_DIR}') must contain both releasekey.pk8 and releasekey.x509.pem" >&2
    exit 1
  fi
  KEYS_DIR="$(cd "${KEYS_DIR}" && pwd)"
  for ext in pk8 x509.pem; do
    if [[ ! -e "${KEYS_DIR}/testkey.${ext}" ]]; then
      ln -sfn "releasekey.${ext}" "${KEYS_DIR}/testkey.${ext}"
      touch -h -r "${KEYS_DIR}/releasekey.${ext}" "${KEYS_DIR}/testkey.${ext}" 2>/dev/null || true
      echo "[*] Aliased ${KEYS_DIR}/testkey.${ext} -> releasekey.${ext}"
    fi
  done

  MISSING_KEYS=()
  for cert in releasekey testkey platform shared media networkstack sdk_sandbox bluetooth nfc; do
    for ext in pk8 x509.pem; do
      if [[ ! -f "${KEYS_DIR}/${cert}.${ext}" ]]; then
        MISSING_KEYS+=("${KEYS_DIR}/${cert}.${ext}")
      fi
    done
  done
  if [[ ${#MISSING_KEYS[@]} -gt 0 ]]; then
    echo "Error: Missing required signing key/certificate file(s) in ${KEYS_DIR}:" >&2
    printf '  - %s\n' "${MISSING_KEYS[@]}" >&2
    exit 1
  fi

  if [[ ! -f "${KEYS_DIR}/keys.mk" ]]; then
    cat > "${KEYS_DIR}/keys.mk" <<'EOF'
PRODUCT_DEFAULT_DEV_CERTIFICATE := vendor/lineage-priv/keys/releasekey
PRODUCT_EXTRA_RECOVERY_KEYS += vendor/lineage-priv/keys/releasekey
EOF
    touch -r "${KEYS_DIR}/releasekey.x509.pem" "${KEYS_DIR}/keys.mk" 2>/dev/null || true
    echo "[*] Generated ${KEYS_DIR}/keys.mk"
  fi
  mkdir -p "${AOSP_DIR}/vendor/lineage-priv"
  PRIV_KEYS_LINK="${AOSP_DIR}/vendor/lineage-priv/keys"
  if [[ -L "${PRIV_KEYS_LINK}" || ! -e "${PRIV_KEYS_LINK}" ]]; then
    ln -sfn "${KEYS_DIR}" "${PRIV_KEYS_LINK}"
    touch -h -r "${KEYS_DIR}/releasekey.x509.pem" "${PRIV_KEYS_LINK}" 2>/dev/null || true
    echo "[*] Linked release signing keys into vendor/lineage-priv/keys (${KEYS_DIR})"
  elif [[ "$(cd "${PRIV_KEYS_LINK}" && pwd)" != "${KEYS_DIR}" ]]; then
    echo "[!] Warning: ${PRIV_KEYS_LINK} is an existing directory different from ${KEYS_DIR}; keeping existing keys."
  else
    echo "[*] Using release signing keys in vendor/lineage-priv/keys (${KEYS_DIR})"
  fi
fi

cd "${AOSP_DIR}"

# 4. Initialize build environment (envsetup.sh uses unbound vars, so relax -u temporarily)
set +u
# shellcheck source=/dev/null
source build/envsetup.sh
breakfast polaris "${VARIANT}"
set -u

OUT_DIR_TARGET="${AOSP_DIR}/out/target/product/polaris"
VARIANT_STAMP="${OUT_DIR_TARGET}/.polaris-last-variant"
if [[ -z "${MODULES}" && ${INSTALLCLEAN} -eq 0 && -d "${OUT_DIR_TARGET}" ]]; then
  PREV_VARIANT=""
  if [[ -f "${VARIANT_STAMP}" ]]; then
    PREV_VARIANT="$(cat "${VARIANT_STAMP}" 2>/dev/null || true)"
  elif [[ -f "${OUT_DIR_TARGET}/system/build.prop" ]]; then
    PREV_VARIANT="$(grep -m1 '^ro\.build\.type=' "${OUT_DIR_TARGET}/system/build.prop" 2>/dev/null | cut -d= -f2 || true)"
  fi
  if [[ -n "${PREV_VARIANT}" && "${PREV_VARIANT}" != "${VARIANT}" ]]; then
    echo "[*] Build variant changed (${PREV_VARIANT} -> ${VARIANT}); auto-enabling m installclean to prevent stale build.prop/artifacts."
    INSTALLCLEAN=1
  fi
fi

if [[ ${INSTALLCLEAN} -eq 1 ]]; then
  echo "[*] Running m installclean..."
  m installclean
fi

if [[ -n "${MODULES}" ]]; then
  echo "[*] Building single/selected module(s) for polaris (${VARIANT}): ${MODULES}"
  # shellcheck disable=SC2086
  m ${MODULES}
  echo "[+] Module build succeeded!"
  for mod in ${MODULES}; do
    apk_path="$(find "${OUT_DIR_TARGET}" -maxdepth 5 -type f -name "${mod}.apk" 2>/dev/null | head -n 1 || true)"
    if [[ -n "${apk_path}" ]]; then
      echo "    APK    : ${apk_path}"
      echo "    Size   : $(stat -c %s "${apk_path}") bytes"
      echo "    SHA256 : $(sha256sum "${apk_path}" | awk '{print $1}')"
      echo "    Note   : After sideloading via 'adb install -r', run 'adb shell pm uninstall-system-updates <pkg>' before flashing a full ROM so /data/app does not shadow /system_ext."
    fi
  done
  exit 0
fi

if [[ ${PREFLIGHT} -eq 1 ]]; then
  echo "[*] Running fast preflight check (selinux_policy, XiaomiParts, XiaomiDolbyService, android.hardware.usb-service.qti)..."
  m selinux_policy XiaomiParts XiaomiDolbyService android.hardware.usb-service.qti
fi

echo "[*] Starting PixelOS seventeen-qpr2 (17.2) build for polaris (${VARIANT})..."
m pixelos
printf '%s\n' "${VARIANT}" > "${VARIANT_STAMP}"

ZIP_FILE="$(ls -1t "${OUT_DIR_TARGET}"/PixelOS_*.zip 2>/dev/null | head -n 1 || true)"
if [[ -z "${ZIP_FILE}" || ! -f "${ZIP_FILE}" ]]; then
  echo "Error: Build finished but no PixelOS_*.zip found in ${OUT_DIR_TARGET}" >&2
  exit 1
fi

ZIP_NAME="$(basename "${ZIP_FILE}")"
ZIP_SIZE="$(stat -c %s "${ZIP_FILE}")"
ZIP_SHA256="$(sha256sum "${ZIP_FILE}" | awk '{print $1}')"
ZIP_MD5="$(md5sum "${ZIP_FILE}" | awk '{print $1}')"

echo "[+] Build succeeded!"
echo "    Artifact : ${ZIP_FILE}"
echo "    Size     : ${ZIP_SIZE} bytes"
echo "    SHA256   : ${ZIP_SHA256}"
if [[ -f "${OUT_DIR_TARGET}/boot.img" ]]; then
  BOOT_IMG_SIZE="$(stat -c %s "${OUT_DIR_TARGET}/boot.img")"
  BOOT_IMG_SHA256="$(sha256sum "${OUT_DIR_TARGET}/boot.img" | awk '{print $1}')"
  echo "    Clean boot.img (for base-assets): ${OUT_DIR_TARGET}/boot.img"
  echo "      Size   : ${BOOT_IMG_SIZE} bytes"
  echo "      SHA256 : ${BOOT_IMG_SHA256}"
fi

if [[ ${UPDATE_OTA} -eq 1 ]]; then
  OTA_FILE="${ROM_BUILDER_DIR}/ota/polaris.json"
  TAG="${RELEASE_TAG:-$(date +%Y%m%d)}"
  BUILD_PROP="${OUT_DIR_TARGET}/system/build.prop"
  BUILD_UTC="$(grep -m1 '^ro.build.date.utc=' "${BUILD_PROP}" 2>/dev/null | cut -d= -f2 || true)"
  BUILD_UTC="${BUILD_UTC:-$(date +%s)}"
  OS_PATCH_LEVEL="$(grep -m1 '^ro.build.version.security_patch=' "${BUILD_PROP}" 2>/dev/null | cut -d= -f2 || true)"
  OS_PATCH_LEVEL="${OS_PATCH_LEVEL:-$(date +%Y-%m-05)}"
  OS_SDK_LEVEL="$(grep -m1 '^ro.build.version.sdk=' "${BUILD_PROP}" 2>/dev/null | cut -d= -f2 || true)"
  OS_SDK_LEVEL="${OS_SDK_LEVEL:-37}"
  if [[ -n "${OTA_URL}" ]]; then
    RESOLVED_OTA_URL="${OTA_URL}"
  elif [[ -n "${OTA_BASE_URL}" ]]; then
    RESOLVED_OTA_URL="${OTA_BASE_URL%/}/${ZIP_NAME}"
  else
    RESOLVED_OTA_URL="https://github.com/${GITHUB_REPO}/releases/download/${TAG}/${ZIP_NAME}"
  fi
  cat > "${OTA_FILE}" <<EOF
[
  {
    "datetime": ${BUILD_UTC},
    "version": "17.2",
    "files": [
      {
        "filename": "${ZIP_NAME}",
        "os_patch_level": "${OS_PATCH_LEVEL}",
        "os_sdk_level": ${OS_SDK_LEVEL},
        "sha256": "${ZIP_SHA256}",
        "size": ${ZIP_SIZE},
        "url": "${RESOLVED_OTA_URL}"
      }
    ]
  }
]
EOF
  echo "[+] Updated ${OTA_FILE} (tag=${TAG}, url=${RESOLVED_OTA_URL})"
fi
