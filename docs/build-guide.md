# PixelOS `seventeen` (`polaris`) Linux 构建与排错指南

本指南面向个人主力 Linux 编译机（例如 **R7 7700X / 32 GB RAM / 1 TB NVMe** 且已存有混合了其他机型的 `PixelOS seventeen` 源码环境）。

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

> 若原本源码树初始化分支不是 `seventeen`，先到 `$AOSP_DIR` 执行：
> `repo init -u https://github.com/PixelOS-AOSP/android_manifest.git -b seventeen --git-lfs`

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
```

> - 运行 [`build.sh`](../scripts/build.sh) 时会自动将 `~/polaris-pixelos/keys` 软链到 `$AOSP_DIR/vendor/lineage-priv/keys` 并生成 `keys.mk`（使 `BUILD_KEYS` 正确标为 `release-keys`，而非外置路径导致的 `dev-keys`）。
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
4. **独立内核 CI 与 `base-assets/boot.img` 维护（重要）**：
   - [`.github/workflows/build-kernel.yml`](../.github/workflows/build-kernel.yml)（基于 [`kernel/polaris.env`](../kernel/polaris.env)）可单独构建 AnyKernel3 卡刷包与 Fastboot `boot.img`；整包本地构建直接内联编译 `kernel/xiaomi/sdm845`。
   - **不要删除 [`base-assets`](https://github.com/polaris-pixelos/builder/releases/tag/base-assets) Release 标签**（`BASE_BOOT_URL` 指向该固定下载链接，删除会导致内核 CI 下载 404 报错）。
   - 整包编译完成后（`build.sh` 会同步输出干净 `boot.img` 路径与 SHA256），请将 `$AOSP_DIR/out/target/product/polaris/boot.img` 直接上传**覆盖替换** `base-assets` Release 中的旧 `boot.img`，使独立线刷包内置匹配的 PixelOS 17 EROFS Ramdisk 与 cmdline。
   - 在 `base-assets/boot.img` 完成替换前，独立内核 CI 产物**仅可使用卡刷包 `BakaSU-polaris-*.zip`**（保留手机当前 Ramdisk），切勿刷入旧底座打包的独立 `BakaSU-polaris-boot-*.img`。

---

## 7. GCP 按需临时 Runner 与 Cloudflare R2（零闲置费用方案）

[`.github/workflows/build-rom.yml`](../.github/workflows/build-rom.yml) 支持 `gcp-*` 按需临时构建模式（`c3d-highmem-30-lssd` Spot / `c2d-standard-32` On-Demand / `c3d-standard-30-lssd` / `n2d-standard-{16,32}`），通过 Workload Identity Federation (OIDC) 零密钥鉴权：仅在触发构建时挂载 Local NVMe SSD 组成 RAID-0 编译，编完（含失败/取消）即自动关机并删机与全盘，平时月租为 `$0`。

默认 `release_mode: r2` 会由 GCP 构建机直接将完整 `PixelOS_*.zip` 与 `SHA256SUMS.txt` 上传至 Cloudflare R2（绕开 GitHub 单文件 2 GiB 限制并自动清理超出保留数 `R2_KEEP_BUILDS` 的旧版本），同时自动将本次构建产出的纯净 `boot.img` 覆盖更新到 GitHub `base-assets` Release 供独立内核 CI 使用，并在勾选 `update_ota` 时更新并推送 [`ota/polaris.json`](../ota/polaris.json)。

在仓库 **Settings → Secrets and variables → Actions** 中配置以下条目：

| 类型 | 名称 | 说明 |
| :--- | :--- | :--- |
| **Variable** | `GCP_PROJECT_ID` | 目标 GCP 项目 ID（`strong-minutia-504007-v0`） |
| **Variable** | `GCP_WIF_PROVIDER` | WIF Provider 全路径（`projects/<PROJECT_NUMBER>/locations/global/workloadIdentityPools/github-pool/providers/github-provider`） |
| **Variable** | `GCP_SERVICE_ACCOUNT` | 具备 `roles/compute.instanceAdmin.v1` 的构建专用 Service Account 邮箱 |
| **Variable** | `R2_BUCKET` | Cloudflare R2 存储桶名称（`release_mode=r2` 必填） |
| **Variable** | `R2_PUBLIC_URL` | R2 公开自定义域名根 URL，不含末尾 `/`（`release_mode=r2` 必填） |
| **Variable** | `R2_KEEP_BUILDS` | 可选：R2 保留最新构建目录数（默认 `2`，避免超出 10 GB 免费额度） |
| **Secret** | `RUNNER_ADMIN_TOKEN` | 仅带本仓库 `Administration: Read & write` 权限的 Fine-grained PAT（用于申请一次性 `--ephemeral` runner 注册 token） |
| **Secret** | `SIGNING_KEYS_TAR_B64` | 正式 `release-keys` 签名压缩包 Base64（发布模式下必填，拒绝回退 `test-keys`） |
| **Secret** | `R2_ACCOUNT_ID` | Cloudflare Account ID（`release_mode=r2` 必填） |
| **Secret** | `R2_ACCESS_KEY_ID` | 仅限目标 R2 存储桶读写权限的 S3 Access Key ID（`release_mode=r2` 必填） |
| **Secret** | `R2_SECRET_ACCESS_KEY` | 对应 R2 S3 Secret Access Key（`release_mode=r2` 必填） |
