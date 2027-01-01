#!/usr/bin/env bash
set -euo pipefail

usage() {
  cat >&2 <<'EOF'
Usage:
  github-release-helper.sh download-rom-boot [--channel formal|newest] [--tag <tag|auto>] [--tag-out <file>] [--optional] <output-path>
  github-release-helper.sh prune-assets <tag>

Required environment variables:
  GITHUB_REPOSITORY   Repository in owner/name format (e.g. polaris-pixelos/builder)
  GH_TOKEN            GitHub token (required for prune-assets; optional for public download-rom-boot)
EOF
  exit 2
}

require_repo() {
  if [[ -z "${GITHUB_REPOSITORY:-}" ]]; then
    echo "[-] Error: GITHUB_REPOSITORY is required." >&2
    exit 1
  fi
}

cmd_download_rom_boot() {
  local channel="newest"
  local explicit_tag=""
  local tag_out=""
  local optional=0
  local out_path=""

  while [[ $# -gt 0 ]]; do
    case "$1" in
      --channel)
        [[ $# -ge 2 ]] || usage
        channel="$2"
        shift 2
        ;;
      --tag)
        [[ $# -ge 2 ]] || usage
        explicit_tag="$2"
        shift 2
        ;;
      --tag-out)
        [[ $# -ge 2 ]] || usage
        tag_out="$2"
        shift 2
        ;;
      --optional)
        optional=1
        shift
        ;;
      -h|--help)
        usage
        ;;
      --)
        shift
        break
        ;;
      -*)
        echo "[-] Unknown option: $1" >&2
        usage
        ;;
      *)
        if [[ -n "$out_path" ]]; then
          echo "[-] Unexpected extra argument: $1" >&2
          usage
        fi
        out_path="$1"
        shift
        ;;
    esac
  done

  if [[ $# -gt 0 ]]; then
    if [[ -n "$out_path" || $# -gt 1 ]]; then
      usage
    fi
    out_path="$1"
  fi

  [[ -n "$out_path" ]] || usage
  if [[ "$channel" != "formal" && "$channel" != "newest" ]]; then
    echo "[-] Invalid --channel '${channel}' (expected: formal | newest)." >&2
    exit 2
  fi
  require_repo

  local tmp_dir
  tmp_dir="$(mktemp -d)"
  trap 'rm -rf "$tmp_dir"' RETURN

  local rel_json="${tmp_dir}/releases.json"
  local -a api_headers=(
    -H "Accept: application/vnd.github+json"
    -H "X-GitHub-Api-Version: 2022-11-28"
  )
  if [[ -n "${GH_TOKEN:-}" ]]; then
    api_headers+=(-H "Authorization: Bearer ${GH_TOKEN}")
  fi

  local mode="auto"
  if [[ -n "$explicit_tag" && "$explicit_tag" != "auto" ]]; then
    mode="explicit"
    echo "[*] Querying release tag '${explicit_tag}' for boot.img..."
    local http_code
    http_code="$(curl -sS -o "$rel_json" -w '%{http_code}' \
      "${api_headers[@]}" \
      "https://api.github.com/repos/${GITHUB_REPOSITORY}/releases/tags/${explicit_tag}")"
    if [[ "$http_code" -lt 200 || "$http_code" -ge 300 ]]; then
      echo "[-] Error: failed to fetch release '${explicit_tag}' (HTTP ${http_code})." >&2
      cat "$rel_json" >&2 || true
      exit 1
    fi
  else
    echo "[*] Auto-resolving ROM boot.img (channel=${channel}) from ${GITHUB_REPOSITORY} releases..."
    curl -fsSL "${api_headers[@]}" \
      "https://api.github.com/repos/${GITHUB_REPOSITORY}/releases?per_page=50" \
      -o "$rel_json"
  fi

  local selected_file="${tmp_dir}/selected.env"
  local py_rc=0
  python3 - "$rel_json" "$mode" "$channel" "$explicit_tag" "$selected_file" <<'PY' || py_rc=$?
import json
import sys

rel_json, mode, channel, explicit_tag, selected_file = sys.argv[1:6]
with open(rel_json, "r", encoding="utf-8") as f:
    data = json.load(f)

def find_boot_asset(rel):
    for asset in rel.get("assets") or []:
        if asset.get("name") == "boot.img":
            return asset
    return None

def freshness_key(rel, asset):
    return asset.get("updated_at") or rel.get("published_at") or rel.get("created_at") or ""

chosen = None
if mode == "explicit":
    asset = find_boot_asset(data)
    if not asset:
        print(f"[-] Error: boot.img asset not found in release '{explicit_tag}'.", file=sys.stderr)
        sys.exit(1)
    chosen = (freshness_key(data, asset), data.get("tag_name", explicit_tag), asset)
else:
    formal_rom = []
    nightly_rom = []
    for rel in data:
        if rel.get("draft"):
            continue
        tag = rel.get("tag_name") or ""
        asset = find_boot_asset(rel)
        if not asset:
            continue
        entry = (freshness_key(rel, asset), tag, asset)
        if (not rel.get("prerelease")) and tag.startswith("polaris-rom-"):
            formal_rom.append(entry)
        elif tag == "rom-nightly-polaris":
            nightly_rom.append(entry)

    if channel == "formal":
        if formal_rom:
            chosen = max(formal_rom, key=lambda x: x[0])
        elif nightly_rom:
            chosen = max(nightly_rom, key=lambda x: x[0])
            print(
                f"[!] No formal polaris-rom-* release with boot.img found; falling back to '{chosen[1]}'.",
                file=sys.stderr,
            )
    else:
        candidates = formal_rom + nightly_rom
        if candidates:
            chosen = max(candidates, key=lambda x: x[0])

if not chosen:
    sys.exit(3)

ts, tag, asset = chosen
api_url = asset.get("url") or ""
browser_url = asset.get("browser_download_url") or ""
with open(selected_file, "w", encoding="utf-8", newline="\n") as out:
    out.write(f"{tag}\n{ts}\n{api_url}\n{browser_url}\n")
PY

  if [[ "$py_rc" -eq 3 ]]; then
    if [[ "$optional" -eq 1 ]]; then
      echo "[!] Warning: no ROM release with boot.img found; skipping." >&2
      exit 3
    fi
    echo "[-] Error: no ROM release with boot.img found in ${GITHUB_REPOSITORY}." >&2
    exit 1
  elif [[ "$py_rc" -ne 0 ]]; then
    exit "$py_rc"
  fi

  local resolved_tag resolved_ts asset_api_url browser_url
  {
    IFS= read -r resolved_tag
    IFS= read -r resolved_ts
    IFS= read -r asset_api_url
    IFS= read -r browser_url
  } < "$selected_file"

  if [[ -z "$resolved_tag" || ( -z "$asset_api_url" && -z "$browser_url" ) ]]; then
    echo "[-] Error: resolved ROM boot.img metadata is incomplete." >&2
    exit 1
  fi

  mkdir -p "$(dirname "$out_path")"
  local dl_tmp="${tmp_dir}/boot.img"
  echo "[*] Downloading boot.img from '${resolved_tag}' (asset updated_at=${resolved_ts})..."
  if [[ -n "${GH_TOKEN:-}" && -n "$asset_api_url" ]]; then
    curl -fsSL \
      -H "Authorization: Bearer ${GH_TOKEN}" \
      -H "Accept: application/octet-stream" \
      -o "$dl_tmp" \
      "$asset_api_url"
  else
    curl -fsSL -o "$dl_tmp" "$browser_url"
  fi

  python3 - "$dl_tmp" "$resolved_tag" <<'PY'
import os
import sys

path, tag = sys.argv[1], sys.argv[2]
size = os.path.getsize(path)
with open(path, "rb") as f:
    magic = f.read(8)
if magic != b"ANDROID!":
    raise SystemExit(
        f"[-] Error: downloaded boot.img from '{tag}' has invalid magic {magic!r} (size={size} bytes)."
    )
PY

  mv -f "$dl_tmp" "$out_path"
  if [[ -n "$tag_out" ]]; then
    mkdir -p "$(dirname "$tag_out")"
    printf '%s\n' "$resolved_tag" > "$tag_out"
  fi

  echo "[+] Downloaded boot.img from release '${resolved_tag}' -> ${out_path}"
}

cmd_prune_assets() {
  if [[ $# -ne 1 || -z "$1" ]]; then
    usage
  fi
  local tag="$1"
  require_repo
  if [[ -z "${GH_TOKEN:-}" ]]; then
    echo "[-] Error: GH_TOKEN is required for prune-assets." >&2
    exit 1
  fi

  local tmp_json
  tmp_json="$(mktemp)"
  trap 'rm -f "$tmp_json"' RETURN

  local http_code
  http_code="$(curl -sS -o "$tmp_json" -w '%{http_code}' \
    -H "Authorization: Bearer ${GH_TOKEN}" \
    -H "Accept: application/vnd.github+json" \
    -H "X-GitHub-Api-Version: 2022-11-28" \
    "https://api.github.com/repos/${GITHUB_REPOSITORY}/releases/tags/${tag}")"

  if [[ "$http_code" = "404" ]]; then
    echo "[*] Release '${tag}' does not exist yet; nothing to prune."
    return 0
  elif [[ "$http_code" -lt 200 || "$http_code" -ge 300 ]]; then
    echo "[-] Error: failed to query release '${tag}' (HTTP ${http_code})." >&2
    cat "$tmp_json" >&2 || true
    exit 1
  fi

  local old_ids
  old_ids="$(python3 - "$tmp_json" <<'PY'
import json
import sys

with open(sys.argv[1], "r", encoding="utf-8") as f:
    data = json.load(f)
for asset in data.get("assets") or []:
    aid = asset.get("id")
    if aid is not None:
        print(aid)
PY
)"

  local count=0
  while IFS= read -r asset_id; do
    [[ -n "$asset_id" ]] || continue
    curl -fsSL -X DELETE \
      -H "Authorization: Bearer ${GH_TOKEN}" \
      -H "Accept: application/vnd.github+json" \
      -H "X-GitHub-Api-Version: 2022-11-28" \
      "https://api.github.com/repos/${GITHUB_REPOSITORY}/releases/assets/${asset_id}" >/dev/null
    count=$((count + 1))
  done <<< "$old_ids"

  echo "[+] Pruned ${count} stale asset(s) from ${tag}."
}

if [[ $# -lt 1 ]]; then
  usage
fi

subcmd="$1"
shift
case "$subcmd" in
  download-rom-boot)
    cmd_download_rom_boot "$@"
    ;;
  prune-assets)
    cmd_prune_assets "$@"
    ;;
  -h|--help)
    usage
    ;;
  *)
    echo "[-] Unknown subcommand: ${subcmd}" >&2
    usage
    ;;
esac
