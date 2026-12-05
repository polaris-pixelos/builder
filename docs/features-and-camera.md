# 功能规划、洁净开源相机与 `XiaomiParts` 设计

---

## 1. 相机策略（不内置系统相机，保留 GCam AUX 副摄支持）

### 当前决策
- **不将自带相机编入 ROM**：无论是 AOSP `Camera2` 还是 LineageOS `Aperture` 均不随刷机包内置，减少镜像体积并避免多相机图标冲突。
  - 实现方式：在 `trees/device/xiaomi/sdm845-common/parts/Android.bp` 的 `XiaomiParts` 模块配置 `overrides: ["Camera2", "Aperture"]`，同时移除 `polaris/overlay-lineage/` 下已无用的 `Aperture` overlay。
  - 保留底层相机 HAL（`cameraserver`、`android.hardware.camera.provider@2.4` 等）完整不动，用户刷机后自行安装 Google Camera (GCam)。
- **GCam 副摄（2x 长焦）白名单**：已在 `trees/device/xiaomi/sdm845-common/vendor.prop` 设置：
  `vendor.camera.aux.packagelist=org.codeaurora.snapcam,com.google.android.GoogleCamera,com.google.android.GoogleCameraEng`
  （89 字节，符合 Android 91 字节属性上限；安装 GCam 时优先选用 `org.codeaurora.snapcam` 或上述 GoogleCamera 包名版本即可正常切换副摄）。

### 补充说明：GCam 与开源相机参考对比
- 网上流传的 BSG / AGC / LMC / Shamim 等 GCam 均基于闭源 Google Camera APK 的反编译 `smali` 修改版，无完整源码，需自行甄别来源与配置；如未来某天希望改回全源码可控的内置相机，可参考下表候选：

| 项目 | 开源协议 | 特点与定位 | 对 `polaris`（IMX363）的适用性 |
| :--- | :--- | :--- | :--- |
| **`LineageOS Aperture`** | Apache-2.0 | 基于 CameraX；干净、稳定、原生支持双摄/扫码/QR/电子防抖 | 已通过 `overrides` 排除，如需恢复可移除 `Aperture` 覆盖项 |
| **[`bjzhou/PhotonCamera`](https://github.com/bjzhou/PhotonCamera)** | Apache-2.0 | 在原版 PhotonCamera 基础上持续活跃维护；支持多帧合成降噪、超分、自定义 `.cube`/`.png`/`.xmp` 胶片 LUT、RAW/DNG 与小米多摄适配 | 若未来需要纯开源内置计算摄影，可从此源码裁剪编译 |
| **[`eszdman/PhotonCamera`](https://github.com/eszdman/PhotonCamera)** | GPL-3.0 | PhotonCamera 原作者主仓，偏重底层算法与试验性功能 | 算法参考价值高，但 GPL-3.0 预装需留意协议边界 |
| **[`GrapheneOS/Camera`](https://github.com/GrapheneOS/Camera)** | MIT | 极简隐私相机，无多余权限与后台行为，CameraX/Camera2 实现 | 极度干净，但无多帧 HDR+ 算法增强 |

---

## 2. 游戏生态：保留 Pixel 游戏信息中心 + `XiaomiParts` 增强

遵照「**保留 PixelOS 原滋原味、零框架大改**」的原则：
- **不移植** 耦合 `frameworks/base` 的第三方 `GameSpace`，完整保留 Pixel 原生 **游戏信息中心（Game Dashboard）**。
- 所有设备级硬件增强全部收口在 **`trees/device/xiaomi/sdm845-common/parts/`（`XiaomiParts`）**：

### `XiaomiParts` 已实现模块

1. **充电控制与旁路供电快捷磁贴（`charging/`）**
   - 通过 `vendor.lineage.health.IChargingControl/default` 对接 `polaris-pixelos/kernel_xiaomi_sdm845@seventeen` 已修复的 `/sys/class/power_supply/battery/charging_enabled`（不断开 VBUS，不触发 `input_suspend` 假离线）。
   - 因为 PixelOS `seventeen` 的 `vendor/lineage` 默认关闭了 `LineageParts`（`TARGET_DISABLE_LINEAGE_SDK = true`），在 `XiaomiParts` 中独立提供 **充电上限（60%–95% 停充，低于上限 5% 恢复）**、**旁路充电开关** 与状态栏 **旁路充电 Quick Settings 磁贴**，不依赖 `lineage-sdk`。
2. **按应用性能 / 温控配置（`thermal/`）**
   - 利用 `/sys/class/thermal/thermal_message/sconfig`，为指定应用自动切换 `Default / Benchmark / Browser / Camera / Dialer / Gaming / Streaming` 档位（与 Pixel 原生 Game Dashboard 互补）。
3. **高通 SDM 屏幕色彩调节（`display/`）**
   - 通过 `vendor.lineage.livedisplay-service.sdm`（`IDisplayModes` 与 `IPictureAdjustment`）在 `XiaomiParts` 提供色彩配置切换（如 `Standard` / `sRGB`）与 HSIC（色调 / 饱和度 / 明度 / 对比度）调节与重启恢复。
   - **说明（未引入 KCAL）**：经核对 `polaris-pixelos/kernel_xiaomi_sdm845@seventeen` 内核源码，未集成内核 KCAL 驱动，因此统一复用高通 SDM 原生硬件调色管线。

---

## 3. 状态栏（网速显示与双击息屏）

经核对 `PixelOS-AOSP/android_packages_apps_Settings@seventeen` 提交记录：
- 仓库历史已包含 **Network Traffic（状态栏网速显示）** 与 **Double tap to sleep（双击息屏）** 相关实现；
- 若实际编出实机包后发现某项在 17 的 PixelOS 设置面板中被隐藏或未完整前向移植，再单独在 `patches/` 中为 `frameworks/base` / `Settings` 增加一个极小补丁，保持上游升级零负担。
