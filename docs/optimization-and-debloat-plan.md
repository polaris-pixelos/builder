# PixelOS `seventeen` (`polaris`) 后续规划与优化清单

> 已完成并上机验证的 Bring-up、内核修复（60 FPS、BT、FP、NFC、BakaSU 签名等）与历史减负均已归档至 [enhancements-and-diff.md](enhancements-and-diff.md)。本文档仅保留**当前在研、已确认下一阶段、以及延后/不做**的精简规划。

## 一、当前在研（`feat-axion-enhancements` 分支）

1. **三项 AxionOS 体验移植**（已提交待真机测试，CI 构建 `#49697715733`）：
   - **EdgeLight** 通知边缘流光（`0003` + `XiaomiParts` 息屏显示页）
   - **Dynamic Bar** 动态胶囊（`0004` + `XiaomiParts` 动态胶囊页）
   - **Routines** 自动化规则（`0005` + `XiaomiParts` 自动化页 + QS 快捷磁贴）
2. **真机 UI 审计与收口（待新包刷入后一并修复）**：
   - **温控配置页卡片断裂修复**：`ThermalSettingsFragment.java` 在无自定义温控应用时，直接将所有应用 `ListPreference` 添加到 `PreferenceScreen`，导致 `PartsBasePreferenceFragment.applyGroupSpacing()` 在每个应用之间都插入 `GroupSpacerPreference`，使每个应用变成独立圆角卡片。修复方案：无自定义项时也用 `UntitledPreferenceCategory` 包裹所有应用列表，合并为单一连续 M3 卡片。
   - **新页面实机目测**：新包刷入后用 ADB 逐页截屏核对 `DynamicBarActivity`、`RoutinesActivity`、`DozeSettingsActivity`（检查 `EdgeLight` 滑杆是否需换为 SettingsLib `SliderPreference`）、QS `RoutinesTile` 弹窗与 Dynamic Bar 胶囊。
   - 全部验证通过后合并至 `main`。

## 二、下一阶段已确认规划（合并 `main` 后按序推进）

按风险从低到高、保持 PixelOS 原生架构与低维护成本推进：

1. **自定义 App 图标形状**
   - 范围：新增纯 XML RRO 叠加层（三星 Squircle、iOS/国产圆角方形 RoundedRect、鹅卵石 Pebble、水滴 Teardrop），并在 `XiaomiParts` 提供 `OverlayManager` 切换入口。
   - 优势：零 `frameworks/base` 侵入，维护成本极低。
2. **AxDiagnostic 硬件诊断**
   - 范围：集成 `AxionAOSP/android_packages_apps_AxDiagnostics` 为系统预装应用，适配 `polaris`（SDM845）的 CPU/GPU/电池/温控/存储 sysfs 节点，支持硬件自检与实时状态浮窗。
   - 优势：独立 Kotlin 应用，不侵入系统框架。
3. **Live Adaptation 轻量化磨砂质感**
   - 原则：**只加磨砂半透明 + 动态取色质感，不重写控制中心大布局**；在设置内提供开关与适配 Adreno 630 帧率的模糊强度控制。
   - 覆盖范围：控制中心（QS 面板）、通知中心与通知卡片、音量条与音频输出弹窗、电源菜单、锁屏媒体卡片与底部快捷按钮、最近任务背景（Recents Scrim）。
   - 避开区域：常规滚动列表、第三方 App 窗口、桌面常驻大面积毛玻璃（防止 845 GPU 掉帧发热）。

## 三、延后与不做清单

### 暂缓 / 按需评估
- **GMS / Pixel 重型组件裁剪（Phase 2B）**：保留 Google One 核心（GmsCore / Photos / Drive / Sync），其余如 `AiAi`、重型壁纸、`GoogleTTS`、`Wellbeing` 视日常内存占用按需通过 `overrides` 裁剪。
- **高通 DPM / CNE 策略服务**：后续可先通过 `vendor.prop` 关闭验证无回归后再评估移除。
- **Extra Gems 精选与玻璃质感锁屏时钟**：如侧边栏、锁屏媒体封面、Pulse 律动或 `RenderEffect` 玻璃时钟，待上述三项完成后按需挑选。
- **在线 OTA / R2 发布与 `sepolicy` 豁免收窄**：稳定发版阶段统一收尾。

### 明确不做
- **Game Space**：与原生 Google Game Dashboard 定位重叠。
- **Recents & Launcher 魔改**：保留闭源 Pixel Launcher，不换回开源 Launcher3。
- **Graphics Architecture 底层魔改**：不强行开启全局 Vulkan 或大改 SurfaceFlinger/hwui（Adreno 630 老驱动易偏色/闪退，月更冲突高）。
- **整套重写 QS 布局**：与 PixelOS 17 新版 QS 架构冲突极大，得不偿失。
