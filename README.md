# builder (`polaris-pixelos`)

**小米 MIX 2S (`polaris`)** 的统一自维护构建编排仓库，面向 Android 17（**PixelOS `seventeen`**），同时承载：
- **完整 ROM（`PixelOS seventeen`）本地构建编排**（`local_manifest`、设备树、最小化补丁、构建脚本与 OTA 元数据）
- **独立 Linux `4.19.325` 内核 GitHub Actions CI 构建**（[`kernel/polaris.env`](kernel/polaris.env) + [`.github/workflows/build-kernel.yml`](.github/workflows/build-kernel.yml)）

---

## 组织内仓库规划（`polaris-pixelos`）

| 仓库 | 性质 | 分支 | 来源与说明 |
| :--- | :--- | :--- | :--- |
| `polaris-pixelos/builder` | 本仓库 | `main` | 设备树（`device/xiaomi/{polaris,sdm845-common}`）、manifest、patches、scripts 与内核 CI |
| `polaris-pixelos/kernel_xiaomi_sdm845` | 内核源码 | `seventeen` | Linux `4.19.325`（保留完整自维护提交历史，含 eBPF / SLPI / SMB2 充电 / MGLRU / EROFS 适配） |
| `polaris-pixelos/hardware_qcom_audio` | SDM845 Audio HAL | `seventeen` | 基于 `LineageOS/android_hardware_qcom_audio@lineage-23.2-caf-sdm845` |
| `polaris-pixelos/hardware_qcom_display` | SDM845 Display HAL | `seventeen` | 基于 `LineageOS/android_hardware_qcom_display@lineage-23.2-caf-sdm845` |
| `polaris-pixelos/hardware_qcom_media` | SDM845 Media HAL | `seventeen` | 基于 `LineageOS/android_hardware_qcom_media@lineage-23.2-caf-sdm845` |
| `polaris-pixelos/vendor_xiaomi_polaris` | 机型 Blobs | `seventeen` | 基于 `TheMuppets/proprietary_vendor_xiaomi_polaris@lineage-22.2` |
| `polaris-pixelos/vendor_xiaomi_sdm845-common` | 公共 Blobs | `seventeen` | 基于 `TheMuppets/proprietary_vendor_xiaomi_sdm845-common@lineage-22.2` |

> PixelOS 17 基底与 `LineageOS/android_hardware_xiaomi` (`lineage-24.0`) 仍直接跟踪上游同步。

---

## 目录结构

推荐以组织目录 `~/polaris-pixelos/` 统一收纳本仓库、完整 ROM 源码与缓存目录（所有 `scripts/*.sh` 会自动识别上级的 `../pixelos`、`../ccache` 与 `../keys`）：

```text
polaris-pixelos/
├── builder/                    # 本仓库（polaris-pixelos/builder）
├── pixelos/                    # PixelOS seventeen AOSP 源码根目录（可直接运行 build.sh）
├── ccache/                     # 编译缓存目录
├── keys/                       # 可选：个人 release 签名密钥
├── kernel_xiaomi_sdm845        -> pixelos/kernel/xiaomi/sdm845
├── hardware_qcom_audio         -> pixelos/hardware/qcom-caf/sdm845/audio
├── hardware_qcom_display       -> pixelos/hardware/qcom-caf/sdm845/display
├── hardware_qcom_media         -> pixelos/hardware/qcom-caf/sdm845/media
├── vendor_xiaomi_polaris       -> pixelos/vendor/xiaomi/polaris
└── vendor_xiaomi_sdm845-common -> pixelos/vendor/xiaomi/sdm845-common
```

`builder/` 仓库内部结构：

```text
builder/
├── .github/workflows/
│   └── build-kernel.yml        # polaris 独立内核 CI 工作流（AnyKernel3 + Fastboot boot.img）
├── kernel/
│   ├── polaris.env             # polaris 内核源码、Clang 工具链、defconfig 与 base boot 配置
│   └── tools/                  # magiskboot（x86_64 与 arm64）
├── manifests/
│   └── polaris-17.xml          # PixelOS seventeen 补充 local_manifest（polaris-pixelos + hardware/xiaomi）
├── trees/
│   └── device/xiaomi/
│       ├── polaris/            # 机型设备树（custom_polaris、EROFS fstab、4.19 defconfig）
│       └── sdm845-common/      # 公共设备树（EROFS 动态分区、XiaomiParts、product.prop）
├── patches/
│   ├── README.md               # Android 17 + 4.19 补丁说明
│   └── system/sepolicy/        # ION sepolicy 回退与 vold neverallow 豁免
├── scripts/
│   ├── prepare-workspace.sh    # 清理旧机型残留、安装 local_manifest 并增量同步
│   ├── sync-trees.sh           # rsync 正/反向同步设备树（避免 out-of-tree 软链接问题）
│   ├── apply-patches.sh        # 幂等打入 / 检查 / 回退 patches/
│   └── build.sh                # 内存/Swap 体检、ccache、breakfast polaris && m pixelos
├── ota/
│   └── polaris.json            # 个人 OTA / Release 元数据模板
└── docs/
    ├── build-guide.md          # Linux 构建机（如 R7 7700X 32G）完整带机与打包指南
    ├── features-and-camera.md  # PixelOS 原生特性核对、开源相机集成与 XiaomiParts 规划
    ├── enhancements-and-diff.md # 与原滋原味 PixelOS 的差异与主动增强追踪台账（每次改动必更）
    └── kernel-polaris.md       # Linux 4.19.325 适配详情与独立内核 CI 说明
```

---

## PixelOS `seventeen` 核心特性状态

经核对 `PixelOS-AOSP` `seventeen` 源码：
- **原滋原味保留**：Pixel Launcher、ThemePicker、Pixel 游戏信息中心（Game Dashboard）、Play Integrity 覆写支持、`ParanoidSense` 人脸解锁。
- **状态栏与交互**：`Settings` 已内置 **网速显示（Network Traffic）** 与 **双击息屏（Double tap to sleep）** 等常用开关；如在 17 上游有遗漏项，后续再以最小 `.patch` 补充，避免大改 `frameworks/base`。
- **相机**：不编译自带的 AOSP `Camera2` 与 LineageOS `Aperture`（通过 `XiaomiParts` `overrides: ["Camera2", "Aperture"]` 排除），并在 `vendor.prop` 的 `vendor.camera.aux.packagelist` 放行常用 GCam 包名以支持手动安装 GCam 调用副摄。详见 [docs/features-and-camera.md](docs/features-and-camera.md)。
- **设备增强**：保留 `XiaomiParts` 作为唯一设备增强入口，与 Pixel 原生游戏信息中心互补不打架；与原生 PixelOS 的全部差异与改动台账统一记录在 [docs/enhancements-and-diff.md](docs/enhancements-and-diff.md)（后续每次新增增强代码需同步更新）。

---

## 快速使用（Linux 构建机）

详细步骤（含 Swap 配置、剥离其他机型残留、`vendor` blobs 提取与自签名）请先阅读：
- [docs/build-guide.md](docs/build-guide.md)
- [docs/features-and-camera.md](docs/features-and-camera.md)
- [docs/enhancements-and-diff.md](docs/enhancements-and-diff.md)
- [docs/kernel-polaris.md](docs/kernel-polaris.md)

```bash
cd ~/polaris-pixelos/builder

# 默认自动识别 ../pixelos；如源码在其他路径可传入 --aosp-dir /path/to/pixelos
# 1. 安装 polaris local_manifest 并同步依赖（可加 --clean-other-devices 清理旧机型）
./scripts/prepare-workspace.sh

# 2. 同步设备树与 qcom-caf/sdm845 Android.bp 映射
./scripts/sync-trees.sh

# 3. 检查并合入 4.19 兼容补丁
./scripts/apply-patches.sh --apply

# 4. 开始编译（需先按 build-guide.md 备好 vendor/xiaomi/{polaris,sdm845-common}）
./scripts/build.sh
```
