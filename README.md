# builder (`polaris-pixelos`)

**小米 MIX 2S (`polaris`)** 的统一自维护构建编排仓库，面向 Android 17 QPR2（**PixelOS `seventeen-qpr2` / 17.2**），覆盖三条交付链路：
- **云端自动化整包 CI**：[`.github/workflows/build-rom.yml`](.github/workflows/build-rom.yml)（GCP 按需 NVMe VM + 同区 GCS 流式增量缓存 + GitHub Nightly 分卷 / Hugging Face 正式版直链）
- **本地 Linux 整包编排**：[`manifests/polaris-17.xml`](manifests/polaris-17.xml)、设备树、15 枚最小化系统补丁、[`scripts/`](scripts/) 与 [`ota/polaris.json`](ota/polaris.json)
- **独立 Linux `4.19.325` 内核 CI**：[`kernel/polaris.env`](kernel/polaris.env) + [`.github/workflows/build-kernel.yml`](.github/workflows/build-kernel.yml)（AnyKernel3 卡刷包 + Fastboot `boot.img`）

---

## 组织内仓库规划（`polaris-pixelos`）

| 仓库 | 性质 | 分支 | 来源与说明 |
| :--- | :--- | :--- | :--- |
| `polaris-pixelos/builder` | 本仓库 | `main` | 设备树（`device/xiaomi/{polaris,sdm845-common}`）、manifest、patches、scripts、OTA 与 CI |
| `polaris-pixelos/kernel_xiaomi_sdm845` | 内核源码 | `seventeen` | Linux `4.19.325`（含 eBPF / SLPI / SMB2 充电 / MGLRU / EROFS / Binder 冻结 / SDE 旋转兼容） |
| `polaris-pixelos/hardware_qcom_audio` | SDM845 Audio HAL | `seventeen` | 基于 `LineageOS/android_hardware_qcom_audio@lineage-23.2-caf-sdm845` |
| `polaris-pixelos/hardware_qcom_display` | SDM845 Display HAL | `seventeen` | 基于 `LineageOS/android_hardware_qcom_display@lineage-23.2-caf-sdm845` |
| `polaris-pixelos/hardware_qcom_media` | SDM845 Media HAL | `seventeen` | 基于 `LineageOS/android_hardware_qcom_media@lineage-23.2-caf-sdm845` |
| `polaris-pixelos/vendor_xiaomi_polaris` | 机型 Blobs | `seventeen` | 基于 `TheMuppets/proprietary_vendor_xiaomi_polaris@lineage-22.2` |
| `polaris-pixelos/vendor_xiaomi_sdm845-common` | 公共 Blobs | `seventeen` | 基于 `TheMuppets/proprietary_vendor_xiaomi_sdm845-common@lineage-22.2` |

> PixelOS 17.2（`seventeen-qpr2`）基底与 `LineageOS/android_hardware_xiaomi`（`lineage-24.0`）直接跟踪上游同步。

---

## 目录结构

推荐在本地将源码与缓存统一收纳于 `~/polaris-pixelos/` 下（`scripts/*.sh` 会自动识别上级的 `../pixelos`、`../ccache` 与 `../keys`）：

```text
builder/
├── .github/
│   ├── dependabot.yml                 # 每月分组检查 GitHub Actions 版本更新
│   ├── actions/
│   │   └── gcp-provision/             # 共享 GCP 按需 NVMe VM 临时 Runner 创建动作
│   └── workflows/
│       ├── build-rom.yml              # 整包云端/自建 Runner CI（GCP + GCS 缓存 + HF/Release）
│       ├── build-kernel.yml           # polaris 独立内核 CI（Baka-Flash 卡刷包 + Fastboot boot.img）
│       └── build-orangefox.yml        # OrangeFox Recovery CI（GCP + 自动拉取 ROM boot.img 内核）
├── kernel/
│   ├── polaris.env                    # 内核仓、Pinned SHA 与 Clang 工具链配置
│   └── tools/                         # magiskboot（x86_64 与 arm64）
├── manifests/
│   └── polaris-17.xml                 # PixelOS seventeen-qpr2 补充 local_manifest
├── trees/device/xiaomi/
│   ├── polaris/                       # 机型设备树（custom_polaris、EROFS + FBE v2 fstab、4.19 defconfig）
│   └── sdm845-common/                 # 公共设备树（EROFS 动态分区、XiaomiParts、sepolicy、prop）
├── patches/                           # 15 枚 Android 17 QPR2 + Linux 4.19 补丁（详见 patches/README.md）
├── scripts/
│   ├── prepare-workspace.sh           # 清理旧机型、安装 local_manifest 与带重试增量 repo sync
│   ├── sync-trees.sh                  # 按校验和同步设备树（保留未改文件时间戳以利增量编译）
│   ├── apply-patches.sh               # 幂等打入 / 检查 / 回退 patches/
│   ├── build.sh                       # 内存/Swap 体检、ccache、breakfast polaris && m pixelos
│   ├── github-release-helper.sh       # 自动解析 ROM Release boot.img 与清理滚动 Prerelease 旧附件
│   └── gcp-runner-startup.sh          # GCP Ephemeral VM 初始化（NVMe RAID-0、依赖、自毁退出）
├── ota/
│   └── polaris.json                   # OTA 元数据模板
└── docs/
    ├── build-guide.md                 # 本地 Linux 构建与 GCP 云编译 / HF / GCS 运维指南
    ├── features-and-camera.md         # 相机策略、系统裁剪与 XiaomiParts 模块总览
    ├── enhancements-and-diff.md       # 与原滋原味 PixelOS 的差异边界与增量变更台账
    ├── optimization-and-debloat-plan.md # 待修真机问题与后续减负规划
    └── kernel-polaris.md              # Linux 4.19.325 移植技术细节与内核 CI 说明
```

---

## 快速上手

- **云端一键构建（推荐）**：直接在 GitHub Actions 手动运行 **Build PixelOS ROM**（默认 `gcp-n2-12-ondemand` + `userdebug`），配置清单见 [docs/build-guide.md](docs/build-guide.md#7-gcp-按需临时-runner同区-gcs-缓存与发布配置)。
- **本地 Linux 构建**：先按 [docs/build-guide.md](docs/build-guide.md) 备好 Swap、签名密钥与 Blobs，再按序执行：

```bash
cd ~/polaris-pixelos/builder

./scripts/prepare-workspace.sh          # 安装 local_manifest 并同步源码
./scripts/sync-trees.sh                 # 同步设备树与 qcom-caf/sdm845 Android.bp 映射
./scripts/apply-patches.sh --apply      # 幂等合入 15 枚兼容/增强补丁
./scripts/build.sh                      # 编包并输出产物路径与 SHA256
```

---

## 文档导航

- 构建与云端运维：[docs/build-guide.md](docs/build-guide.md)
- 相机、精简与 `XiaomiParts`：[docs/features-and-camera.md](docs/features-and-camera.md)
- 差异边界与变更台账：[docs/enhancements-and-diff.md](docs/enhancements-and-diff.md)
- 待修问题与优化规划：[docs/optimization-and-debloat-plan.md](docs/optimization-and-debloat-plan.md)
- 内核移植与独立 CI：[docs/kernel-polaris.md](docs/kernel-polaris.md)
- 系统补丁说明：[patches/README.md](patches/README.md)
