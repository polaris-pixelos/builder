# Android 17 (`PixelOS seventeen`) + Linux 4.19 补丁说明

本目录按 AOSP 相对路径组织（共 **17** 枚：15 枚基础兼容/汉化与原生 UI 补丁 + 2 枚可选体验增强补丁），由 [`scripts/apply-patches.sh`](../scripts/apply-patches.sh) 自动幂等合入。

## 基础兼容与本地化补丁（15 枚）

| 目标仓库 | 补丁文件 | 上游来源 | 原因与作用 |
| :--- | :--- | :--- | :--- |
| `system/sepolicy` | `0001-revert-remove-ion-sepolicy.patch` | `xiaomi-msm8998-devs@3e45d3ac33` | 恢复 Android 17 上游移除的 `/dev/ion` 与 `ion_device` SELinux 策略，匹配 `TARGET_USES_ION := true`。 |
| `system/sepolicy` | `0002-exempt-data-between-core-and-vendor-violators.patch` | `xiaomi-msm8998-devs@7677fc7bad` | 为旧高通/小米 TZ 指纹等组件豁免 `vold` `neverallow` 校验。 |
| `hardware/xiaomi` | `0001-RemoteButtons-drop-Android.bp-referencing-missing-line.patch` | 本地 (`polaris-pixelos`) | 移除上游新增 ATV 遥控器模块 `packages/RemoteButtons/Android.bp`，避免在无 `device/lineage/atv` 的 PixelOS 17 源码树触发 Soong 命名空间报错。 |
| `kernel/xiaomi/sdm845` | `0001-defconfig-polaris-set-LOCALVERSION-to-perf.patch` | 本地 (`polaris-pixelos`) | 将 ROM 内置纯净内核的 `CONFIG_LOCALVERSION` 统一设为全小写 `-perf`（`4.19.325-perf`），与高通/小米原厂规范及独立内核工作流一致。 |
| `build/soong` | `0001-ui-forward-SOONG_GOGC-and-SOONG_GOMEMLIMIT-to-soong_.patch` | 本地 (`polaris-pixelos`) | 透传 `SOONG_GOGC` / `SOONG_GOMEMLIMIT` 给 `soong_build`，配合 `scripts/build.sh` 控制内存峰值防 OOM。 |
| `system/vold` | `0001-vold-guard-missing-metadata-fstab-entry.patch` | 本地 (`polaris-pixelos`) | 为无 `/metadata` 分区的 Oreo 出厂机型在 `is_metadata_wrapped_key_supported()` 补充空指针保护，防 `SIGSEGV`。 |
| `external/libbpf` | `0001-libbpf-probe-BPF_PROG_LOAD-func_info-support-separat.patch` | 本地 (`polaris-pixelos`) | 分离探测 `BPF_PROG_LOAD` 的 `FEAT_PROG_BTF_INFO`，避免 `4.19.325` 内核在带新 BTF 字段时触发 `-E2BIG`。 |
| `packages/modules/Connectivity` | `0001-bpf-adapt-Connectivity-25Q2-26Q2-loading-for-Linux-4.patch` | 本地 (`polaris-pixelos`) | 将已回移植 `BPF_MAP_TYPE_RINGBUF` 的 `4.19.325` 纳入 `NetBpfLoad`/`BpfHandler` 门槛，移除 `ro.bpf.kver_override` 欺骗。 |
| `system/media/audio_route` | `0001-libaudioroute-add-Soong-option-for-legacy-struct-ctl.patch` | 本地 (`polaris-pixelos`) | 新增 `libaudioroute:legacy_ctl_values` Soong 开关保留旧版 `struct ctl_values` ABI，兼容预编译 `libaudioroute_ext.so`。 |
| `frameworks/base` | `0001-bootanimation-fit-oversized-animations-uniformly-wit.patch` | 本地 (`polaris-pixelos`) | 在 `BootAnimation.cpp` 按显示边界等比缩放超大开机动画，修复 `1080x2424` 动画在 `1080x2160` 屏底部裁切。 |
| `frameworks/base` | `0002-SystemUI-display-NetworkTraffic-in-clean-single-line.patch` | 本地 (`polaris-pixelos`) | 将状态栏网速指示器改为 12sp 单行等宽数字（`tnum`）显示，消除 8sp 双行堆叠观感。 |
| `packages/apps/Settings` | `0001-ChargingControl-add-bypass-charging-toggle.patch` | 本地 (`polaris-pixelos`) | 在原生「充电控制」页集成与 `HealthInterface` 互斥的旁路供电开关，去除与 `XiaomiParts` 的重复入口。 |
| `packages/apps/Settings` | `0002-Settings-add-Simplified-Chinese-translations-for-cus.patch` | 本地 (`polaris-pixelos`) | 为 PixelOS 缺失简体中文的 `custom_strings.xml`（343 项）与 `custom_plurals.xml`（热点最大连接数摘要）补全 `values-zh-rCN` 翻译。 |
| `packages/apps/Settings` | `0003-Settings-move-Spoofing-to-Security-and-Privacy.patch` | 本地 (`polaris-pixelos`) | 将「伪装 (`Spoofing`)」从开发者选项移至「设置 → 安全与隐私 → 更多安全与隐私设置」，关闭开发者选项也可访问与搜索。 |
| `packages/apps/Settings` | `0004-Settings-polish-M3-card-grouping-for-sound-and-spoofing.patch` | 本地 (`polaris-pixelos`) | 为「声音与振动」底部新增「音效」分类独立承载杜比全景声，并将「伪装」页底部「恢复默认设置」收入无标题独立卡片组。 |

## 可选体验增强补丁（2 枚，源自 AxionOS）

| 目标仓库 | 补丁文件 | 上游来源 | 原因与作用 |
| :--- | :--- | :--- | :--- |
| `frameworks/base` | `0003-SystemUI-add-EdgeLight-notification-edge-glow.patch` | `AxionAOSP` 移植适配 | 新增息屏通知边缘流光（EdgeLight），支持颜色模式、自定义色、扩散与亮度调节。 |
| `frameworks/base` | `0004-SystemUI-add-Axion-Dynamic-Bar.patch` | `AxionAOSP` 移植适配 | 新增状态栏/锁屏动态胶囊（Dynamic Bar），支持媒体、计时、充电、蓝牙、热点等实时事件。 |

## 为什么没有沿用 `<4.14` 时代的 `system/bpf` / `system/core` 补丁？

1. **eBPF 无需 `ro.bpf.kver_override`**：`kernel_xiaomi_sdm845@seventeen`（`4.19.325`）已完整回移植 `BPF_MAP_TYPE_SK_STORAGE`、`BPF_MAP_TYPE_RINGBUF`、`BPF_F_MMAPABLE` 及 `PTR_TO_MEM` verifier 支持；配合 `external/libbpf` 与 `Connectivity` 两枚最小补丁即可直接以 `bpf.progs_loaded=1` 原生通过加载。
2. **FBE 加密**：`4.19.325` 已具备 `fs/crypto/keyring.c` 与 `FS_IOC_ADD_ENCRYPTION_KEY`，仅在无 `/metadata` 设备上需要 `system/vold` 的空指针判空修复，搭配 `fstab.qcom` 中的 `fileencryption=...:v2` 即可正常通过用户存储初始化。
