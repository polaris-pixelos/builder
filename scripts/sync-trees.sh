#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROM_BUILDER_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
ORG_DIR="$(cd "${ROM_BUILDER_DIR}/.." && pwd)"

AOSP_DIR="${AOSP_DIR:-}"
REVERSE=0

usage() {
  cat <<'EOF'
Usage: sync-trees.sh [--aosp-dir <path>] [--reverse]

Synchronize polaris & sdm845-common device trees between builder/trees/ and AOSP_DIR.
Uses rsync instead of symlinks so Soong/nsjail never rejects out-of-tree paths.

Options:
  --aosp-dir <path>   Path to PixelOS seventeen-qpr2 source root (default: $AOSP_DIR or ../pixelos)
  --reverse           Sync edits from AOSP_DIR/device/xiaomi/* back to builder/trees/
  -h, --help          Show this help
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --aosp-dir) AOSP_DIR="$2"; shift 2 ;;
    --reverse) REVERSE=1; shift ;;
    -h|--help) usage; exit 0 ;;
    *) echo "Unknown option: $1" >&2; usage; exit 1 ;;
  esac
done

if [[ -z "${AOSP_DIR}" && -d "${ORG_DIR}/pixelos" ]]; then
  AOSP_DIR="${ORG_DIR}/pixelos"
fi

if [[ -z "${AOSP_DIR}" || ! -d "${AOSP_DIR}" ]]; then
  echo "Error: AOSP_DIR ('${AOSP_DIR}') does not exist." >&2
  exit 1
fi

if ! command -v rsync >/dev/null 2>&1; then
  echo "Error: rsync is required." >&2
  exit 1
fi

TREES=(
  "device/xiaomi/polaris"
  "device/xiaomi/sdm845-common"
)

for tree in "${TREES[@]}"; do
  SRC="${ROM_BUILDER_DIR}/trees/${tree}"
  DST="${AOSP_DIR}/${tree}"
  if [[ ${REVERSE} -eq 1 ]]; then
    if [[ ! -d "${DST}" ]]; then
      echo "Error: Source tree missing in AOSP_DIR: ${DST}" >&2
      exit 1
    fi
    mkdir -p "${SRC}"
    echo "[*] Reverse-syncing ${DST} -> ${SRC}"
    rsync -a --delete --exclude='.git' "${DST}/" "${SRC}/"
  else
    if [[ ! -d "${SRC}" ]]; then
      echo "Error: Tree missing in builder: ${SRC}" >&2
      exit 1
    fi
    mkdir -p "${DST}"
    echo "[*] Syncing ${SRC} -> ${DST}"
    # Compare by checksum without -t so unchanged files preserve cached mtimes for Ninja incremental builds
    rsync -rlpgoDc --delete --exclude='.git' "${SRC}/" "${DST}/"
  fi
done

if [[ ${REVERSE} -eq 0 ]]; then
  # Ensure Soong discovers hardware/qcom-caf/sdm845/{audio,display,media}
  # without replacing PixelOS's hardware/qcom-caf/common project in the manifest.
  QSSI_BP="${AOSP_DIR}/hardware/qcom-caf/common/os_pickup_qssi.bp"
  SDM845_CAF_DIR="${AOSP_DIR}/hardware/qcom-caf/sdm845"
  if [[ -f "${QSSI_BP}" && -d "${SDM845_CAF_DIR}" ]]; then
    if [[ ! -f "${SDM845_CAF_DIR}/Android.bp" ]] || ! cmp -s "${QSSI_BP}" "${SDM845_CAF_DIR}/Android.bp"; then
      echo "[*] Installing ${SDM845_CAF_DIR}/Android.bp from os_pickup_qssi.bp"
      cp "${QSSI_BP}" "${SDM845_CAF_DIR}/Android.bp"
    fi
  else
    echo "[!] Warning: ${QSSI_BP} or ${SDM845_CAF_DIR} not found yet (run prepare-workspace.sh sync first)."
  fi
fi

echo "[+] Tree sync complete."
