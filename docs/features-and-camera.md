# 相机策略与 `XiaomiParts` 设备增强设计

> 后续减负与相机资产瘦身、次要 HAL 优化计划统一收口于 [optimization-and-debloat-plan.md](optimization-and-debloat-plan.md)。

---

## 1. 相机策略（不内置系统相机，保留 GCam AUX 副摄支持）

- **不将自带相机编入 ROM**：无论是 AOSP `Camera2` 还是 LineageOS `Aperture` 均不随刷机包内置，避免多相机图标冲突并节省空间。
  - 实现方式：在 [parts/Android.bp](../trees/device/xiaomi/sdm845-common/parts/Android.bp) 的 `XiaomiParts` 模块配置 `overrides: ["Camera2", "Aperture"]`。
  - 保留底层相机 HAL（`cameraserver`、`android.hardware.camera.provider@2.4` 等）完整不动，刷机后自行安装适配 SDM845 的 Google Camera (GCam)。
- **GCam 副摄（2x 长焦）白名单**：已在 [vendor.prop](../trees/device/xiaomi/sdm845-common/vendor.prop#L105) 设置：
  `vendor.camera.aux.packagelist=org.codeaurora.snapcam,com.google.android.GoogleCamera,com.google.android.GoogleCameraEng`
  （安装 GCam 时选用上述包名之一即可正常切换 2x 长焦副摄）。

---

## 2. 游戏生态与 `XiaomiParts` 设备增强

遵照「**保留 PixelOS 原滋原味、零框架性能魔改**」的原则：
- **不移植** 耦合 `frameworks/base` 的第三方 `GameSpace`，完整保留 Pixel 原生 **游戏信息中心（Game Dashboard）**。
- 设备侧交互增强全部收口在 [trees/device/xiaomi/sdm845-common/parts/](../trees/device/xiaomi/sdm845-common/parts/)（`XiaomiParts`，不依赖 `lineage-sdk`）：

### 已实现模块

1. **充电控制与旁路供电快捷磁贴（`charging/`）**
   - 通过 `vendor.lineage.health.IChargingControl/default` 对接 `polaris-pixelos/kernel_xiaomi_sdm845@seventeen` 已修复的 `/sys/class/power_supply/battery/charging_enabled`（不断开 VBUS，不触发 `input_suspend` 假离线）。
   - 因为 PixelOS `seventeen` 的 `vendor/lineage` 默认关闭了 `LineageParts`（`TARGET_DISABLE_LINEAGE_SDK = true`），在 `XiaomiParts` 中独立提供 **充电上限（60%–95% 停充，低于上限 5% 恢复）**、**旁路充电开关** 与状态栏 **旁路充电 Quick Settings 磁贴**。
2. **按应用性能 / 温控配置（`thermal/`）**
   - 利用 `/sys/class/thermal/thermal_message/sconfig`，为指定应用自动切换 `Default / Benchmark / Browser / Camera / Dialer / Gaming / Streaming` 档位（与 Pixel 原生 Game Dashboard 互补）。
3. **高通 SDM 屏幕色彩调节（`display/`）**
   - 通过 `vendor.lineage.livedisplay-service.sdm`（`IDisplayModes` 与 `IPictureAdjustment`）提供色彩模式切换（如 `Standard` / `sRGB`）与 HSIC（色调 / 饱和度 / 明度 / 对比度）调节与重启恢复。
   - **说明**：`polaris-pixelos/kernel_xiaomi_sdm845@seventeen` 未集成内核 KCAL 驱动，统一复用高通 SDM 原生硬件调色管线。
4. **息屏感知与 Dirac 音效（`doze/`、`dirac/`）**
   - 继承通用设备树的 `PickupSensor`/`ProximitySensor`（配合 Doze `pulse`）以及耳机 Dirac 音效均衡器界面。

---

## 3. 状态栏常用开关说明

`PixelOS-AOSP` `seventeen` 上游已内置状态栏网速显示（Network Traffic）与双击息屏（Double tap to sleep）等相关功能，本仓库不再为此额外魔改 `frameworks/base` 或 `Settings`。
