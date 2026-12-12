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
UPDATE_OTA=0
RELEASE_TAG="${RELEASE_TAG:-}"
GITHUB_REPO="${GITHUB_REPO:-polaris-pixelos/builder}"
OTA_URL="${OTA_URL:-}"
OTA_BASE_URL="${OTA_BASE_URL:-}"

usage() {
  cat <<'EOF'
Usage: build.sh [--aosp-dir <path>] [options]

Build PixelOS seventeen for Xiaomi Mi MIX 2S (polaris):
  - Checks total RAM + Swap (recommends >= 48 GB total on 32 GB machines)
  - Configures ccache and _JAVA_OPTIONS=-Xmx16g
  - Verifies vendor/xiaomi/{polaris,sdm845-common} and device trees are present
  - Runs breakfast polaris <variant> && m pixelos
  - Prints output zip path, size, and SHA256 (optionally updates ota/polaris.json)

Options:
  --aosp-dir <path>      Path to PixelOS seventeen source root (default: $AOSP_DIR or ../pixelos)
  --variant <v>          Build variant: userdebug (default), user, or eng
  --installclean         Run 'm installclean' before building
  --preflight            Build selinux_policy + XiaomiParts + USB HAL first to fail fast
  --keys-dir <path>      Optional signing keys directory (default: ../keys if releasekey.pk8 exists)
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
if [[ -z "${CCACHE_DIR:-}" && -d "${ORG_DIR}/pixelos" ]]; then
  export CCACHE_DIR="${ORG_DIR}/ccache"
fi
if command -v ccache >/dev/null 2>&1; then
  export CCACHE_EXEC="$(command -v ccache)"
  mkdir -p "${CCACHE_DIR:-$(ccache -k cache_dir 2>/dev/null || echo "${HOME}/.cache/ccache")}"
fi
export _JAVA_OPTIONS="${_JAVA_OPTIONS:--Xmx16g}"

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
    echo "[*] Generated ${KEYS_DIR}/keys.mk"
  fi
  mkdir -p "${AOSP_DIR}/vendor/lineage-priv"
  PRIV_KEYS_LINK="${AOSP_DIR}/vendor/lineage-priv/keys"
  if [[ -L "${PRIV_KEYS_LINK}" || ! -e "${PRIV_KEYS_LINK}" ]]; then
    ln -sfn "${KEYS_DIR}" "${PRIV_KEYS_LINK}"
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

# 3b. Integrate BakaSU into the inline kernel build.
#
# The ROM builds the kernel from TARGET_KERNEL_SOURCE (kernel/xiaomi/sdm845) and
# packages the resulting boot.img into the OTA zip. The Superuser driver is NOT
# committed to the kernel repo -- build-kernel.yml injects it at build time --
# so without this step the ROM zip would ship a clean kernel and silently strip
# root from a device that was previously running a BakaSU boot image.
#
# Mirrors the "Integrate Superuser Driver" step in build-kernel.yml. Native
# manual hooks (ksu_handle_execveat) are already present in fs/exec.c, so no
# manual-hook patch is needed.
SU_TYPE="${SU_TYPE:-bakasu}"
KERNEL_SRC_DIR="${AOSP_DIR}/kernel/xiaomi/sdm845"
if [[ "${SU_TYPE}" != "none" ]]; then
  if [[ ! -d "${KERNEL_SRC_DIR}" ]]; then
    echo "Error: SU_TYPE=${SU_TYPE} but kernel source missing at ${KERNEL_SRC_DIR}" >&2
    exit 1
  fi
  echo "[*] Integrating Superuser driver (${SU_TYPE}) into ${KERNEL_SRC_DIR}..."
  case "${SU_TYPE}" in
    bakasu)   SU_SETUP_URL="https://raw.githubusercontent.com/Baka-SU/BakaSU/main/kernel/setup.sh" ;;
    sukisu)   SU_SETUP_URL="https://raw.githubusercontent.com/SukiSU-Ultra/SukiSU-Ultra/main/kernel/setup.sh" ;;
    ksu_next) SU_SETUP_URL="https://raw.githubusercontent.com/rifsxd/KernelSU-Next/next/kernel/setup.sh" ;;
    ksu)      SU_SETUP_URL="https://raw.githubusercontent.com/tiann/KernelSU/main/kernel/setup.sh" ;;
    *) echo "Error: unknown SU_TYPE=${SU_TYPE}" >&2; exit 1 ;;
  esac
  (
    cd "${KERNEL_SRC_DIR}"
    # Idempotent: setup.sh clones drivers/kernelsu; skip if already integrated.
    if [[ -d drivers/kernelsu && -f drivers/kernelsu/Kconfig ]]; then
      echo "[*] Superuser driver already present in kernel tree; skipping setup."
    else
      curl -LSs "${SU_SETUP_URL}" | bash -
    fi
    if ! grep -q 'ksu_handle_execveat' fs/exec.c; then
      echo "Error: manual execve hook missing from fs/exec.c after integration." >&2
      exit 1
    fi

    # CONFIG_KSU defaults to y, but KSU_MANUAL_HOOK and the auto-hooks do NOT.
    # build-kernel.yml enables them explicitly via scripts/config; the ROM
    # instead appends them to the defconfig, which AndroidKernel.mk feeds
    # through oldconfig. Without this the driver would compile but its hooks
    # would be inactive (no root).
    DEFCONFIG="arch/arm64/configs/vendor/xiaomi/polaris_defconfig"
    if [[ ! -f "${DEFCONFIG}" ]]; then
      echo "Error: defconfig not found at ${DEFCONFIG}" >&2
      exit 1
    fi
    # Gate on the hook symbol, not just CONFIG_KSU: a previous partial append
    # (or a defconfig that already carried CONFIG_KSU) must still get the hooks.
    if ! grep -q '^CONFIG_KSU_MANUAL_HOOK=y' "${DEFCONFIG}"; then
      {
        echo ""
        echo "# Superuser driver (injected by builder/scripts/build.sh)"
        echo "CONFIG_KSU=y"
        echo "CONFIG_KSU_MANUAL_HOOK=y"
        echo "CONFIG_KSU_MANUAL_HOOK_AUTO_SETUID_HOOK=y"
        echo "CONFIG_KSU_MANUAL_HOOK_AUTO_INITRC_HOOK=y"
        echo "CONFIG_KSU_MANUAL_HOOK_AUTO_INPUT_HOOK=y"
        echo "# CONFIG_KSU_TRACEPOINT_HOOK is not set"
      } >> "${DEFCONFIG}"
      echo "[*] Enabled KSU + manual hooks in ${DEFCONFIG}."
    else
      echo "[*] KSU config already present in defconfig."
    fi
  )

  # AndroidKernel.mk's $(KERNEL_CONFIG) rule depends only on $(KERNEL_OUT), not
  # on the defconfig, so a restored out/ cache would keep a stale .config and
  # silently ignore the symbols appended above. Drop the cached kernel config
  # and image so the kernel is reconfigured and rebuilt with the hooks active.
  # KERNEL_OBJ lives under obj/KERNEL_OBJ or obj/kernel/<name> depending on the
  # AndroidKernel.mk branch, so discover it rather than hardcoding.
  while IFS= read -r kcfg; do
    [[ -n "${kcfg}" ]] || continue
    if ! grep -q '^CONFIG_KSU_MANUAL_HOOK=y' "${kcfg}"; then
      kobj="$(dirname "${kcfg}")"
      echo "[*] Removing stale cached kernel config (no KSU manual hooks): ${kcfg}"
      rm -f "${kcfg}"
      rm -f "${kobj}/arch/arm64/boot/Image" "${kobj}/arch/arm64/boot/Image.gz" \
            "${kobj}/arch/arm64/boot/Image.gz-dtb"
    fi
  done < <(find "${AOSP_DIR}/out/target/product/polaris/obj" -maxdepth 3 -name .config \
             -path '*KERNEL*' 2>/dev/null || true)
  echo "[*] Superuser driver integrated."
fi

if [[ ${INSTALLCLEAN} -eq 1 ]]; then
  echo "[*] Running m installclean..."
  m installclean
fi

if [[ ${PREFLIGHT} -eq 1 ]]; then
  echo "[*] Running fast preflight check (selinux_policy, XiaomiParts, android.hardware.usb-service.qti)..."
  m selinux_policy XiaomiParts android.hardware.usb-service.qti
fi

echo "[*] Starting PixelOS seventeen build for polaris (${VARIANT})..."
m pixelos

# Verify the Superuser driver actually survived into the built kernel. A silent
# drop (e.g. olddefconfig pruning CONFIG_KSU) would otherwise ship a root-less
# ROM that strips root on flash.
if [[ "${SU_TYPE}" != "none" ]]; then
  KCONFIG="$(ls -1t "${AOSP_DIR}"/out/target/product/polaris/obj/KERNEL_OBJ/.config 2>/dev/null | head -n 1 || true)"
  if [[ -z "${KCONFIG}" ]]; then
    KCONFIG="$(find "${AOSP_DIR}/out" -name .config -path '*KERNEL*' 2>/dev/null | head -n 1 || true)"
  fi
  if [[ -n "${KCONFIG}" ]]; then
    if ! grep -q '^CONFIG_KSU=y' "${KCONFIG}"; then
      echo "Error: CONFIG_KSU=y missing from ${KCONFIG}; ROM would ship without root." >&2
      exit 1
    fi
    # The driver alone is not enough: without the manual hooks it builds but
    # never intercepts anything, which also yields a root-less ROM.
    if ! grep -q '^CONFIG_KSU_MANUAL_HOOK=y' "${KCONFIG}"; then
      echo "Error: CONFIG_KSU_MANUAL_HOOK=y missing from ${KCONFIG}; hooks would be inactive." >&2
      exit 1
    fi
    echo "[*] Verified CONFIG_KSU=y and CONFIG_KSU_MANUAL_HOOK=y in built kernel config."
  else
    echo "[!] Warning: built kernel .config not found; could not verify CONFIG_KSU." >&2
  fi
fi

OUT_DIR_TARGET="${AOSP_DIR}/out/target/product/polaris"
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
  NOW_TS="$(date +%s)"
  if [[ -n "${OTA_URL}" ]]; then
    RESOLVED_OTA_URL="${OTA_URL}"
  elif [[ -n "${OTA_BASE_URL}" ]]; then
    RESOLVED_OTA_URL="${OTA_BASE_URL%/}/${ZIP_NAME}"
  else
    RESOLVED_OTA_URL="https://github.com/${GITHUB_REPO}/releases/download/${TAG}/${ZIP_NAME}"
  fi
  cat > "${OTA_FILE}" <<EOF
{
  "response": [
    {
      "datetime": ${NOW_TS},
      "filename": "${ZIP_NAME}",
      "id": "${ZIP_SHA256}",
      "md5": "${ZIP_MD5}",
      "romtype": "UNOFFICIAL",
      "size": ${ZIP_SIZE},
      "url": "${RESOLVED_OTA_URL}",
      "version": "17"
    }
  ]
}
EOF
  echo "[+] Updated ${OTA_FILE} (tag=${TAG}, url=${RESOLVED_OTA_URL})"
fi
