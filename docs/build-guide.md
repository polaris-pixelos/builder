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
for cert in releasekey platform shared media networkstack sdk_sandbox bluetooth; do
  "$AOSP_DIR/development/tools/make_key" "$cert" '/C=CN/ST=Local/L=Local/O=arisvia/OU=PixelOS/CN=arisvia/'
done
```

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

## 6. Android 17 (`lineage-24.0`) Bring-up 已知重点排错项

首次将 `lineage-23.2` 的 `polaris` 设备树 + `lineage-23.2-caf-sdm845` HAL 编入 Android 17 时，主要关注以下 4 点：

1. **SDM845 CAF HAL 编译修复**：`hardware/qcom-caf/sdm845/{audio,display,media}` 来自 `polaris-pixelos/hardware_qcom_{audio,display,media}@seventeen`（基于 `lineage-23.2-caf-sdm845`），Android 17 Clang/Soong 升级若报 `Android.bp` / C++20 / `-Werror` 警告，可直接在该仓库 `seventeen` 分支提交修复。
2. **HIDL / VINTF 目标级别（已预适配）**：`trees/device/xiaomi/sdm845-common/` 已完成向 Android 17 FCM level 7 的预适配——`manifest.xml` 升至 `version="2.0" target-level="7"`、移除已废弃的 `android.hardware.contexthub@1.0`、新增 `framework_compatibility_matrix.xml` 声明旧版 `drm@1.2` / `radio@1.4` / `soundtrigger@2.2` 可选兼容项，并在 `sdm845.mk` 引入 `emulated_storage.mk`。若编译期仍遇到其他 `vendor/` 闭源服务的 `checkvintf` 报错，可继续补充至 `framework_compatibility_matrix.xml`。
3. **4.81 GB Super 分区容量**：本仓已在 `BoardConfigCommon.mk` 启用 **EROFS + `lz4hc`**，配合 PixelOS 全量 GMS；若仍超限，优先检查 `PRODUCT_PACKAGES` 中的冗余包或调试符号剥离设置。
4. **预编译内核切换（可选）**：若需要单独验证/发布独立内核刷机包或切换预编译内核，可使用本仓库内置的 `.github/workflows/build-kernel.yml`（基于 `kernel/polaris.env`）编译 `polaris-pixelos/kernel_xiaomi_sdm845@seventeen`，然后在 `BoardConfigCommon.mk` 改走 `TARGET_PREBUILT_KERNEL`。
