# 功能规划、洁净开源相机与 `XiaomiParts` 设计

---

## 1. 洁净开源相机调研与选型

先说清楚 **Google Camera (GCam)** 的现实边界：
- 网上流传的 BSG / AGC / LMC / Shamim 等 GCam 全部是基于闭源 Google Camera APK 的反编译 `smali` 修改版，**没有源码**，因此无法彻底保证无弹窗、不向 `/sdcard` 根路径写日志或遥测。
- 如果你想从源码自行编译、彻底可控、零垃圾日志与弹窗，目前社区可用的开源方案如下：

| 项目 | 开源协议 | 特点与定位 | 对 `polaris`（IMX363）的适用性 |
| :--- | :--- | :--- | :--- |
| **`LineageOS Aperture`**（PixelOS `seventeen` 已内置） | Apache-2.0 | 基于 CameraX；干净、稳定、原生支持双摄/扫码/QR/电子防抖 | **开箱即用**，适合作为默认系统相机，后续可只用 RRO overlay 替换图标/细节配置 |
| **[`bjzhou/PhotonCamera`](https://github.com/bjzhou/PhotonCamera)** | Apache-2.0 | 在原版 PhotonCamera 基础上持续活跃维护；支持多帧合成降噪、超分、自定义 `.cube`/`.png`/`.xmp` 胶片 LUT、RAW/DNG 与小米多摄适配 | **最接近“开源版 GCam”的计算摄影选择**，全源码可控，可自行删掉多余存储权限或写日志逻辑后打包预装 |
| **[`eszdman/PhotonCamera`](https://github.com/eszdman/PhotonCamera)** | GPL-3.0 | PhotonCamera 原作者主仓，偏重底层算法与试验性功能 | 算法参考价值高，但 GPL-3.0 预装需留意协议边界 |
| **[`GrapheneOS/Camera`](https://github.com/GrapheneOS/Camera)** | MIT | 极简隐私相机，无多余权限与后台行为，CameraX/Camera2 实现 | 极度干净，但无多帧 HDR+ 算法增强 |

### 推荐做法
1. 保留 PixelOS 内置的 **`Aperture`** 作为系统基础相机（确保锁屏快捷启动、第三方调用与视频录制 100% 稳定）；
2. 拉取 **`bjzhou/PhotonCamera`** 源码自行审计裁剪（移除不需要的外部根目录日志路径与遥测），编译 APK 后作为独立 prebuilt 应用放进设备树（例如仅授予自身沙盒目录存储权限，日常拍照用 PhotonCamera、日常扫码/视频用 Aperture）。

---

## 2. 游戏生态：保留 Pixel 游戏信息中心 + `XiaomiParts` 增强

遵照「**保留 PixelOS 原滋原味、零框架大改**」的原则：
- **不移植** 耦合 `frameworks/base` 的第三方 `GameSpace`，完整保留 Pixel 原生 **游戏信息中心（Game Dashboard）**。
- 所有设备级硬件增强全部收口在 **`trees/device/xiaomi/sdm845-common/parts/`（`XiaomiParts`）**：

### `XiaomiParts` 迭代路线

1. **充电控制（优先级最高）**
   - 对接 `arisvia/kernel-builder@sdm845` 已修复的 `/sys/class/power_supply/battery/charging_enabled`（不断开 VBUS，不触发 `input_suspend` 假离线）。
   - 因为 PixelOS `seventeen` 的 `vendor/lineage` 默认关闭了 `LineageParts` (`TARGET_DISABLE_LINEAGE_SDK = true`)，在 `XiaomiParts` 中独立提供 **充电上限（如 80% 停充 / 恢复阈值）与旁路充电开关**，不依赖 `lineage-sdk`。
2. **按应用性能 / 温控配置（Thermal Profiles）**
   - 利用 `sdm845-common` 现有的高通 `thermal` / `powerhint` 节点，为指定应用自动切换 `Default / Benchmark / Gaming / Battery` 档位。
3. **屏幕色彩微调（KCAL）与触控增强**
   - 保持轻量独立设置页和快捷磁贴，不入侵 `SystemUI` 与 `Settings` 主框架。

---

## 3. 状态栏（网速显示与双击息屏）

经核对 `PixelOS-AOSP/android_packages_apps_Settings@seventeen` 提交记录：
- 仓库历史已包含 **Network Traffic（状态栏网速显示）** 与 **Double tap to sleep（双击息屏）** 相关实现；
- 若实际编出实机包后发现某项在 17 的 PixelOS 设置面板中被隐藏或未完整前向移植，再单独在 `patches/` 中为 `frameworks/base` / `Settings` 增加一个极小补丁，保持上游升级零负担。
