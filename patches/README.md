# 4.19 内核适配 Android 17 (`PixelOS seventeen`) 补丁说明

本目录按 AOSP 相对路径组织，由 `scripts/apply-patches.sh` 自动幂等合入。

## 当前默认合入的补丁

| 目标仓库 | 补丁文件 | 上游来源 / Commit | 原因 |
| :--- | :--- | :--- | :--- |
| `system/sepolicy` | `0001-revert-remove-ion-sepolicy.patch` | `xiaomi-msm8998-devs/android_system_sepolicy@3e45d3ac33` (Nolen Johnson) | Android 17 上游移除了 `/dev/ion` 与 `ion_device` SELinux 策略；`sdm845` 仍启用 `TARGET_USES_ION := true`，实测 PixelOS `seventeen` 未合入此回退，必须保留（已针对 17 上游上下文适配）。 |
| `system/sepolicy` | `0002-exempt-data-between-core-and-vendor-violators.patch` | `xiaomi-msm8998-devs/android_system_sepolicy@7677fc7bad` (Michael Bestas) | 允许旧高通/小米 TZ 指纹等组件豁免 `vold` `neverallow` 校验；实测 PixelOS `seventeen` 尚未包含。 |
| `build/soong` | `0001-ui-forward-SOONG_GOGC-and-SOONG_GOMEMLIMIT-to-soong_.patch` | 本地适配 (`polaris-pixelos`) | 在 `ui/build/soong.go` 将 `SOONG_GOGC` 与 `SOONG_GOMEMLIMIT` 环境变量透传给 `soong_build`，配合 `scripts/build.sh` 控制 Soong 分析阶段内存峰值以防 32 GB 内存环境 OOM。 |
| `hardware/lineage/compat` | `0001-libwfdservice_shim-adapt-for-Android-17-libaudiobase.patch` | 本地适配 (`polaris-pixelos`) | Android 17 将 `AudioSystem` 从 `libaudioclient` 拆出至 `libaudiobase` 且 `setDeviceConnectionState()` 新增尾部 `deviceSwitch` 参数；为预编译 WFD 库补充 `libaudiobase` 链接及 3 参数兼容封装。 |
| `system/vold` | `0001-vold-guard-missing-metadata-fstab-entry.patch` | 本地适配 (`polaris-pixelos`) | `polaris`（API 26 出厂）未配置 `/metadata` 分区，Android 17 `FsCrypt.cpp` 中 `is_metadata_wrapped_key_supported()` 未判空直接解引用 `GetEntryForMountPoint(&fstab_default, "/metadata")` 导致 `vold` `SIGSEGV`（`enablefilecrypto_failed`）；为其补充空指针保护。 |

## 为什么没有把 `system/bpf` / `Connectivity` / `system/core` 的旧补丁全搬过来？

经实测核对 `PixelOS-AOSP` `seventeen` 与 `polaris-pixelos/kernel_xiaomi_sdm845@seventeen` (`4.19.325`) 源码后确认：

1. **eBPF 版本门禁已原生支持属性覆写**：
   - PixelOS `seventeen` 的 `system/bpf/loader/bpfloader.rs` 与 `packages/modules/Connectivity/bpf/headers/include/bpf/KernelUtils.h` 均已内置 `ro.bpf.kver_override` 支持；
   - `polaris-pixelos/kernel_xiaomi_sdm845@seventeen`（`4.19.325`）已完整回移植 `BPF_MAP_TYPE_SK_STORAGE`、`BPF_MAP_TYPE_RINGBUF`、`BPF_MAP_TYPE_DEVMAP_HASH`、`BPF_F_MMAPABLE` 及 `PTR_TO_MEM` verifier 支持；
   - 因此已在 `trees/device/xiaomi/sdm845-common/product.prop` 设置 `ro.bpf.kver_override=5.10.239`，无需再对 `system/bpf` 或 `Connectivity` 打裁剪 ringbuf 的 hack 补丁。
   - *注*：若未来 PixelOS 升级到 Android 17 QPR4 触发 `NetBpfLoad.cpp` 中的 `isAtLeast26Q4`（要求 5.15），可将 `ro.bpf.kver_override` 调至 `5.15.170` 或为 `NetBpfLoad.cpp` 补充放宽补丁。
2. **File-based Encryption (fscrypt)**：
   - `4.19.325` 已具备 `fs/crypto/keyring.c` 与 `FS_IOC_ADD_ENCRYPTION_KEY`，仍无需 `<4.14` 时代 `system/core` / `system/vold` 的 `libkeyutils` session keyring 回退；实机测试暴露出的唯一阻塞是无 `/metadata` 分区设备在 `FsCrypt.cpp` `is_metadata_wrapped_key_supported()` 触发空指针 `SIGSEGV`，已由上方 `system/vold` 最小补丁修复。
