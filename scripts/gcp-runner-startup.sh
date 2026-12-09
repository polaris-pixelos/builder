#!/usr/bin/env bash
set -euo pipefail

exec > >(tee -a /var/log/gcp-runner-startup.log) 2>&1

cleanup() {
  echo "[*] GCP runner startup script exiting; shutting down VM..."
  sync || true
  shutdown -h now || poweroff -f || true
}
trap cleanup EXIT

meta() {
  curl -fsSL -H "Metadata-Flavor: Google" \
    "http://metadata.google.internal/computeMetadata/v1/instance/attributes/$1"
}

RUNNER_REPO="$(meta runner-repo)"
RUNNER_NAME="$(meta runner-name)"
RUNNER_LABELS="$(meta runner-labels)"
REG_TOKEN="$(meta runner-reg-token)"

echo "[+] Provisioning ephemeral runner ${RUNNER_NAME} for ${RUNNER_REPO} (labels: ${RUNNER_LABELS})"

# 1. Discover and mount Local NVMe SSDs onto /mnt/build
NVME_DEVS=()
for dev in /dev/disk/by-id/google-local-nvme-ssd-*; do
  [[ -e "$dev" ]] || continue
  [[ "$dev" == *-part* ]] && continue
  real_dev="$(readlink -f "$dev")"
  NVME_DEVS+=("$real_dev")
done

if [[ ${#NVME_DEVS[@]} -eq 0 ]]; then
  echo "[-] Error: No Google Local NVMe SSDs found under /dev/disk/by-id/google-local-nvme-ssd-*" >&2
  exit 1
fi

export DEBIAN_FRONTEND=noninteractive
apt-get update -qq
apt-get install -y -qq --no-install-recommends \
  bc bison build-essential ccache curl flex g++-multilib gcc-multilib \
  git git-lfs gnupg gperf imagemagick jq lib32ncurses-dev lib32z1-dev \
  libelf-dev libncurses6 libncurses-dev libssl-dev libxml2 libxml2-utils \
  lz4 lzop mdadm pngcrush python3 python-is-python3 rclone rsync schedtool \
  squashfs-tools tar unzip wget xsltproc zip zlib1g-dev zstd

if ! command -v gcloud >/dev/null 2>&1 && [[ -x /snap/bin/gcloud ]]; then
  ln -sf /snap/bin/gcloud /usr/local/bin/gcloud
fi

MOUNT_DEV=""
if [[ ${#NVME_DEVS[@]} -ge 2 ]]; then
  echo "[+] Creating RAID-0 array across ${#NVME_DEVS[@]} NVMe SSDs: ${NVME_DEVS[*]}"
  mdadm --create --verbose /dev/md0 --level=0 --raid-devices="${#NVME_DEVS[@]}" "${NVME_DEVS[@]}" --run
  MOUNT_DEV="/dev/md0"
else
  echo "[+] Formatting single Local NVMe SSD: ${NVME_DEVS[0]}"
  MOUNT_DEV="${NVME_DEVS[0]}"
fi

mkfs.ext4 -F -E lazy_itable_init=0,lazy_journal_init=0,discard "$MOUNT_DEV"
mkdir -p /mnt/build
mount -o discard,defaults,noatime "$MOUNT_DEV" /mnt/build
df -h /mnt/build

# Add 16 GB NVMe swap only on <= 64 GB RAM machines (e.g. n2d-standard-16)
RAM_KB="$(awk '/^MemTotal:/ {print $2}' /proc/meminfo)"
RAM_GB="$(( RAM_KB / 1024 / 1024 ))"
if [[ "${RAM_GB}" -le 64 ]]; then
  echo "[+] RAM=${RAM_GB} GB <= 64 GB; creating 16 GB NVMe swapfile..."
  fallocate -l 16G /mnt/build/swapfile
  chmod 600 /mnt/build/swapfile
  mkswap /mnt/build/swapfile
  swapon /mnt/build/swapfile
fi

# 2. Install repo tool
curl -fsSL -o /usr/local/bin/repo https://storage.googleapis.com/git-repo-downloads/repo
chmod 755 /usr/local/bin/repo

# 3. Prepare non-root runner user and workspace dirs
if ! id -u runner >/dev/null 2>&1; then
  useradd -m -s /bin/bash runner
fi
echo "runner ALL=(ALL) NOPASSWD:ALL" > /etc/sudoers.d/runner
chmod 440 /etc/sudoers.d/runner

mkdir -p /mnt/build/actions-runner /mnt/build/work /mnt/build/pixelos /mnt/build/ccache
chown -R runner:runner /mnt/build

sudo -u runner -H git config --global user.name "polaris-ci"
sudo -u runner -H git config --global user.email "ci@polaris-pixelos.local"
sudo -u runner -H git config --global color.ui false
sudo -u runner -H git lfs install

# 4. Install latest GitHub Actions runner and execute one ephemeral job
RUNNER_VERSION="$(meta runner-version 2>/dev/null || true)"
if [[ -z "${RUNNER_VERSION}" || "${RUNNER_VERSION}" == "null" ]]; then
  RUNNER_VERSION="$(curl -fsSL https://api.github.com/repos/actions/runner/releases/latest | jq -r '.tag_name' | sed 's/^v//')"
fi
if [[ -z "${RUNNER_VERSION}" || "${RUNNER_VERSION}" == "null" ]]; then
  echo "[-] Error: Failed to resolve latest actions/runner version" >&2
  exit 1
fi

echo "[+] Installing actions/runner v${RUNNER_VERSION}..."
curl -fsSL -o /tmp/actions-runner.tar.gz \
  "https://github.com/actions/runner/releases/download/v${RUNNER_VERSION}/actions-runner-linux-x64-${RUNNER_VERSION}.tar.gz"
tar -xzf /tmp/actions-runner.tar.gz -C /mnt/build/actions-runner
rm -f /tmp/actions-runner.tar.gz
chown -R runner:runner /mnt/build/actions-runner

sudo -u runner -H bash -lc "
  set -euo pipefail
  cd /mnt/build/actions-runner
  ./config.sh \
    --url 'https://github.com/${RUNNER_REPO}' \
    --token '${REG_TOKEN}' \
    --name '${RUNNER_NAME}' \
    --labels '${RUNNER_LABELS}' \
    --work '/mnt/build/work' \
    --ephemeral \
    --unattended \
    --replace
  ./run.sh
"
