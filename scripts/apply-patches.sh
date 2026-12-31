#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROM_BUILDER_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
ORG_DIR="$(cd "${ROM_BUILDER_DIR}/.." && pwd)"
PATCHES_DIR="${ROM_BUILDER_DIR}/patches"

AOSP_DIR="${AOSP_DIR:-}"
MODE="apply"
FILTER_REPOS=()

usage() {
  cat <<'EOF'
Usage: apply-patches.sh [--aosp-dir <path>] [--repo <path>]... [--apply | --check | --revert]

Apply, dry-run check, or revert 4.19 / Android 17 compatibility patches stored in patches/.
Directory layout under patches/<repo_rel_path>/*.patch maps directly to AOSP_DIR/<repo_rel_path>.

Options:
  --aosp-dir <path>   Path to PixelOS seventeen-qpr2 source root (default: $AOSP_DIR or ../pixelos)
  --repo <path>       Restrict --apply/--check/--revert to specific repo path(s) (repeatable)
  --apply             Apply patches idempotently using git am --3way (default)
  --check             Dry-run check whether patches apply cleanly or are already applied
  --revert            Reset patched repositories back to their repo manifest revision
  -h, --help          Show this help
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --aosp-dir) AOSP_DIR="$2"; shift 2 ;;
    --repo) FILTER_REPOS+=("${2%/}"); shift 2 ;;
    --apply) MODE="apply"; shift ;;
    --check) MODE="check"; shift ;;
    --revert) MODE="revert"; shift ;;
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

if [[ ! -d "${PATCHES_DIR}" ]]; then
  echo "Error: Patches directory not found: ${PATCHES_DIR}" >&2
  exit 1
fi

mapfile -t PATCH_FILES < <(find "${PATCHES_DIR}" -type f -name '*.patch' | sort)

if [[ ${#PATCH_FILES[@]} -eq 0 && ${#FILTER_REPOS[@]} -eq 0 ]]; then
  echo "[*] No .patch files found under ${PATCHES_DIR}."
  exit 0
fi

declare -A FILTER_MAP=()
if [[ ${#FILTER_REPOS[@]} -gt 0 ]]; then
  for fr in "${FILTER_REPOS[@]}"; do
    FILTER_MAP["${fr}"]=1
  done
fi

# Collect unique target repositories
declare -A SEEN_REPOS=()
TARGET_REPOS=()
if [[ "${MODE}" == "revert" && ${#FILTER_REPOS[@]} -gt 0 ]]; then
  TARGET_REPOS=("${FILTER_REPOS[@]}")
else
  for pf in "${PATCH_FILES[@]}"; do
    rel="${pf#${PATCHES_DIR}/}"
    repo_rel="$(dirname "${rel}")"
    if [[ -z "${SEEN_REPOS[${repo_rel}]+x}" ]]; then
      SEEN_REPOS["${repo_rel}"]=1
      TARGET_REPOS+=("${repo_rel}")
    fi
  done
fi

if [[ "${MODE}" == "revert" ]]; then
  AOSP_REAL="$(cd "${AOSP_DIR}" && pwd -P)"
  declare -A REVERTED_ROOTS=()
  for repo_rel in "${TARGET_REPOS[@]}"; do
    repo_dir="${AOSP_DIR}/${repo_rel}"
    if [[ ! -d "${repo_dir}" ]]; then
      echo "[!] Skipping missing directory: ${repo_rel}"
      continue
    fi
    git_root="$(git -C "${repo_dir}" rev-parse --show-toplevel 2>/dev/null || true)"
    if [[ -z "${git_root}" || "${git_root}" != "${AOSP_REAL}/"* ]]; then
      echo "[!] Skipping missing git repo: ${repo_rel}"
      continue
    fi
    git_rel="${git_root#${AOSP_REAL}/}"
    if [[ -n "${REVERTED_ROOTS[${git_rel}]+x}" ]]; then
      continue
    fi
    REVERTED_ROOTS["${git_rel}"]=1
    echo "[*] Reverting ${git_rel}..."
    git -C "${git_root}" am --abort >/dev/null 2>&1 || true
    git -C "${git_root}" update-index -q --refresh || true
    git -C "${git_root}" reset --hard
    git -C "${git_root}" clean -fdx
    if command -v repo >/dev/null 2>&1; then
      (cd "${AOSP_DIR}" && repo sync -l -d "${git_rel}")
    fi
  done
  echo "[+] Revert complete."
  exit 0
fi

TMP_INDEX_DIR="$(mktemp -d)"
trap 'rm -rf "${TMP_INDEX_DIR:-}"' EXIT

FAILED=0
for repo_rel in "${TARGET_REPOS[@]}"; do
  if [[ ${#FILTER_REPOS[@]} -gt 0 && -z "${FILTER_MAP[${repo_rel}]+x}" ]]; then
    continue
  fi

  repo_patches=()
  for pf in "${PATCH_FILES[@]}"; do
    rel="${pf#${PATCHES_DIR}/}"
    if [[ "$(dirname "${rel}")" == "${repo_rel}" ]]; then
      repo_patches+=("${pf}")
    fi
  done

  if [[ ${#repo_patches[@]} -eq 0 ]]; then
    continue
  fi

  repo_dir="${AOSP_DIR}/${repo_rel}"
  if [[ ! -d "${repo_dir}" ]]; then
    echo "[!] Missing target directory: ${repo_dir}" >&2
    FAILED=1
    continue
  fi

  git_top="$(git -C "${repo_dir}" rev-parse --show-toplevel 2>/dev/null || true)"
  git_dir="$(git -C "${repo_dir}" rev-parse --absolute-git-dir 2>/dev/null || true)"

  unset ALREADY_APPLIED
  declare -A ALREADY_APPLIED=()
  if [[ -n "${git_top}" && -n "${git_dir}" && -f "${git_dir}/index" ]]; then
    rev_idx="${TMP_INDEX_DIR}/rev.index"
    cp "${git_dir}/index" "${rev_idx}"
    for ((i = ${#repo_patches[@]} - 1; i >= 0; i--)); do
      pf="${repo_patches[${i}]}"
      if GIT_INDEX_FILE="${rev_idx}" git -C "${git_top}" apply --cached --reverse "${pf}" >/dev/null 2>&1; then
        ALREADY_APPLIED["${i}"]=1
      fi
    done
    rm -f "${rev_idx}"
  else
    for ((i = 0; i < ${#repo_patches[@]}; i++)); do
      pf="${repo_patches[${i}]}"
      if git -C "${repo_dir}" apply --reverse --check "${pf}" >/dev/null 2>&1; then
        ALREADY_APPLIED["${i}"]=1
      fi
    done
  fi

  use_fwd_idx=0
  fwd_idx="${TMP_INDEX_DIR}/fwd.index"
  if [[ "${MODE}" == "check" && -n "${git_top}" && -n "${git_dir}" && -f "${git_dir}/index" ]]; then
    cp "${git_dir}/index" "${fwd_idx}"
    use_fwd_idx=1
  fi

  for ((i = 0; i < ${#repo_patches[@]}; i++)); do
    pf="${repo_patches[${i}]}"
    rel="${pf#${PATCHES_DIR}/}"

    if [[ -n "${ALREADY_APPLIED[${i}]+x}" ]]; then
      echo "[=] Already applied: ${rel}"
      continue
    fi

    if [[ "${MODE}" == "check" ]]; then
      if [[ ${use_fwd_idx} -eq 1 ]]; then
        if GIT_INDEX_FILE="${fwd_idx}" git -C "${git_top}" apply --cached "${pf}" >/dev/null 2>&1; then
          echo "[OK] Applies cleanly: ${rel}"
        else
          echo "[ERR] Conflict detected: ${rel}" >&2
          FAILED=1
        fi
      else
        if git -C "${repo_dir}" apply --check "${pf}" >/dev/null 2>&1; then
          echo "[OK] Applies cleanly: ${rel}"
        else
          echo "[ERR] Conflict detected: ${rel}" >&2
          FAILED=1
        fi
      fi
    else
      echo "[*] Applying: ${rel} -> ${repo_rel}"
      if ! git -C "${repo_dir}" am --3way "${pf}"; then
        echo "[ERR] Failed applying ${rel}; aborting git am in ${repo_rel}" >&2
        git -C "${repo_dir}" am --abort >/dev/null 2>&1 || true
        FAILED=1
      fi
    fi
  done

  rm -f "${fwd_idx}"
done

if [[ ${FAILED} -ne 0 ]]; then
  echo "[-] Some patches failed. Resolve conflicts before building." >&2
  exit 1
fi

echo "[+] Patch ${MODE} finished successfully."
