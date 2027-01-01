# PixelOS `seventeen-qpr2` (17.2 / `polaris`) Linux 构建与排错指南

本指南面向个人主力 Linux 编译机（例如 **R7 7700X / 32 GB RAM / 1 TB NVMe** 且已存有混合了其他机型的 `PixelOS seventeen-qpr2` 源码环境）。

---

## 1. 32 GB 内存防 OOM 准备

编译 Android 17（Soong / R8 / Metalava）在 32 GB 物理内存下极易在链接或 Java 编译阶段 OOM，**务必先准备至少 32 GB Swap**（使 RAM + Swap >= 64 GB）：

```bash
sudo fallocate -l 32G /swapfile
sudo chmod 600 /swapfile
sudo mkswap /swapfile
sudo swapon /swapfile
# 可选：写入 /etc/fstab 持久化
echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
```

建议开启 50 GB `ccache`（`build.sh` 会自动启用 `USE_CCACHE=1` 和 `_JAVA_OPTIONS="-Xmx16g"`）：

```bash
ccache -M 50G
```

---

## 2. 剥离现有 PixelOS 源码中的其他机型并准备环境

建议将组织全部源码与构建目录统一收敛到 `~/polaris-pixelos/` 下（例如 `~/polaris-pixelos/builder` 与 `~/polaris-pixelos/pixelos`），此时所有 `scripts/*.sh` 会自动识别 `../pixelos`、`../ccache` 与 `../keys`：

```bash
mkdir -p ~/polaris-pixelos
git clone https://github.com/polaris-pixelos/builder.git ~/polaris-pixelos/builder
cd ~/polaris-pixelos/builder
export AOSP_DIR=~/polaris-pixelos/pixelos
```

### 2.1 先扫描再清理旧机型残留

```bash
# 第一遍不带 --clean-other-devices，先看扫描出的非 polaris 残留目录清单
./scripts/prepare-workspace.sh --aosp-dir "$AOSP_DIR" --skip-sync
```

确认清单里没有你还要保留的目录后，再执行清理与同步（如果以前源码被其他机型的 patch 改脏过，建议加上 `--reset-tracked`）：

```bash
./scripts/prepare-workspace.sh --aosp-dir "$AOSP_DIR" --clean-other-devices --reset-tracked
```

> 若原本源码树初始化分支不是 `seventeen-qpr2`（例如仍停在 `seventeen`），先到 `$AOSP_DIR` 执行：
> `repo init -u https://github.com/PixelOS-AOSP/android_manifest.git -b seventeen-qpr2 --git-lfs`

### 2.2 同步设备树与合入补丁

```bash
./scripts/sync-trees.sh --aosp-dir "$AOSP_DIR"
./scripts/apply-patches.sh --aosp-dir "$AOSP_DIR" --apply
```

---

## 3. 提取或同步 `vendor/xiaomi/{polaris,sdm845-common}` 闭源 Blobs

由于闭源 `.so` 与固件体积大，已镜像托管于 [`polaris-pixelos/vendor_xiaomi_polaris`](https://github.com/polaris-pixelos/vendor_xiaomi_polaris) 与 [`polaris-pixelos/vendor_xiaomi_sdm845-common`](https://github.com/polaris-pixelos/vendor_xiaomi_sdm845-common)（`seventeen` 分支），`manifests/polaris-17.xml` 已默认拉取；若需重新提取覆盖，可使用以下两种方式准备 `vendor/xiaomi/`：

1. **从已连电脑的手机直接提取**（如果当前手机运行的是较老/不同基线 ROM，建议核对缺失项）：
   ```bash
   cd "$AOSP_DIR/device/xiaomi/polaris"
   python3 extract-files.py
   ```
2. **从完整的 LineageOS `polaris` Android 15/16 卡刷包离线提取（最干净、推荐）**：
   ```bash
   # 将卡刷包解压或传入 extract-files.py（支持 payload.bin / img / 解包目录）
   cd "$AOSP_DIR/device/xiaomi/polaris"
   python3 extract-files.py /path/to/lineage-polaris-dump/
   ```
   *(若提示找不到 `extract_utils`，先确认 `repo sync` 已拉取 `tools/extract-utils` 与 `vendor/pixel/extract-utils`。)*

提取完成后，可直接提交并推送到 `polaris-pixelos/vendor_xiaomi_{polaris,sdm845-common}`（`seventeen` 分支），后续使用 `prepare-workspace.sh` 即可一键同步。

---

## 4. 生成个人签名密钥（长期无痛脏刷 / OTA 必须）

切勿用公开 `test-keys` 发自己日常使用的包。生成一次私有密钥，离线妥善备份（**绝对不要提交到任何 Git 仓库**）：

```bash
mkdir -p ~/polaris-pixelos/keys
cd ~/polaris-pixelos/keys
for cert in releasekey platform shared media networkstack sdk_sandbox bluetooth nfc verity cyngn-app; do
  "$AOSP_DIR/development/tools/make_key" "$cert" '/C=CN/ST=Local/L=Local/O=arisvia/OU=PixelOS/CN=arisvia/'
done
ln -sfn releasekey.pk8 testkey.pk8
ln -sfn releasekey.x509.pem testkey.x509.pem
```

> - 运行 [`build.sh`](../scripts/build.sh) 时会自动将 `~/polaris-pixelos/keys` 软链到 `$AOSP_DIR/vendor/lineage-priv/keys` 并生成 `keys.mk`（使 `BUILD_KEYS` 正确标为 `release-keys`，而非外置路径导致的 `dev-keys`）。
> - AOSP 上游 `system/sepolicy/private/keys.conf`（`[@RELEASE]`）仍要求读取 `$DEFAULT_SYSTEM_DEV_CERTIFICATE/testkey.x509.pem`；使用个人签名时需将 `testkey.{x509.pem,pk8}` 软链指向自己的 `releasekey.{x509.pem,pk8}`。`build.sh` 会在缺失时自动补建该相对软链，并在启动 `breakfast` 前校验全部 9 组证书（`releasekey`、`testkey`、`platform`、`shared`、`media`、`networkstack`、`sdk_sandbox`、`bluetooth`、`nfc`）完整存在。
> - 从旧版 `test-keys` 首次切换为新生成的 `release-keys` 刷机时，**必须执行一次双清 / Format Data**；此后只要长期沿用这套密钥，全部系统升级均支持直接脏刷 / OTA。

---

## 5. 编译与迭代回流

```bash
cd ~/polaris-pixelos/builder
./scripts/build.sh --update-ota
```

### 在 `$AOSP_DIR/device/xiaomi/...` 修完 Android 17 Bring-up 报错后怎么回传？

因为 `device/xiaomi/polaris` 与 `sdm845-common` 是通过 `rsync` 放进源码树的，在 `$AOSP_DIR` 里调试修改后，执行反向同步即可把改动收口回 `builder` 提交：

```bash
./scripts/sync-trees.sh --aosp-dir "$AOSP_DIR" --reverse
git status
```

---

## 6. Android 17 + `4.19` 维护要点

关于 Android 17 Bring-up 与 Linux `4.19.325` 的全部已落地适配（CAF SDM845 Soong 命名空间锁定、FBE `v2` + `/metadata` 空指针防护、eBPF 适配、Display/KGSL/OSM CPUFreq 与 `4.81 GiB` Super EROFS 配置）均已集成并实机打通，完整清单见 [enhancements-and-diff.md](enhancements-and-diff.md)，后续减负精简见 [optimization-and-debloat-plan.md](optimization-and-debloat-plan.md)：

1. **SDM845 CAF HAL 源码仓库**：`hardware/qcom-caf/sdm845/{audio,display,media}` 跟踪 `polaris-pixelos/hardware_qcom_{audio,display,media}@seventeen`（并通过 `BoardConfigCommon.mk` 固定 `QCOM_SOONG_NAMESPACE := hardware/qcom-caf/sdm845`）。
2. **HIDL / VINTF**：`trees/device/xiaomi/sdm845-common/` 已配置 `target-level="7"` 与 `framework_compatibility_matrix.xml`，同时因非 GKI `4.19` 内核关闭了 `PRODUCT_OTA_ENFORCE_VINTF_KERNEL_REQUIREMENTS` 与 `PRODUCT_ENABLE_UFFD_GC`。
3. **4.81 GiB Super 分区容量**：`BoardConfigCommon.mk` 已启用 **EROFS + `lz4hc`** 以容纳 PixelOS 全量 GMS；日常如需进一步释放存储/内存，参照 [optimization-and-debloat-plan.md](optimization-and-debloat-plan.md) 精简包列表。
4. **独立内核 CI 与底座 `boot.img` 自动解析（已移除 `base-assets`）**：
   - [`.github/workflows/build-kernel.yml`](../.github/workflows/build-kernel.yml)（基于 [`kernel/polaris.env`](../kernel/polaris.env)）与 [`.github/workflows/build-orangefox.yml`](../.github/workflows/build-orangefox.yml) 均通过 [`scripts/github-release-helper.sh`](../scripts/github-release-helper.sh) 自动从 ROM Release（正式版优先 `polaris-rom-*`，每夜版/工件模式取最新 `polaris-rom-*` 或 `rom-nightly-polaris`，也可手动指定 `base_boot_tag` / `kernel_release_tag`）拉取 `boot.img`；整包构建则直接内联编译 `kernel/xiaomi/sdm845`。
   - **不再需要维护 `base-assets` 标签**：若仓库中暂不存在带 `boot.img` 的 ROM Release，`build-kernel.yml` 在 `auto` 模式下会自动跳过独立 `boot.img` 合成，仅产出卡刷包与 `Image.gz-dtb`。
   - 若仅更换内核或尚未发布新 ROM 底座时，推荐优先使用**卡刷包 `BakaSU-polaris-*.zip`**（保留手机当前 Ramdisk），避免误刷旧底座合成的独立 `BakaSU-polaris-boot-*.img`。

---

## 7. GCP 按需 Runner、同区 GCS 缓存与发布配置

[`.github/workflows/build-rom.yml`](../.github/workflows/build-rom.yml) 通过 Workload Identity Federation (OIDC) 零密钥拉起临时 GCE 构建机（默认仅保留 `local-self-hosted` 兼容分支，不强制长期开机）：

### 7.1 机型、配额与构建时长

- **默认云端目标 `gcp-n2-12-ondemand`**：`n2-custom-12-81920`（`STANDARD` 按量实例 + `us-central1-a` + 2×375 GB Local NVMe RAID-0）。该规格贴合新试用账号全局 `CPUS_ALL_REGIONS = 12` 配额且不被抢占；无缓存全量编译约需 9–10 小时，工作流已配置 `--max-run-duration=12h` 与 `timeout-minutes: 700`（`build` 结束后 `teardown-gcp` 立即删机停费）。
- 若后续申请提高全局 CPU 配额或开通 `PREEMPTIBLE_CPUS`，可直接切换菜单中的 `gcp-c3d-30-*`、`gcp-c2d-32-ondemand` 或 `gcp-n2d-*` 等高核数规格。

### 7.2 同区 GCS 流式增量缓存（方案 2A）

当设置仓库变量 `GCS_CACHE_BUCKET` 与 `GCS_CACHE_SA` 后，工作流自动启用低成本增量模式：
- **内网免流量 + 禁用软删除**：`us-central1` VM 与同区 GCS Bucket（建议创建时指定 `--soft-delete-duration=0`，避免每日覆盖大压缩包多收 7 天软删除费用）互通流量 `$0`，仅按实际压缩占用计费（`$0.02/GB/月`）。
- **流式还原与原子覆盖（拆分缓存）**：
  - 启动时通过 `gcloud storage cp ... - | zstd -d -T0 | tar -xf` 解压至 `/mnt/build` 并保留原时间戳，分别恢复 `v1/pixelos-src.tar.zst`、`v1/polaris-out-<variant>.tar.zst` 与 `v1/polaris-ccache.tar.zst`（旧版合并归档 `v1/polaris-out-ccache.tar.zst` 已于 `2026-12-30` 清理）；
  - 当检测到 `.polaris-manifest-branch` 或 `.repo/manifests` 分支与目标 `seventeen-qpr2` 不一致时，CI 会自动回退旧补丁、重新 `repo init -b seventeen-qpr2`、清空旧 `out/` 并带上 `--reset-tracked` 执行增量 `repo sync`（复用已有 git 对象与 `ccache`）；
  - `sync_source=true` 时更新 `v1/pixelos-src.tar.zst`、`v1/polaris-out-<variant>.tar.zst` 与 `v1/polaris-ccache.tar.zst`（含 `30G ccache`，排除临时签名软链与成品 `PixelOS_*.zip*`）；`sync_source=false` 时跳过源码重传、仅回传 `out` 与 `ccache`，并通过 `sync-trees.sh` 按校验和同步设备树，避免误刷时间戳触发全量重编。
  - 若后期包体稳定不再需要保留缓存，删除 Bucket 内的 `v1/` 归档（或清掉 `GCS_CACHE_BUCKET` 变量）即可无缝回落到每周无缓存全量构建。

### 7.3 发布模式（`release_mode`）与触发渠道

- **`push`（仅免费 GitHub Runner，即 `build-kernel.yml`）**：自动进入 `artifact` 模式，按单文件分开上传 Actions Artifacts，不创建 Release。
- **`schedule`（每夜定时，`build-kernel.yml`）**：自动进入 `nightly` 模式，滚动覆写 `nightly-polaris` Prerelease。
- **`workflow_dispatch`（手动触发，三条工作流统一默认 `release`）**：
  - **`release`（正式版，默认）**：`build-rom.yml` 默认开启 `upload_hf=true` 直传未分片 ROM 到 Hugging Face Dataset（`HF_REPO`），GitHub Release 仅保留 `boot.img`、`SHA256SUMS.txt`、`polaris.json` 与直链说明并标为 `Latest`（`build-kernel.yml` / `build-orangefox.yml` 固定 `make_latest: false`）。
  - **`nightly`（滚动测试版）**：固定覆写对应 Prerelease（`rom-nightly-polaris` / `nightly-polaris` / `orangefox-polaris`），ROM >2 GiB 自动按 `1900 MiB` 分卷。
  - **`artifact`（仅 Actions 工件）**：不创建 Release、不做 2 GiB 分卷，按单文件分别上传至 Actions Artifacts（保留 14 天）。

### 7.4 GitHub Repository Variables / Secrets 清单

在仓库 **Settings → Secrets and variables → Actions** 中配置：

| 类型 | 名称 | 说明 |
| :--- | :--- | :--- |
| **Variable** | `GCP_PROJECT_ID` | 目标 GCP 项目 ID（`strong-minutia-504007-v0`） |
| **Variable** | `GCP_WIF_PROVIDER` | WIF Provider 全路径（`projects/<PROJECT_NUMBER>/locations/global/workloadIdentityPools/github-pool/providers/github-provider`） |
| **Variable** | `GCP_SERVICE_ACCOUNT` | 拥有 `roles/compute.instanceAdmin.v1` 与缓存 SA `serviceAccountUser` 权限的部署 SA |
| **Variable** | `GCS_CACHE_BUCKET` | 可选（启用方案 2A）：同区 GCS 缓存 Bucket 名（如 `polaris-pixelos-cache-316844347930`） |
| **Variable** | `GCS_CACHE_SA` | 可选（启用方案 2A）：仅具该桶 `roles/storage.objectUser` 权限的最小权限 VM SA |
| **Variable** | `HF_REPO` | `release_mode=release` + `upload_hf=true` 必填：Hugging Face Dataset 仓库名（如 `arisvia/polaris-pixelos-releases`） |
| **Variable** | `HF_KEEP_BUILDS` | 可选：Hugging Face Dataset 保留最新构建目录数（默认 `2`） |
| **Secret** | `RUNNER_ADMIN_TOKEN` | 带本仓库 `Administration: Read & write` 权限的 PAT（申请一次性 `--ephemeral` runner token） |
| **Secret** | `SIGNING_KEYS_TAR_B64` | 正式 `release-keys` 压缩包 Base64（非 `local_only` 模式必填，拒绝回退 `test-keys`） |
| **Secret** | `HF_TOKEN` | `release_mode=release` + `upload_hf=true` 必填：带 `repo.write` 权限的 Hugging Face Token |
