# PixelOS `seventeen` (`polaris`) 后续精简减负与现代化优化规划

> **制定背景**：当前已打通小米 MIX 2S（`polaris`，`6 GB RAM` / 有限机身存储 & `4.81 GiB` Super 分区）在 Linux `4.19.325` + Android 17 上的显示、音频、BPF、`XiaomiParts`、`CPUFreq (osm-sdm845)`、ZRAM 与 `devfreq` 调频基线。实机刚开机向导态空闲状态已占用约 `2.54 GB / 5.76 GB` 内存，且沿用了大量 LineageOS `sdm845-common` 历史配置与 Pixel 全量套件。本规划用于指导下一阶段的瘦身减负与架构现代化。

---

## 一、第一阶段：无风险直接清理（老旧冗余与死资产）

优先删除对 `polaris` 硬件无对应能力、已废弃或已被替代的模块与配置，直接节省 `/vendor` / `/system_ext` 空间、减少后台唤醒并缩短编译时间：

### 1.1 高通 / 设备树冗余后台服务与硬件不存在模块
- **WFD（Miracast 无线投屏整套链路）**（若日常不用 Miracast）：
  - 移除 `wfdhdcphalservice`（实测常驻约 `6.3 MB` RSS）、`/system_ext/priv-app/WfdService`、闭源 `libwfd*.so`（及 `extract-files.py` 中对应 WFD PATHELF 修复）、[manifest.xml](../trees/device/xiaomi/sdm845-common/manifest.xml) 中 `wfdhdcp` 声明；
  - 顺带评估移除已无依赖者的 [patches/hardware/lineage/compat/0001-libwfdservice_shim-adapt-for-Android-17-libaudiobase.patch](../patches/hardware/lineage/compat/0001-libwfdservice_shim-adapt-for-Android-17-libaudiobase.patch)。
- **Soter / TUI / eSE 安全芯片服务**（`polaris` 无独立 eSE 芯片，MIUI Soter/TUI 在 PixelOS 不可用）：
  - 移除 `vendor.qti.hardware.soter@1.0-service`（`~6.2 MB`）+ `/vendor/app/SoterService`、`vendor.qti.hardware.tui_comm@1.0-service-qti`（`~5.6 MB`）、`vendor.qti.esepowermanager@1.0-service`（`~6.5 MB`）、`vendor.qti.secure_element@1.0-service`（`~6.5 MB`）及 [manifest.xml](../trees/device/xiaomi/sdm845-common/manifest.xml) 对应声明。
- **未启用的他机遗留源码与无效 overlay**：
  - 删除 [trees/device/xiaomi/sdm845-common/udfps/](../trees/device/xiaomi/sdm845-common/udfps/)（`polaris` 为后置电容指纹 `persist.vendor.fingerprint.type=rear`）；
  - 核查并清理 [trees/device/xiaomi/sdm845-common/pocketmode/](../trees/device/xiaomi/sdm845-common/pocketmode/)（未在 `sdm845.mk` 引用）与 `overlay-lineage/` 中不再使用的 AOSP `Dialer` / `lineage-sdk` 叠加配置。
- **MIUI 原厂相机专属算法与字体资产**（ROM 已排除内置相机，用户自装 GCam）：
  - 在实机验证 GCam HAL 不报错的前提下，从 [polaris/proprietary-files.txt](../trees/device/xiaomi/polaris/proprietary-files.txt) 与 `vendor/xiaomi/polaris` 剔除 MIUI Camera 专属资源（`MIUI_Time.ttf`、`Miui-Light.ttf`、`beauty_ui9_*`、`watermark_font_*`、`model_front.dlc` 及非 GCam 调用的 `arcsoft`/`morpho` 库），缩减 `/vendor` 体积。
- **多余机型 DTB 打包**：
  - 精简内核默认编译或拼接配置，避免再将 Pocophone F1 的 `beryllium-*.dtb` 一并打入 `Image.gz-dtb`。

### 1.2 已废弃属性与重叠应用精简
- **移除废除的 QTI Perfd 引用**：从 [sdm845.mk](../trees/device/xiaomi/sdm845-common/sdm845.mk) 移除 `libqti-perfd-client`（`hardware/qcom-caf/common/libqti-perfd-client`），并在 [vendor.prop](../trees/device/xiaomi/sdm845-common/vendor.prop) 删除 `ro.vendor.extension_library=libqti-perfd-client.so`（已全面采用 Google `libperfmgr`）。
- **清理硬件不存在 / Android O 遗留属性**（[vendor.prop](../trees/device/xiaomi/sdm845-common/vendor.prop)）：
  - 删除/关闭无硬件支持的 `vendor.audio.feature.fm.enable=true`；
  - 删除已无效的早期图形与动态背光属性（`debug.egl.hw=0`、`debug.sf.hw=0`、`ro.vendor.display.cabl=2`）。
- **手势与息屏服务去重**：对比 `/system_ext/priv-app/TouchGestures` 与 `XiaomiParts`（内含 `doze/`）功能重合项，确认保留更轻省的一方。

---

## 二、第二阶段：高收益精简（需实机回归验证）

### 2.1 高通 DPM / CNE 策略服务评估裁减
- 实机常驻进程包含 `cnd`（`~13.4 MB`）+ `/vendor/app/CneApp`、`dpmd`、`dpmQmiMgr` 与 `/system_ext/priv-app/dpmserviceapp`。
- **行动**：停用或移除 `cnd` / `dpmd` / `CneApp` / `dpmserviceapp` 及其 [manifest.xml](../trees/device/xiaomi/sdm845-common/manifest.xml) `com.qualcomm.qti.dpm.api` 声明，然后重点实机回归测试 VoLTE、移动数据/Wi-Fi 自动切换、热点及待机耗电。

### 2.2 Pixel / GMS 大体积与高内存冗余组件瘦身（面向 6GB RAM 与有限存储）
当前 [custom_polaris.mk](../trees/device/xiaomi/polaris/custom_polaris.mk) 直接继承 `common_full_phone.mk`，包含多款旗舰向重型预装（刚开机向导态实机 `ps` 实测占用显著）：
- **优先评估移除的高占用/低实用性组件**：
  - `AndroidAutoStubPrebuilt`（`gms:car` 实测约 `147 MB` RSS）
  - `WellbeingPrebuilt`（数字健康实测约 `341 MB` RSS，不使用者可移除）
  - 折叠屏/AI 重型壁纸与多套时钟包：`WallpaperEmojiPrebuilt-foldable-wallpaper`、`WallpaperAIPrebuilt`、`MagicPortraitWallpapers`、仅保留常用时钟删减冗余 `SystemUIClocks-*`
  - `HotwordEnrollmentOKGoogleWCD9340` / `HotwordEnrollmentXGoogleWCD9340`（锁屏 OK Google 热词常驻，不用可删）
  - 按个人习惯二选一或精简：`SafetyHubPrebuilt`（`~148 MB` RSS）、`DevicePersonalizationAiAiPrebuiltPixel2025`（`com.google.android.as` `~285 MB` RSS，评估是否需要其本地识别能力）、`GoogleTTS`（`~239 MB` RSS）、`ScribePrebuilt`、`SoundAmplifierPrebuilt`。
- **工程约束**：尽量在 `custom_polaris.mk`（如 `PRODUCT_PACKAGES` 排除或拆包继承策略）完成裁剪，尽量避免直接修改 `vendor/custom` 源码以保持上游同步洁净。

---

## 三、第三阶段：兼容层与内核架构现代化升级

### 3.1 手机端 Taskbar 与导航栏逻辑细化
- 当前 [0002-SystemUI-keep-native-NavigationBar-on-handheld-phone.patch](../patches/frameworks/base/0002-SystemUI-keep-native-NavigationBar-on-handheld-phone.patch) 在 `NavigationBarControllerImpl.supportsTaskbar()` 为非大屏单手手机固定返回原生 `NavigationBar`。
- 若未来希望在**全面屏手势模式**下体验 Pixel 新版底部 Taskbar，可细化为仅在 Setup Wizard 或三键导航模式下回退原生 `NavigationBar`（并核实预编译 `NexusLauncher` 在 `1080x2160` 手势下的高度适配）。

### 3.2 ZRAM 与任务调度现代化
- **ZRAM (`mmd`)**：当前采用 `fstab.qcom` `swapon_all` + `zramsize=50%` (`lz4`)；后续可评估是否将维护职责交给 Android 17 原生 `mmd`（`mmd.zram.enabled=true`），**但需继续保持禁用 ZRAM writeback（`mmd.zram.writeback.enabled=false`）**，避免持续写入损耗老旧 UFS 2.1 闪存。
- **Cgroups / Task Profiles**：[polaris/device.mk](../trees/device/xiaomi/polaris/device.mk) 仍引用 API 28 时代的 `cgroups_28.json` 与 `task_profiles_28.json`，可结合 Linux `4.19.325` 实际导出的 `schedtune`/`memcg`/`freezer` 节点逐步测试更新或校准。

### 3.3 `4.19.325` 内核与 SELinux / 次要 HAL 收敛
- **排查 `arm-memlat-mon` 启动 `-13` (`-EACCES`)**：`20261206-1503` 实机日志显示 `init.qcom.power.rc` 向 `soc:qcom,cpu{0,4}-cpu-{llcc,l3}-lat/governor` 写入 `"mem_latency"` 时 `devfreq-simple-dev` 报 `Unable to start HW monitor! (-13)`（对应 `arm-memlat-mon.c` 中 `perf_event_create_kernel_counter()` 失败）；后续需定位恢复 `memlat` 动态调频。
- **ART UFFD GC**：评估向 `4.19.325` 内核回移植 `MREMAP_DONTUNMAP` 等支持，以解除 [sdm845.mk](../trees/device/xiaomi/sdm845-common/sdm845.mk) 中 `PRODUCT_ENABLE_UFFD_GC := false` 限制（需以稳定性验证为前提）。
- **SELinux 收敛**：逐步审查并收窄 [0002-exempt-data-between-core-and-vendor-violators.patch](../patches/system/sepolicy/0002-exempt-data-between-core-and-vendor-violators.patch) 的豁免依赖面。
- **次要 HAL 修复跟进**：
  - **蓝牙**：继续排查 `/dev/ttyHS0` 波特率切至 `3200000 bps` 后出现 `ReadNewHciEvent: Got an invalid proto byte: 248` 导致 `waitForInitialization: Can't start HAL` 的硬件/流控/固件时序问题。
  - **指纹**：分析冷启阶段 `mDevice == nullptr` 导致 `Session::Session` 首次崩溃及伴随的 `sysfs_rtc` / `vendor_sysfs_spss` SELinux AVC 拒绝（`persist.vendor.sys.fp.vendor=none` 状态异常）。
