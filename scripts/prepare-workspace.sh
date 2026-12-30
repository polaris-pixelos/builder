#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROM_BUILDER_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
ORG_DIR="$(cd "${ROM_BUILDER_DIR}/.." && pwd)"
MANIFEST_SRC="${ROM_BUILDER_DIR}/manifests/polaris-17.xml"

AOSP_DIR="${AOSP_DIR:-}"
CLEAN_OTHER_DEVICES=0
RESET_TRACKED=0
SKIP_SYNC=0
JOBS=4

usage() {
  cat <<'EOF'
Usage: prepare-workspace.sh [--aosp-dir <path>] [options]

Prepare an existing PixelOS seventeen-qpr2 AOSP workspace for Xiaomi Mi MIX 2S (polaris):
  1. Backs up existing .repo/local_manifests/
  2. Lists (and optionally removes) leftover device/vendor/kernel trees from other devices
  3. Optionally resets dirty tracked repositories before sync
  4. Installs manifests/polaris-17.xml into .repo/local_manifests/
  5. Runs repo sync for polaris dependencies

Options:
  --aosp-dir <path>       Path to PixelOS seventeen-qpr2 source root (default: $AOSP_DIR or ../pixelos)
  --clean-other-devices   Remove non-polaris/non-common device, vendor, and kernel dirs
  --reset-tracked         Run 'repo forall -c git reset --hard && git clean -fdx' first
  --skip-sync             Install manifest without running repo sync
  -j, --jobs <N>          Parallel jobs for repo sync (default: 4)
  -h, --help              Show this help
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --aosp-dir) AOSP_DIR="$2"; shift 2 ;;
    --clean-other-devices) CLEAN_OTHER_DEVICES=1; shift ;;
    --reset-tracked) RESET_TRACKED=1; shift ;;
    --skip-sync) SKIP_SYNC=1; shift ;;
    -j|--jobs) JOBS="$2"; shift 2 ;;
    -j*) JOBS="${1#-j}"; shift ;;
    -h|--help) usage; exit 0 ;;
    *) echo "Unknown option: $1" >&2; usage; exit 1 ;;
  esac
done

if [[ -z "${AOSP_DIR}" && -d "${ORG_DIR}/pixelos/.repo" ]]; then
  AOSP_DIR="${ORG_DIR}/pixelos"
fi

if [[ -z "${AOSP_DIR}" || ! -d "${AOSP_DIR}/.repo" ]]; then
  echo "Error: AOSP_DIR ('${AOSP_DIR}') is missing or does not contain .repo/" >&2
  exit 1
fi

if [[ ! -f "${MANIFEST_SRC}" ]]; then
  echo "Error: Manifest not found: ${MANIFEST_SRC}" >&2
  exit 1
fi

cd "${AOSP_DIR}"

EXPECTED_MANIFEST_BRANCH="seventeen-qpr2"
if [[ -d "${AOSP_DIR}/.repo/manifests" ]]; then
  CURRENT_MANIFEST_BRANCH="$(git -C "${AOSP_DIR}/.repo/manifests" config --get branch.default.merge 2>/dev/null | sed 's|^refs/heads/||' || true)"
  if [[ -n "${CURRENT_MANIFEST_BRANCH}" && "${CURRENT_MANIFEST_BRANCH}" != "${EXPECTED_MANIFEST_BRANCH}" ]]; then
    echo "[!] Warning: .repo/manifests tracks '${CURRENT_MANIFEST_BRANCH}', expected '${EXPECTED_MANIFEST_BRANCH}'." >&2
    echo "    To migrate: repo init -u https://github.com/PixelOS-AOSP/android_manifest.git -b ${EXPECTED_MANIFEST_BRANCH} --git-lfs" >&2
  fi
fi

# 1. Back up existing local_manifests (skip when only an identical polaris-17.xml exists)
LOCAL_MANIFESTS_DIR="${AOSP_DIR}/.repo/local_manifests"
if [[ -d "${LOCAL_MANIFESTS_DIR}" ]] && [[ -n "$(ls -A "${LOCAL_MANIFESTS_DIR}" 2>/dev/null)" ]]; then
  mapfile -t EXISTING_MANIFESTS < <(find "${LOCAL_MANIFESTS_DIR}" -mindepth 1 -maxdepth 1 | sort)
  if [[ ${#EXISTING_MANIFESTS[@]} -eq 1 && "${EXISTING_MANIFESTS[0]}" == "${LOCAL_MANIFESTS_DIR}/polaris-17.xml" ]] && cmp -s "${MANIFEST_SRC}" "${LOCAL_MANIFESTS_DIR}/polaris-17.xml"; then
    echo "[*] local_manifests/polaris-17.xml already up to date; skipping backup."
  else
    TS="$(date +%Y%m%d-%H%M%S)"
    BACKUP_DIR="${AOSP_DIR}/.repo/local_manifests.bak.${TS}"
    echo "[*] Backing up existing local_manifests -> ${BACKUP_DIR}"
    mv "${LOCAL_MANIFESTS_DIR}" "${BACKUP_DIR}"
  fi
fi
mkdir -p "${LOCAL_MANIFESTS_DIR}"

# 2. Inspect leftover device/vendor/kernel dirs from other devices
# find -mindepth 2 -maxdepth 2 checks depth-2 paths like device/lineage/sepolicy or vendor/pixel/gms
KEEP_REGEX='^(device/(common|generic|google|lineage|qcom|custom)|vendor/(aosp|apn|custom|custom-preference|crowdin|lineage|lineage-priv|pixel|qcom)|kernel/(configs|prebuilts|tests))(/.*)?$|^(device|vendor)/xiaomi/(polaris|sdm845-common)$|^kernel/xiaomi/sdm845$'

echo "[*] Scanning for leftover non-polaris device/vendor/kernel directories..."
LEFTOVERS=()
for base in device vendor kernel; do
  [[ -d "${AOSP_DIR}/${base}" ]] || continue
  while IFS= read -r -d '' subdir; do
    rel="${subdir#${AOSP_DIR}/}"
    if [[ "${rel}" =~ ${KEEP_REGEX} ]]; then
      continue
    fi
    LEFTOVERS+=("${rel}")
  done < <(find "${AOSP_DIR}/${base}" -mindepth 2 -maxdepth 2 -type d -print0)
done

if [[ ${#LEFTOVERS[@]} -gt 0 ]]; then
  echo "[!] Found ${#LEFTOVERS[@]} leftover device-specific directories:"
  printf '    - %s\n' "${LEFTOVERS[@]}"
  if [[ ${CLEAN_OTHER_DEVICES} -eq 1 ]]; then
    echo "[*] Removing leftover directories (--clean-other-devices)..."
    for rel in "${LEFTOVERS[@]}"; do
      rm -rf "${AOSP_DIR:?}/${rel}"
    done
  else
    echo "[i] Re-run with --clean-other-devices to remove them automatically."
  fi
else
  echo "[*] No leftover third-party device directories detected."
fi

# 3. Optional reset of dirty tracked repos
if [[ ${RESET_TRACKED} -eq 1 ]]; then
  echo "[*] Resetting dirty tracked repositories..."
  repo forall -c 'git reset --hard HEAD && git clean -fdx'
fi

# 4. Install polaris-17.xml
echo "[*] Installing ${MANIFEST_SRC} -> ${LOCAL_MANIFESTS_DIR}/polaris-17.xml"
cp "${MANIFEST_SRC}" "${LOCAL_MANIFESTS_DIR}/polaris-17.xml"

# 5. Sync (retry with lower concurrency if AOSP/GitHub throttles initial fetch)
if [[ ${SKIP_SYNC} -eq 0 ]]; then
  sync_jobs="${JOBS}"
  sync_ok=0
  for attempt in 1 2 3; do
    echo "[*] Running repo sync (attempt ${attempt}/3, -j${sync_jobs})..."
    if repo sync -c --force-sync --no-clone-bundle --no-tags -j"${sync_jobs}"; then
      sync_ok=1
      break
    fi
    if [[ ${attempt} -lt 3 ]]; then
      echo "[!] repo sync failed on attempt ${attempt}; retrying in 5s with -j4..." >&2
      sync_jobs=4
      sleep 5
    fi
  done
  if [[ ${sync_ok} -ne 1 ]]; then
    echo "[-] Error: repo sync failed after 3 attempts." >&2
    exit 1
  fi
else
  echo "[*] Skipping repo sync (--skip-sync)."
fi

echo "[+] Workspace preparation complete."
echo "    Next steps:"
echo "      1) ${SCRIPT_DIR}/sync-trees.sh --aosp-dir ${AOSP_DIR}"
echo "      2) ${SCRIPT_DIR}/apply-patches.sh --aosp-dir ${AOSP_DIR}"
