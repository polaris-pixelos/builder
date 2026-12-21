# 相机策略、精简边界与 `XiaomiParts` 模块总览

> 后续规划见 [optimization-and-debloat-plan.md](optimization-and-debloat-plan.md)，完整改动追踪见 [enhancements-and-diff.md](enhancements-and-diff.md)。

## 1. 相机与默认应用裁剪

- **不内置系统相机，保留底层 HAL 给 GCam**：
  - 在 [parts/Android.bp](../trees/device/xiaomi/sdm845-common/parts/Android.bp) 中通过 `XiaomiParts` 的 `overrides` 排除了 AOSP `Camera2` 与 Lineage `Aperture`；底层相机 HAL 保持完整。
  - 已在 [vendor.prop](../trees/device/xiaomi/sdm845-common/vendor.prop) 配置 `vendor.camera.aux.packagelist=org.codeaurora.snapcam,com.google.android.GoogleCamera,com.google.android.GoogleCameraEng`，使用对应包名的 GCam 即可调用 2x 长焦副摄。
- **一并剔除的冗余/古早组件**：
  - 通过同一 `overrides` 列表额外移除 `MusicFX`、`AudioFX`、`Stk`、`BasicDreams`、`BookmarkProvider`、`SimAppDialog` 与无对应 HAL 却空占后台内存的 `TouchGestures`。

## 2. Pixel 原生保留 vs `XiaomiParts` 设备增强

遵照「**保留 PixelOS 原生体验、低侵入可维护**」原则：
- **原生态功能交给 PixelOS**：保留 Pixel Launcher、ThemePicker、Game Dashboard、原生状态栏网速与双击息屏、原生 **LiveDisplay**（通过 `vendor.lineage.livedisplay-service.sdm` 提供色彩配置文件与 HSIC 画面调节）、Play Integrity 覆写（[已移至「更多安全与隐私设置」](../patches/packages/apps/Settings/0003-Settings-move-Spoofing-to-Security-and-Privacy.patch)）、`ParanoidSense` 人脸解锁与原生「充电控制」（[已合入旁路供电开关](../patches/packages/apps/Settings/0001-ChargingControl-add-bypass-charging-toggle.patch)）。
- **`XiaomiParts` 承载硬件专属能力与轻量化系统增强**（位于 [trees/device/xiaomi/sdm845-common/parts/](../trees/device/xiaomi/sdm845-common/parts/)，已去除全局 `persistent="true"` 并统一为 PixelOS 17 `PartsBasePreferenceFragment` M3 Expressive 卡片风格）：

| 模块 | 实现位置 | 功能与底层接口 |
| :--- | :--- | :--- |
| **旁路供电快捷磁贴** | `charging/` | 保留状态栏 Quick Settings 旁路开关磁贴，直调 `IChargingControl/default`（内核 `charging_enabled` 不断 VBUS）并与原生限电互斥；完整限电 UI 统一在系统「充电控制」页。 |
| **指纹支付按需开关** | `pay/` | 位于「安全与隐私 → 更多安全与隐私设置」，控制微信 Soter / 支付宝 IFAA（默认关闭 = 0 常驻进程），通过 `persist.sys.xiaomi.pay.*` 与包级禁用/隐藏按需启停；`IFAAService` 已移除 `persistent="true"` 改为按需拉起。 |
| **设备性能与优化** | `perf/`、`thermal/` | 位于「设置 → 系统」统一入口：支持内核预设切换（省电/均衡/性能 → `init.qcom.power.rc`）、RAM Plus（ZRAM 关闭/2G/3G/4G 及 LZ4/ZSTD → `init.polaris.zram.rc`）及 PixelOS M3 分应用温控（`sconfig`）。 |
| **杜比全景声（Dolby Atmos）** | `parts/dolby/` + `dolby-service/` | 位于「设置 → 声音与振动」，完全替代老旧 Dirac；底层采用 32 位 `libswdap.so` + 64 位 `dms@2.0` 服务；由独立零 UI 守护进程 `XiaomiDolbyService`（`IDolbyService` Binder 通信）承载 Session 0 音效，开启时免 LMKD 杀启、关闭时隐藏归零进程。 |
| **息屏显示与边缘流光** | `doze/` | 提供抬手亮屏、接近唤醒、口袋防误触，以及通知边缘流光（EdgeLight）颜色/扩散/亮度配置。 |
| **动态胶囊（Dynamic Bar）** | `dynamicbar/` | 位于「设置 → 系统」，提供动态胶囊总开关、锁屏显示选项与分场景事件开关（联动 `0004` SystemUI 补丁）。 |
| **自动化规则（Routines）** | `routines/` | 位于「设置 → 系统」（可由 QS 磁贴长按直达），支持可视化新建/编辑规则与一键预设模板（联动 `0005` SystemUI 补丁）。 |
