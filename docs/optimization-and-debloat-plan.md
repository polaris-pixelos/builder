# PixelOS `seventeen` (`polaris`) 当前进展与收尾清单

> 已完成并上机验证的 Bring-up、内核修复（60 FPS、BT、FP、NFC、BakaSU 签名等）与历史减负均已归档至 [enhancements-and-diff.md](enhancements-and-diff.md)。

## 一、本轮待验收与合入（`feat-axion-enhancements` 分支）

1. **体验增强与系统工具**
   - **EdgeLight 通知边缘流光**（`0003` + `XiaomiParts` 息屏显示页，M3 Expressive `SliderPreference`）
   - **灵动胶囊（Dynamic Bar）**（`0004` + `XiaomiParts` 灵动胶囊页：已补齐 93 条简体中文翻译、物理弹簧展开动效与轻量硬件背景模糊）
   - **设备诊断**（`XiaomiParts` 原生 M3 Expressive `PartsBasePreferenceFragment` 实时硬件状态 + 6 项交互式自检，通过 `overrides` 替换 AOSP 原版 `DeviceDiagnostics`）
   - **性能与内存扩展**（RAM Plus 0–4 GB M3 Expressive `SliderPreference` + `fstab.zram_1g` + 温控配置连续卡片分组）
   - **Live Adaptation 轻量毛玻璃质感**（`ro.surface_flinger.supports_background_blur=1` + `ro.sf.blurs_are_expensive=1` + SystemUI `max_shade_window_blur_radius=20dp` 适配 Adreno 630 + 「设置 → 显示 → 毛玻璃质感」全局实时开关）
2. **UI 统一、去重与安全审计（已完成）**
   - 移除与 PixelOS 17 原生重复的自定义图标形状与移植 Routines，全部 7 个设置页统一继承 `PartsBasePreferenceFragment` + 纯中文无括号标题 + 单行精简说明。
   - 完成全量 `sepolicy` 审计（48 个策略文件）：0 个 `permissive` 域、无多余宽泛豁免；`0001`（ION）与 `0002`（老 TZ 指纹 `/data/vendor_de`）为硬件刚需保留。
3. **收尾步骤**
   - 真机 `9d4b969` 验收本轮全部功能与轻量毛玻璃流畅度 → 确认稳定后将 `feat-axion-enhancements` 合并至 `main`。

## 二、后续可选（不阻塞收尾）

- **GMS / Pixel 可选组件按需启停（Phase 2B）**：实机测得主要后台 RAM 占用为 `AiAi` (~240 MB)、`Wellbeing` (~99 MB)、`SafetyHub` (~84 MB)、Pixel 动态/AI 壁纸 (~74 MB)；可在系统「设置 → 应用」直接停用（停用后 RAM 归 0，仅占只读系统分区存储），或按需在 `XiaomiParts` 增加统一按需开关。
- **正式发版收尾**：在线 OTA / Hugging Face Dataset 发布配置与正式 `user` 签发。

## 三、明确不做 / 已评估放弃

- **高通 DPM / CNE 移除（已评估保留）**：`9d4b969` 实机测量 `dpmd` + `dpmQmiMgr` + `cnd` 合计仅占 **~9 MB RSS**，收益极低且硬删存在通信/IMS 休眠回归风险，决定保留原状。
- **自定义图标形状 RRO**：PixelOS 17 原生「壁纸与风格 → 主屏幕 → 图标」已内置 5 种形状（由闭源 Pixel Launcher 硬编码提供，不走 AOSP RRO）。
- **移植 Routines**：与 PixelOS 17 原生「设置 → 系统 → 自动化与智能 → 自动化规则」重复。
- **Game Space**：与原生 Google Game Dashboard 定位重叠。
- **Recents & Launcher 魔改**：保留闭源 Pixel Launcher，不换回开源 Launcher3。
- **Graphics Architecture 底层魔改 & 重写 QS 布局**：维持 PixelOS 17 原生架构与 Adreno 630 稳定性。
