# 4.19 内核适配 Android 17 (`PixelOS seventeen`) 补丁说明

本目录按 AOSP 相对路径组织，由 `scripts/apply-patches.sh` 自动幂等合入。

## 当前默认合入的补丁

| 目标仓库 | 补丁文件 | 上游来源 / Commit | 原因 |
| :--- | :--- | :--- | :--- |
| `system/sepolicy` | `0001-revert-remove-ion-sepolicy.patch` | `xiaomi-msm8998-devs/android_system_sepolicy@3e45d3ac33` (Nolen Johnson) | Android 17 上游移除了 `/dev/ion` 与 `ion_device` SELinux 策略；`sdm845` 仍启用 `TARGET_USES_ION := true`，实测 PixelOS `seventeen` 未合入此回退，必须保留（已针对 17 上游上下文适配）。 |
| `system/sepolicy` | `0002-exempt-data-between-core-and-vendor-violators.patch` | `xiaomi-msm8998-devs/android_system_sepolicy@7677fc7bad` (Michael Bestas) | 允许旧高通/小米 TZ 指纹等组件豁免 `vold` `neverallow` 校验；实测 PixelOS `seventeen` 尚未包含。 |
| `build/soong` | `0001-ui-forward-SOONG_GOGC-and-SOONG_GOMEMLIMIT-to-soong_.patch` | 本地适配 (`polaris-pixelos`) | 在 `ui/build/soong.go` 将 `SOONG_GOGC` 与 `SOONG_GOMEMLIMIT` 环境变量透传给 `soong_build`，配合 `scripts/build.sh` 控制 Soong 分析阶段内存峰值以防 32 GB 内存环境 OOM。 |
| `system/vold` | `0001-vold-guard-missing-metadata-fstab-entry.patch` | 本地适配 (`polaris-pixelos`) | `polaris`（API 26 出厂）未配置 `/metadata` 分区，Android 17 `FsCrypt.cpp` 中 `is_metadata_wrapped_key_supported()` 未判空直接解引用 `GetEntryForMountPoint(&fstab_default, "/metadata")` 导致 `vold` `SIGSEGV`（`enablefilecrypto_failed`）；为其补充空指针保护。 |
| `external/libbpf` | `0001-libbpf-probe-BPF_PROG_LOAD-func_info-support-separat.patch` | 本地适配 (`polaris-pixelos`) | 在 `features.c` 单独探测 `BPF_PROG_LOAD` 的 `FEAT_PROG_BTF_INFO` 支持：回移植了 `BTF_KIND_FUNC` 但 `union bpf_attr` 仍止步于 `expected_attach_type` 的 `4.19.325` 内核保留 BTF 类型定义同时省略不被接受的 `prog_btf_fd`/`func_info`/`line_info`，避免 `bpf_check_uarg_tail_zero()` 返回 `-E2BIG`。 |
| `packages/modules/Connectivity` | `0001-bpf-adapt-Connectivity-25Q2-26Q2-loading-for-Linux-4.patch` | 本地适配 (`polaris-pixelos`) | 针对已回移植 `BPF_MAP_TYPE_RINGBUF` 的 Linux `4.19.325` 内核适配 `NetBpfLoad.cpp`、`BpfHandler.cpp`、`bpf_helpers.h` 与 `netd.c`（放宽 `25Q2`/`25Q4`/`26Q4` 内核版本门槛至 `4.19` 并将 Ringbuf map `min_kver` 从 `KVER_5_10` 降为 `KVER_4_19`），移除对 `ro.bpf.kver_override` 的依赖。 |
| `system/media/audio_route` | `0001-libaudioroute-add-Soong-option-for-legacy-struct-ctl.patch` | 本地适配 (`polaris-pixelos`) | 增加 `libaudioroute:legacy_ctl_values` Soong 开关（`-DAUDIO_ROUTE_LEGACY_CTL_VALUES`），保留不含 `byte_size` 的旧版 `struct ctl_values` ABI 以兼容预编译 `libaudioroute_ext.so`。 |
| `frameworks/base` | `0001-bootanimation-fit-oversized-animations-uniformly-wit.patch` | 本地适配 (`polaris-pixelos`) | 在 `BootAnimation.cpp` 当动画尺寸超出目标屏幕时按屏幕边界计算等比缩小系数（不放大原尺寸内动画），解决 `1080x2424` 开机动画在 `polaris` (`1080x2160`) 底部裁切 `"Powered by Android"` 的问题。 |
| `frameworks/base` | `0002-SystemUI-keep-native-NavigationBar-on-handheld-phone.patch` | 本地适配 (`polaris-pixelos`) | 在 `NavigationBarControllerImpl.java` 对单手非大屏手机（`!mIsLargeScreen && mIsPhone`）固定走原生 `NavigationBar`（同步更新 `NavigationBarControllerImplTest.java`），解决 `enable_taskbar_on_phones` 下 `SetupNavLayoutter` (`96dp`) 与 `taskbar_phone_size` (`48dp`) 冲突导致 SUW / 3 键导航栏被裁切挤压到右下角的问题。 |
| `packages/apps/Settings` | `0001-ChargingControl-add-bypass-charging-toggle.patch` | 本地适配 (`polaris-pixelos`) | 在 PixelOS 原生 `ChargingControlSettings` 页面直接合入「旁路供电」开关（调用 `IChargingControl/default` HAL 并与 `HealthInterface` 定时/限电开关互斥），消除与 `XiaomiParts` 的重复入口且零改动 `frameworks/base`。 |
| `packages/apps/Settings` | `0002-Settings-add-Simplified-Chinese-translations-for-cus.patch` | 本地适配 (`polaris-pixelos`) | 为 PixelOS 上游缺失简体中文翻译的 `res/values/custom_strings.xml`（共 343 条可翻译项，含 LiveDisplay、充电控制、刷新率、设备伪装 PIF/TrickyStore 等）补全 `res/values-zh-rCN/custom_strings.xml`。 |

## 为什么没有把 `system/bpf` / `system/core` 的旧补丁全搬过来？

经实测核对 `PixelOS-AOSP` `seventeen` 与 `polaris-pixelos/kernel_xiaomi_sdm845@seventeen` (`4.19.325`) 源码与真机启动日志后确认：

1. **eBPF 适配不再依赖 `ro.bpf.kver_override` 欺骗**：
   - `polaris-pixelos/kernel_xiaomi_sdm845@seventeen`（`4.19.325`）已完整回移植 `BPF_MAP_TYPE_SK_STORAGE`、`BPF_MAP_TYPE_RINGBUF`、`BPF_MAP_TYPE_DEVMAP_HASH`、`BPF_F_MMAPABLE` 及 `PTR_TO_MEM` verifier 支持；
   - 配合上方 `external/libbpf`（分离探测 `FEAT_PROG_BTF_INFO` 规避 `BPF_PROG_LOAD` `-E2BIG`）与 `packages/modules/Connectivity`（将 `NetBpfLoad`/`BpfHandler`/Ringbuf 门槛适配至回移植后的 `4.19`）两枚最小补丁，原生无需再伪装内核版本号，`ro.bpf.kver_override=5.10.239` 已从 `product.prop` 移除，`bpf.progs_loaded=1` 实机通过。
2. **File-based Encryption (fscrypt)**：
   - `4.19.325` 已具备 `fs/crypto/keyring.c` 与 `FS_IOC_ADD_ENCRYPTION_KEY`，仍无需 `<4.14` 时代 `system/core` / `system/vold` 的 `libkeyutils` session keyring 回退；实机测试暴露出的唯一阻塞是无 `/metadata` 分区设备在 `FsCrypt.cpp` `is_metadata_wrapped_key_supported()` 触发空指针 `SIGSEGV`，已由上方 `system/vold` 最小补丁修复。
