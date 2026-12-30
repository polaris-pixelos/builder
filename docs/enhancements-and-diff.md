# PixelOS `seventeen` (`polaris`) 定制增强与原生差异追踪台账

> **维护约定**：为确保始终清晰掌握当前固件与原滋原味 PixelOS `seventeen` 的全部差异及可剥离性，**每次修改系统补丁、设备树、`XiaomiParts`、内核特性、构建编排或关键属性时，请同步更新本台账**。待修问题与未实施的精简规划统一记入 [optimization-and-debloat-plan.md](optimization-and-debloat-plan.md)。

---

## 1. 与原滋原味 PixelOS `seventeen` 的边界划分

### 1.1 原生保留（零侵入式魔改）
- `vendor/custom`、`system/core`、`system/bpf` 保持零补丁；不引入第三方 `GameSpace` 或框架层状态栏魔改（网速与双击息屏沿用 PixelOS 上游内置）。
- 完整保留 Pixel Launcher、ThemePicker、Game Dashboard、原生「充电控制」、Play Integrity 覆写（PIF / TrickyStore / Pixel Props）与 `ParanoidSense` 人脸解锁（[custom_polaris.mk](../trees/device/xiaomi/polaris/custom_polaris.mk) 开启 `TARGET_FACE_UNLOCK_SUPPORTED := true`）。

### 1.2 4.19 / SDM845 / `polaris` 兼容层
1. **系统最小补丁（[patches/](../patches/)，共 `12` 枚）**：详表见 [patches/README.md](../patches/README.md)，按功能收口为三类：
   - **SELinux / FBE / 内存（4 枚）**：`system/sepolicy`（2 枚，ION 回退与旧组件 `neverallow` 豁免）、`system/vold`（无 `/metadata` 分区防 `SIGSEGV`）、`build/soong`（透传 `SOONG_GOGC` / `SOONG_GOMEMLIMIT`）。
   - **4.19 eBPF 与音频 ABI（3 枚）**：`external/libbpf`（分离探测 `FEAT_PROG_BTF_INFO` 防 `-E2BIG`）、`Connectivity`（将 `4.19.325` Ringbuf 纳入 `NetBpfLoad`/`BpfHandler`，移除 `ro.bpf.kver_override`）、`system/media/audio_route`（`legacy_ctl_values` ABI 开关）。
   - **显示与中文/设置入口（5 枚）**：`frameworks/base`（2 枚：`BootAnimation` 等比缩放与单手手机保持原生 `NavigationBar`）、`packages/apps/Settings`（3 枚：原生充电控制集成旁路供电、`values-zh-rCN/custom_strings.xml` 343 条全量汉化、`Spoofing` 移至「更多安全与隐私设置」且脱离开发者选项限制）。
2. **CAF HAL 与设备树适配**（[manifests/polaris-17.xml](../manifests/polaris-17.xml)）：
   - 追踪 `polaris-pixelos/hardware_qcom_{audio,display,media}@seventeen`、`polaris-pixelos/vendor_xiaomi_{polaris,sdm845-common}@seventeen` 与 `polaris-pixelos/kernel_xiaomi_sdm845@seventeen`。
   - [BoardConfigCommon.mk](../trees/device/xiaomi/sdm845-common/BoardConfigCommon.mk) 锁定 `QCOM_SOONG_NAMESPACE := hardware/qcom-caf/sdm845`，并启用 **EROFS + `lz4hc`**（`pcluster=262144`）在 `4.81 GiB` Super 动态分区内容纳全量 GMS。
   - [sdm845.mk](../trees/device/xiaomi/sdm845-common/sdm845.mk)：启用 `libion:legacy_impl`、`libaudioroute:legacy_ctl_values`、`libui:legacy_gralloc` 与 `lineage_health`；补充 `hardware/google/pixel/power-libperfmgr` 命名空间解决 `/vendor/lib64/libperfmgr.so` 缺失；因非 GKI `4.19` 设 `PRODUCT_OTA_ENFORCE_VINTF_KERNEL_REQUIREMENTS := false` 与 `PRODUCT_ENABLE_UFFD_GC := false`；将 USB HAL 迁移至 AIDL `android.hardware.usb-service.qti`。
   - **FBE v2 / `/metadata` / SELinux**：[fstab.qcom](../trees/device/xiaomi/polaris/init/fstab.qcom) 采用 `fileencryption=aes-256-xts:aes-256-cts:v2` 兼容 casefold；[init.qcom.rc](../trees/device/xiaomi/sdm845-common/init/init.qcom.rc) 在 `early-init` 挂载 `/metadata` `tmpfs`、提前 `fpc`/`goodix` 权限并设定 `default_qdisc fq`；[sepolicy/vendor/](../trees/device/xiaomi/sdm845-common/sepolicy/vendor/) 完成 `vendor_*` 类型、`hal_dms`、[genfs_contexts](../trees/device/xiaomi/sdm845-common/sepolicy/vendor/genfs_contexts)（`white` LED、`fpc`、`sysfs_wakeup` 与 `sysfs_typec`）等迁移。
   - **SurfaceFlinger 调优**：[system.prop](../trees/device/xiaomi/sdm845-common/system.prop) 启用三缓冲（`max_frame_buffer_acquired_buffers=3`）与 `debug.sf.use_phase_offsets_as_durations=1`。
   - **已清除的历史废资产与死配置**：移除 `udfps/`、`pocketmode/`、`overlay-lineage/`、`libqti-perfd-client`、9 项死 SELinux 策略、WFD、TUI、`eSE1`、SCVE、18 项旧 MIUI 相机资产、4 项 FM 死库及 `HotwordEnrollment*WCD9340`。

---

## 2. 当前主动增强与精简清单

- **`XiaomiParts`（5 个 M3 Expressive 模块）**与 **`overrides` 精简清单（9 项：`Camera2`、`Aperture`、`MusicFX`、`AudioFX`、`Stk`、`BasicDreams`、`BookmarkProvider`、`SimAppDialog`、`TouchGestures`）**、GCam AUX 白名单详见 **[features-and-camera.md](features-and-camera.md)**。
- **Linux `4.19.325` 内核移植与调优**（eBPF、QMP SLPI、SMB2 旁路充电、Adreno `scratch`/SDE 共享 `"rotation"`、`clk-cpu-osm-sdm845`、Binder `BINDER_FREEZE`、BBR+FQ、`deadline` I/O、MGLRU、`CONFIG_LRU_GEN`、`polaris` DTB 门控及独立内核 CI）详见 **[kernel-polaris.md](kernel-polaris.md)**。
- **云端 CI 与存储编排**（[build-rom.yml](../.github/workflows/build-rom.yml) + [build-kernel.yml](../.github/workflows/build-kernel.yml)）：支持 GCP 按需 NVMe Runner（WIF OIDC 零密钥 + `gcp-n2-12-ondemand` + `12h`/`700m` 超时）、同区 GCS 方案 2A 流式增量缓存、自动更新 `base-assets/boot.img`、Nightly GitHub 自动分卷 / 正式版 Hugging Face Dataset 直传与自动 OTA 回写，以及按月分组的 [dependabot.yml](../.github/dependabot.yml)。

---

## 3. 增量变更台账（Changelog）

> 按时间倒序记录关键里程碑与验证状态；具体技术细则以当前正文及对应文档为准，不在此处重复堆砌全文。

| 日期 | 摘要 | 涉及仓库 / 关键改动 | 验证状态 |
| :--- | :--- | :--- | :--- |
| **2026-12-30** | 适配上游 PixelOS `seventeen-qpr2`（Android 17.2 / `android-17.0.0_r2`）并清理 GCS 废弃合并缓存 | `builder` + GCS：删除孤儿缓存 `v1/polaris-out-ccache.tar.zst`（`73.004 GiB`），保留 `v1/{pixelos-src,polaris-out-user,polaris-ccache}.tar.zst`（`142.246 GiB`）；[build-rom.yml](../.github/workflows/build-rom.yml) 切换 `MANIFEST_BRANCH="seventeen-qpr2"` 并增加基于 `.polaris-manifest-branch` 的自动分支迁移（回退补丁、`repo init`、清理旧 `out/`、`--reset-tracked`）；移除 3 枚已合入上游的补丁（`bootanimation`、`Spoofing` 移位、无线紧急警报图标）；将 `system/sepolicy`（`0001` `private/fingerprintd.te`）、`build/soong`、`Connectivity`、`NetworkTraffic`（迁至 `NetworkTrafficBindableIcon.kt` + `SystemStatusIcons.kt`）、`EdgeLight`、`AxDynamicBar`、`ChargingControl`、`Settings` 简体中文（358 项全量对齐）与 M3 卡片分组共 9 枚补丁变基至 `seventeen-qpr2`（补丁总数收敛为 **15 枚**） | 全部 15 枚补丁已通过 live `seventeen-qpr2` `git apply --check` 与 XML 校验，CI YAML 与脚本静态校验通过，待首次云端 `seventeen-qpr2` 编包验证 |
| **2026-12-21** | 实机巡检稳定性收口：SELinux 补齐、支付服务去常驻、杜比拆分为零 UI 独立守护进程、内核 DSI 息屏超时修复 | `builder` + `kernel_xiaomi_sdm845`（`5aa632ef8`）：[genfs_contexts](../trees/device/xiaomi/sdm845-common/sepolicy/vendor/genfs_contexts) 补全 `parallel/idt/wireless` 3 条 `sysfs_wakeup`，[system_app.te](../trees/device/xiaomi/sdm845-common/sepolicy/private/system_app.te) 放行 `settingslib_prop` 读取；新增 `hardware/xiaomi` `0002` 补丁去除 `IFAAService` 不必要的 `persistent="true"`，[FingerprintPayUtils.java](../trees/device/xiaomi/sdm845-common/parts/src/org/lineageos/settings/pay/FingerprintPayUtils.java) 结合 `setApplicationHiddenSettingAsUser` 彻底禁启动关闭态 `SoterService`；`XiaomiParts` `versionCode` 升至 `20261221` 防侧载覆盖；拆分零 UI 轻量常驻模块 [`XiaomiDolbyService`](../trees/device/xiaomi/sdm845-common/dolby-service/)（开启时独立 `*PERS*` 防 LMKD 反复杀启、关闭时 `hide` 归零进程，新增 150ms 音频回调防抖与免重复四档重置）；内核回移植 `DSI_DMA_SCHEDULE_CTRL` 复位消除息屏 2×200ms 超时并更新 [kernel/polaris.env](../kernel/polaris.env) | 本地静态校验与补丁检查通过，已推送触发云端内核与 ROM 编译 |
| **2026-12-12** | `XiaomiParts` 真机截屏 UI 审计收口：去除重复「屏幕色彩」、统一杜比入口无图标与指纹支付卡片合并 | `builder`：真机 ADB 截屏验证原生 LiveDisplay 已完整覆盖 SDM 色彩模式与 HSIC 画面调节，移除重复 `display/` 模块及 `hal_lineage_livedisplay` 权限；移除 `DolbyActivity` 外层图标对齐原生声音设置；`fingerprint_pay_settings.xml` 改用 `UntitledPreferenceCategory` 合并两行开关为单张 M3 卡片 | 全量引用与 diff 检查通过，待下次 ROM 编包验证 |
| **2026-12-10** | `XiaomiParts` UI 原生化打磨（方案第 5 项）：文案精简、图标取舍统一、M3 卡片分组/间距统一 | `builder`：`parts/` 中英文案单行化（`perf_hub_title`→「性能」/Performance 等）；移除 doze 三个 MDI 风格行内图标（原生二级子页无图标规范）；6 个 Fragment 增设共用 `PartsBasePreferenceFragment`（单行摘要 overlay + `GroupSectionDividerMixin` 间隔行统一组间距 12dp）；doze/dolby/perf 采用原生 `UntitledPreferenceCategory` 分组；display 滑杆迁至 SettingsLib `SliderPreference`（M3 Expressive 滑杆卡片）；`Android.bp` 显式依赖 `SettingsLib` | XML/引用/键名静态检查与基类隔离编译通过，待云端出包上机目测卡片圆角/间距与单行摘要 |
| **2026-12-09** | 云端 CI 接入方案 2A GCS 增量缓存、升级 Node 24 Actions 与修复签名/缓存/补丁脚本 | `builder`（`9528840`, `de6793e`, `23cfd09` 及本次修复）：[build-rom.yml](../.github/workflows/build-rom.yml) 挂载最小权限 `rom-cache-rw` SA、新增 `Restore/Save Build Cache from GCS`、修复 `export CCACHE_DIR` 使 `ccache -M 30G` 生效、通过已鉴权 metadata 透传 `runner-version`、设 `github_release` 为默认发布模式并防护分卷 OTA 元数据与 `.path_interposer_log` 排除；[build.sh](../scripts/build.sh) 自动补建 `testkey.* -> releasekey.*` 相对软链并预检 9 组签名证书；[apply-patches.sh](../scripts/apply-patches.sh) 修复嵌套子仓 `--revert`；[prepare-workspace.sh](../scripts/prepare-workspace.sh) 与 [build-kernel.yml](../.github/workflows/build-kernel.yml) 分别优化去重备份与 `curl -fsSL`；升级 `google-github-actions/{auth,setup-gcloud}@v3` 并新增 [.github/dependabot.yml](../.github/dependabot.yml) | GCS 缓存首次落盘 `83.20 GiB`（`pixelos-src.tar.zst` + `polaris-out-ccache.tar.zst`）；Run `#48271745816` 已验证 `vendor_sepolicy`、`sepolicy_compat_test` 与 `XiaomiParts` 全过；本地已通过脚本/YAML 语法及模拟目录行为测试，待推送后复用缓存续编整包 |
| **2026-12-08** | 新增 `gcp-n2-12-ondemand` 适配 12 vCPU 配额并修正 `repo sync` 重试机制 | `builder`（`e663cab`..`e1cff25`）：针对 GCP 试用账号全局 `CPUS_ALL_REGIONS=12` 新增 `n2-custom-12-81920` 目标；修复 `--metadata` 逗号转义、[`prepare-workspace.sh`](../scripts/prepare-workspace.sh) `--jobs` 解析，将 `SYNC_JOBS` 调至 `8` 并增加 `-j4` 3 次重试 | Run `#48028431970` 验证 `repo sync`（`17m40s`）与 12 补丁全过、61% 编译无报错且 `teardown-gcp` 自动清零 VM（因原 `340m` 超时取消，已于次日放宽至 `700m`） |
| **2026-12-08** | 接入 GCP 按需临时 Runner（WIF OIDC）与自动释放编排 | `builder`（`20ec0af`, `1adeb68`）：新增 [`gcp-runner-startup.sh`](../scripts/gcp-runner-startup.sh)（NVMe RAID-0 + `--ephemeral` runner + 退出自关机），升级 [`build-rom.yml`](../.github/workflows/build-rom.yml) 支持 GCP Provision / R2 / `base-assets/boot.img` 自动更新 / Teardown | WIF Pool/Provider、SA 权限与 YAML 静态校验通过 |
| **2026-12-08** | 修复 USB Type-C MTP、统一 `XiaomiParts` M3 卡片并调优 SF 三缓冲 | `builder`（`bdcca5e`）：USB HAL 迁至 AIDL `android.hardware.usb-service.qti`；6 个 `XiaomiParts` Fragment 迁至 `SettingsBasePreferenceFragment`；[system.prop](../trees/device/xiaomi/sdm845-common/system.prop) 启用 SF 三缓冲与 `use_phase_offsets_as_durations=1` | `parts/` XML/引用静态检查通过，待本轮云端出包上机验证 |
| **2026-12-07** | 修复 `hal_dms` SELinux、新增 `build-rom.yml` 并产出首版 `release-keys` 整包初测 | `builder`（`557578f`, `a0402f4`）：拆分 `sepolicy/vendor/attributes`；[build.sh](../scripts/build.sh) 支持外置 `keys/` 软链与输出 `boot.img` SHA256 | 产出 `PixelOS_polaris-17.0-20261207-1320.zip`（`9d4b969`）；实测 `release-keys`、`Enforcing` 0 AVC、`Dolby`/`BBR+FQ`/`zram`/`use_freezer=true` 正常，暴露 BT/FP/NFC/50ms 卡顿待修项 |
| **2026-12-07** | Phase 2A/1B/1A 增强收敛：Dolby 替换 Dirac、Binder `BINDER_FREEZE`、性能中枢与跨仓减负 | `kernel_xiaomi_sdm845`（`33bf1986f`, `c5d809953`, `b2257aa0f`, `58aa1e510`, `48fe57582`）、`vendor_xiaomi_*`、`builder`（`8220f2b`..`ac5a924`）：移植 Binder 冻结与 BT 128MHz；Dolby Atmos 替换 Dirac；合并性能/RAM Plus/M3 温控；增加 `Settings` 3 枚补丁；跨仓剔除 WFD/TUI/eSE1/SCVE/FM 死库/Hotword/`TouchGestures` | 全量 XML/SELinux/ELF/补丁检查通过，`9d4b969` 已验证大部分底层特性 |
| **2026-12-06** | Android 17 真机 Bring-up 全线打通（GPU / SDE 旋转 / eBPF / FBE v2 / Power HAL / OSM CPUFreq） | `kernel_xiaomi_sdm845`、`hardware/qcom-caf/sdm845/*`、`builder`：修复 `vold` 无 `/metadata` 崩溃、FBE v2、`libperfmgr.so` 打包、`libsdedrm` 共享 `"rotation"` 属性、`clk-cpu-osm-sdm845`、eBPF Ringbuf 兼容、`BootAnimation` 与原生 `NavigationBar` | `20261206-1503` 真机 `sys.boot_completed=1`、`Enforcing`、`bpf.progs_loaded=1`、HWC 与桌面交互正常 |
| **2026-12-04 ~ 05** | 组织结构搭建与 `PixelOS seventeen` 基底初始化 | `polaris-pixelos` 7 仓库架构、`manifests/polaris-17.xml`、EROFS + `lz4hc`、GCam AUX 白名单、基础 `XiaomiParts` 与 `build-kernel.yml` | 内核 CI Run `47476068786` 通过；`breakfast polaris userdebug` 通过 |
