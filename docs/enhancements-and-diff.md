# PixelOS `seventeen` (`polaris`) 定制增强与原生差异追踪台账

> **维护约定（必读）**：为保证始终清晰掌握当前固件与**原滋原味 PixelOS `seventeen`** 之间的每一处差异、确保所有改动可回溯与可剥离，**今后每次新增、修改或删除系统补丁、设备树特调、`XiaomiParts` 模块、内核特性或属性配置时，必须在同一次提交中同步更新本文档**（先更新上方“当前差异总览”，再在下方“增量变更台账”追加一条记录）。

---

## 1. 与原滋原味 PixelOS `seventeen` 的边界划分

### 1.1 保持“原滋原味”的组件（零代码魔改）
以下模块直接跟踪上游 `PixelOS-AOSP` `seventeen`，**未打任何功能性修改补丁**：
- `frameworks/base`、`packages/apps/Settings`、`vendor/custom`、`system/core`、`packages/modules/Connectivity`、`system/bpf`
- Pixel 原生体验完整保留：Pixel Launcher、ThemePicker、Pixel 游戏信息中心（Game Dashboard）、Play Integrity 原生覆写机制、`ParanoidSense` 人脸解锁（在 [custom_polaris.mk](../trees/device/xiaomi/polaris/custom_polaris.mk) 启用 `TARGET_FACE_UNLOCK_SUPPORTED := true` 并继承 `vendor/custom/config/common_full_phone.mk`）。
- 未引入第三方侵入式 `GameSpace` 或框架层状态栏魔改（状态栏网速显示与双击息屏由 PixelOS 上游内置提供）。

### 1.2 必须进行的“4.19 / SDM845 / `polaris` 兼容层”（与硬件代差有关，非功能魔改）
- **上游最小补丁**（[patches/](../patches/)，共 `5` 枚）：
  - `system/sepolicy/`（2 枚）：`/dev/ion` 策略回退与旧小米/高通组件 `vold` `neverallow` 豁免。
  - `system/vold/`（1 枚）：[0001-vold-guard-missing-metadata-fstab-entry.patch](../patches/system/vold/0001-vold-guard-missing-metadata-fstab-entry.patch)，为 `is_metadata_wrapped_key_supported()` 补充 `nullptr` 检查，修复无 `/metadata` 分区的 Oreo 出厂机型开机 `enablefilecrypto_failed` (`SIGSEGV`)。
  - `build/soong/`（1 枚）：[0001-ui-forward-SOONG_GOGC-and-SOONG_GOMEMLIMIT-to-soong_.patch](../patches/build/soong/0001-ui-forward-SOONG_GOGC-and-SOONG_GOMEMLIMIT-to-soong_.patch)，将 `SOONG_GOGC` / `SOONG_GOMEMLIMIT` 透传给 `soong_build`（配合 [scripts/build.sh](../scripts/build.sh) 按总内存自动设 `SOONG_GOGC=25` / `SOONG_GOMEMLIMIT=34GiB`）。
  - `hardware/lineage/compat/`（1 枚）：[0001-libwfdservice_shim-adapt-for-Android-17-libaudiobase.patch](../patches/hardware/lineage/compat/0001-libwfdservice_shim-adapt-for-Android-17-libaudiobase.patch)，为 `libwfdservice_shim` 链接 `libaudiobase` 并提供 `AudioSystem::setDeviceConnectionState()` 三参数兼容封装。
- **eBPF 版本欺骗**（[product.prop](../trees/device/xiaomi/sdm845-common/product.prop)）：设置 `ro.bpf.kver_override=5.10.239`，配合内核侧 backport 的 5.10 BPF 特性原生通过 Android 17 `bpfloader` 检查。
- **SDM845 CAF HAL、ION ABI 与 V4L2 适配**：
  - [manifests/polaris-17.xml](../manifests/polaris-17.xml) 指向 `polaris-pixelos/hardware_qcom_{audio,display,media}@seventeen`（继承自 `lineage-23.2-caf-sdm845`）与 `polaris-pixelos/vendor_xiaomi_{polaris,sdm845-common}@seventeen`。
  - [BoardConfigCommon.mk](../trees/device/xiaomi/sdm845-common/BoardConfigCommon.mk) 显式锁定 `QCOM_SOONG_NAMESPACE := hardware/qcom-caf/sdm845`（防止 `lineage-24.0` 上游 `qcom_defs.mk` 将 `4.19` 下的 `sdm845` 误切到 `sm8250`）。
  - **ION 与视频 HAL**：[sdm845.mk](../trees/device/xiaomi/sdm845-common/sdm845.mk) 启用 `soong_config_set_bool,libion,legacy_impl,true` 与 `lineage_health` 布尔变量修复、移除已废弃的 `disable_configstore`；`hardware/qcom-caf/sdm845/{display,media}` 适配 `TARGET_ION_ABI_VERSION >= 2`，并在 `libgralloccore`、`libOmxVdec`、`libOmxVenc` 的 `Android.bp` 添加 `include_dirs: ["system/memory/libion/kernel-headers"]`；`omx_vdec_v4l2.cpp` 改用 `V4L2_BUF_FLAG_DATA_CORRUPT`。
- **闭源 Blobs、VINTF 与 SELinux Android 17 适配**：
  - **WFD 闭源库 ELF 依赖修复**（`vendor/xiaomi/sdm845-common` 与 [extract-files.py](../trees/device/xiaomi/sdm845-common/extract-files.py)）：`libwfdcommonutils.so` 移除 `libheif.so`；`libwfdservice.so` 将音频类型依赖更新为 `android.media.audio.common.types-V5-cpp.so` 并补充 `libwfdservice_shim.so`；`libwfdmmsrc_system.so` 补充 `libaudiobase.so`。
  - **VINTF 与 UFFD GC**：[manifest.xml](../trees/device/xiaomi/sdm845-common/manifest.xml) 升级至 `target-level="7"` 并保留 [framework_compatibility_matrix.xml](../trees/device/xiaomi/sdm845-common/framework_compatibility_matrix.xml)；因 `polaris` 为 API 26 出厂且非 GKI `4.19.325` 缺少 FCM level 7 强制要求的 `KFENCE`/`HAVE_MOVE_PMD`/`HAVE_MOVE_PUD`/`CFI_CLANG` 以及 `MREMAP_DONTUNMAP`，在 [sdm845.mk](../trees/device/xiaomi/sdm845-common/sdm845.mk) 显式设置 `PRODUCT_OTA_ENFORCE_VINTF_KERNEL_REQUIREMENTS := false` 与 `PRODUCT_ENABLE_UFFD_GC := false`（防止 `<unknown-kernel>` 触发 UFFD GC 默认开启）。
  - **SELinux、属性与运行时初始化修复**：
    - [sepolicy/vendor/](../trees/device/xiaomi/sdm845-common/sepolicy/vendor/) 从 `legacy` 前缀全面迁移至 `generic`/`qva` `vendor_*` 类型（含 `hal_bluetooth_default` 替换、`hal_client_domain(radio, vendor_hal_{datafactory,iwlanservice}_qti)`、移除重复 `persist_audio_file`）；修正 [genfs_contexts](../trees/device/xiaomi/sdm845-common/sepolicy/vendor/genfs_contexts) 中 `white` LED 实际路径为 `qcom,pwms@d000/leds/white` (`sysfs_leds`)；[vendor_init.te](../trees/device/xiaomi/sdm845-common/sepolicy/vendor/vendor_init.te) 放行 `vendor_cnd_prop`；[xiaomiparts_app.te](../trees/device/xiaomi/sdm845-common/sepolicy/private/xiaomiparts_app.te) 添加 `coredomain` 通过 `treble_labeling_tests`。
    - [BoardConfigCommon.mk](../trees/device/xiaomi/sdm845-common/BoardConfigCommon.mk) 增加 `BOARD_ROOT_EXTRA_FOLDERS += metadata` 并配合 [init.qcom.rc](../trees/device/xiaomi/sdm845-common/init/init.qcom.rc) 在 `on early-init` 挂载 `tmpfs` 到 `/metadata`，供 `aconfigd-system` 与 `init` 创建临时元数据目录；将 `soc:fingerprint_fpc` / `goodix` sysfs 节点 `chown`/`chmod` 提前至 `on post-fs`；将非 vendor 的 `ro.audio.soundtrigger*` 迁至 [system.prop](../trees/device/xiaomi/sdm845-common/system.prop)。
  - **FBE `v2` 与 Casefold 存储兼容**（[fstab.qcom](../trees/device/xiaomi/polaris/init/fstab.qcom)）：通用设备树继承 `emulated_storage.mk` 后启用 `external_storage.casefold.enabled=1`，使 `/data/media` 带有 `casefold` 属性；而 `4.19.325` 内核的 `fscrypt_supported_v1_policy()` 明确禁止对 casefold 目录使用 `fscrypt v1`，导致原 `fileencryption=ice` 在创建 `/data/media/obb.new` 时返回 `-EINVAL` 触发 `init_user0_failed`。将 `userdata` 的加密选项切换为 `fileencryption=aes-256-xts:aes-256-cts:v2`，支持 `fscrypt v2` 与 casefold SipHash dirhash。
  - **Power HAL `libperfmgr.so` 命名空间安装修复**（[sdm845.mk](../trees/device/xiaomi/sdm845-common/sdm845.mk)）：在 `PRODUCT_SOONG_NAMESPACES` 中补充 `hardware/google/pixel/power-libperfmgr`（原仅包含 `hardware/google/pixel`），解决 `android.hardware.power-service.lineage-libperfmgr` 编译时可链接 `libperfmgr.so` 但镜像未打包安装 `/vendor/lib64/libperfmgr.so`、导致开机阶段 `PowerHalLoader` / `SurfaceFlinger` / `system_server` 在 `waitForService(IPower/default)` 死锁重启的问题。
  - **Doze 资源与树同步**：补充 `doze_settings_help_{title,text}` 中英双语字符串；[scripts/sync-trees.sh](../scripts/sync-trees.sh) 用 `cmp -s` 保护 `hardware/qcom-caf/sdm845/Android.bp` 时间戳。
- **Linux `4.19.325` 内核工具链与 UAPI 兼容**（`polaris-pixelos/kernel_xiaomi_sdm845@seventeen`）：
  - `Makefile` 与 `init/Kconfig`：在仅传递 `LLVM=1 LLVM_IAS=1`（无 `CROSS_COMPILE`）时正确生成 Clang `--target` 三元组并导出 `CONFIG_AS_IS_LLVM`；`polaris_defconfig` 启用 `CONFIG_RD_LZ4=y`、`CONFIG_HIDRAW=y`、`CONFIG_SCHED_DEBUG=y`。
  - UAPI 头文件：`include/uapi/linux/sched/types.h` 将 `struct sched_param` 收敛于 `#ifdef __KERNEL__`；`include/uapi/media/msm_vidc.h` 去重改用 `<linux/v4l2-controls.h>` 与 `<media/msm_media_info.h>`。
- **EROFS 只读分区压缩**（[BoardConfigCommon.mk](../trees/device/xiaomi/sdm845-common/BoardConfigCommon.mk)、[fstab.qcom](../trees/device/xiaomi/polaris/init/fstab.qcom)）：为在 `polaris` 约 `4.81 GiB`（`5,163,188,224` 字节）Super 动态分区内完整容纳 PixelOS GMS，启用 `erofs` + `lz4hc`（`pcluster=262144`），并将 `fstab.qcom` 优先挂载条目设为 `erofs`（保留 `ext4` 回退）。

---

## 2. 当前已集成的所有主动增强清单（超出原生 PixelOS 的部分）

### 2.1 设备增强 App：`XiaomiParts`（[trees/device/xiaomi/sdm845-common/parts/](../trees/device/xiaomi/sdm845-common/parts/)）
所有设备侧交互功能均收口于特权系统应用 `XiaomiParts`（`package="org.lineageos.settings"`，不依赖 `lineage-sdk`）：

| 模块 | 目录 / 核心文件 | 实现功能 | 底层接口 / 依赖 |
| :--- | :--- | :--- | :--- |
| **充电控制与旁路供电** | `parts/.../charging/`（含 `BypassChargingTileService`、`ChargingControlFragment`、`ChargingControlService`） | 充电上限控制（停充/复充）、旁路供电开关及状态栏快捷磁贴 | `vendor.lineage.health-service.default` (`IChargingControl/default`) -> `/sys/class/power_supply/battery/charging_enabled` |
| **按应用性能/温控调度** | `parts/.../thermal/`（`ThermalService`、`ThermalSettingsFragment`） | 按应用包名自动切换 `Default / Benchmark / Browser / Camera / Dialer / Gaming / Streaming` | `/sys/class/thermal/thermal_message/sconfig` |
| **高通 SDM 屏幕色彩调节** | `parts/.../display/`（`DisplayColorFragment`、`DisplayColorUtils`） | 色彩模式切换（如 Standard/sRGB）、HSIC（色调/饱和度/明度/对比度）调节与开机恢复 | `vendor.lineage.livedisplay-service.sdm`（`IDisplayModes` / `IPictureAdjustment`，未用 KCAL） |
| **Ambient Display / 息屏手势** | `parts/.../doze/`（`PickupSensor`、`ProximitySensor`） | 抬手亮屏、挥手感知、口袋状态联动（继承自通用设备树） | 系统传感与 Doze `com.android.systemui.doze.pulse` |
| **米音音效增强（Dirac）** | `parts/.../dirac/`（`DiracActivity`、`DiracSound`） | 耳机场景音效开关与预设均衡（继承自通用设备树） | `DiracSound` AudioEffect |

### 2.2 相机精简与 GCam AUX 策略
- **移除默认内置相机**：在 [parts/Android.bp](../trees/device/xiaomi/sdm845-common/parts/Android.bp) 对 `XiaomiParts` 配置 `overrides: ["Camera2", "Aperture"]`，不编入 AOSP `Camera2` 与 LineageOS `Aperture`，同时移除无用的 `Aperture` overlay；底层相机 HAL 完整保留。
- **放行 GCam 副摄（2x 长焦）**：在 [trees/device/xiaomi/sdm845-common/vendor.prop](../trees/device/xiaomi/sdm845-common/vendor.prop) 设置 `vendor.camera.aux.packagelist=org.codeaurora.snapcam,com.google.android.GoogleCamera,com.google.android.GoogleCameraEng`。

### 2.3 Linux `4.19.325` 内核与性能调优（`polaris-pixelos/kernel_xiaomi_sdm845@seventeen`）
当前内核相对原生 SDM845 Linux `4.19` 的核心增强（详见 [kernel-polaris.md](kernel-polaris.md)）：
1. **现代 Android 运行时特性移植**：
   - eBPF：`BPF_MAP_TYPE_SK_STORAGE`、`BPF_MAP_TYPE_RINGBUF`、`BPF_F_MMAPABLE`、`BPF_PROG_BIND_MAP`、`BPF_PROG_TYPE_CGROUP_SOCKOPT`、`BPF_CGROUP_INET_SOCK_RELEASE`、`PTR_TO_MEM` verifier、eBPF 原子指令与 ARM64 JIT。
   - 系统调用：`process_mrelease()` (`448`)、`faccessat2()` (`439`)、`close_range()` (`436`)。
   - 构建与文件系统：`fs/unicode` 修复、`Clang 21` / `BoringSSL` / `qcacld` 编译适配、`CONFIG_EROFS_FS_PCPU_KTHREAD=y`、`CONFIG_KALLSYMS_ALL=y`。
2. **关键硬件修复**：
   - `drivers/mailbox/msm_qmp.c`（`c91cc70e3`）：放行 `-ENOENT` 回退 `qmp_parse_ipc()`，修复 SLPI 传感器离线。
   - `drivers/power/supply/qcom/qpnp-smb2.c`（`e832b1708`）：暴露可写 `POWER_SUPPLY_PROP_CHARGING_ENABLED` 并启用 `CONFIG_QPNP_QNOVO5=y`，实现不切断 VBUS 的真旁路/停充控制。
3. **调度、网络与内存优化**：
   - 网络：启用 `CONFIG_TCP_CONG_BBR=y`、`CONFIG_NET_SCH_FQ=y`（`CONFIG_DEFAULT_NET_SCH="fq"`）及 TCP Fast Open 客户端+服务端。
   - I/O 与 CPU 调度：`CONFIG_DEFAULT_DEADLINE=y` 且移除 `CONFIG_IOSCHED_CFQ`；`schedutil` `up_rate_limit_us` 默认 `500us`。
   - 内存：`CONFIG_LRU_GEN=y` / `CONFIG_LRU_GEN_ENABLED=y`（Google MGLRU）与 `CONFIG_CRYPTO_LZ4=y` / `CONFIG_CRYPTO_ZSTD=y`。
4. **独立内核 CI 的可选 Root 支持**（[.github/workflows/build-kernel.yml](../.github/workflows/build-kernel.yml)）：
   - 整包本地编译直接使用干净的 `kernel/xiaomi/sdm845`；独立内核 CI 支持按需注入 `bakasu` / `sukisu` / `ksu_next` / `ksu` / `none`，打包 `AnyKernel3` 卡刷包与 Fastboot `boot.img`。

---

## 3. 增量变更台账（Changelog）

> 每次修改差异项时按时间倒序追加在表头下方：

| 日期 | 层级 | 改动摘要 | 涉及仓库 / 关键文件 / 提交 | 验证状态 |
| :--- | :--- | :--- | :--- | :--- |
| 2026-12-06 | 实机 Bring-up Power HAL 修复 | 定位第 3 次启动（格式化 `/data` 后）卡在 `system_de/0` 之前并无限重启的根因：全包 ELF `DT_NEEDED` 扫描发现唯一缺失库 `/vendor/lib64/libperfmgr.so`；在 `sdm845.mk` `PRODUCT_SOONG_NAMESPACES` 补充 `hardware/google/pixel/power-libperfmgr`（本地临时在 `custom_polaris.mk` 启用 `WITH_ADB_INSECURE := true` 用于实机开机抓 `logcat`，未推入远端） | `polaris-pixelos/builder`（[sdm845.mk](../trees/device/xiaomi/sdm845-common/sdm845.mk)） | `readelf` 全包扫描缺失动态库降为 `0`、`VENDOR/lib64/libperfmgr.so` (`392K`) 确认入包、`apply-patches.sh --check` 与 `check_vintf` 全通过；`./scripts/build.sh` 成功产出 `PixelOS_polaris-17.0-20261206-0243.zip`（SHA256 `0db781e1...`，待实机刷入验证） |
| 2026-12-06 | 实机 Bring-up FBE v2 修复 | 定位第 2 次开机 `init_user0_failed` 根因：`/data/media` 启用 `emulated_storage.mk` casefold 后被内核 `4.19` `fscrypt_supported_v1_policy()` 拒绝 `fileencryption=ice` (`v1`)；将 `userdata` 改为 `fileencryption=aes-256-xts:aes-256-cts:v2` 并确认 `vendor`、`ramdisk` 与 `recovery` `fstab` 同步打包 | `polaris-pixelos/builder`（[fstab.qcom](../trees/device/xiaomi/polaris/init/fstab.qcom)） | `./scripts/sync-trees.sh`、`./scripts/apply-patches.sh --check` 与 `check_vintf` 全通过；`./scripts/build.sh` 成功产出 `PixelOS_polaris-17.0-20261206-0139.zip`（SHA256 `d925da30...`，待清空旧 `/data` 并重刷开机验证） |
| 2026-12-06 | 实机 Bring-up 启动修复 | 根据真机 `/sys/fs/pstore/` 排查：新增 `system/vold` 补丁修复无 `/metadata` 设备开机 `enablefilecrypto_failed` (`SIGSEGV`)；补齐 `metadata` 挂载点与 `early-init` `tmpfs` 供 `aconfigd`；修正 `qcom,pwms@d000/leds/white` `sysfs_leds` 标签；放行 `vendor_init` 设置 `vendor_cnd_prop` 并将 `ro.audio.soundtrigger*` 迁入 `system.prop`；提前指纹 sysfs 节点赋权至 `on post-fs` | `polaris-pixelos/builder`（[patches/system/vold/](../patches/system/vold/)、[BoardConfigCommon.mk](../trees/device/xiaomi/sdm845-common/BoardConfigCommon.mk)、[init.qcom.rc](../trees/device/xiaomi/sdm845-common/init/init.qcom.rc)、[genfs_contexts](../trees/device/xiaomi/sdm845-common/sepolicy/vendor/genfs_contexts)、[vendor_init.te](../trees/device/xiaomi/sdm845-common/sepolicy/vendor/vendor_init.te)、[system.prop](../trees/device/xiaomi/sdm845-common/system.prop)） | `apply-patches.sh --check` 与 `sepolicy` / `check_vintf` 全通过；`./scripts/build.sh` 成功产出 `PixelOS_polaris-17.0-20261206-0052.zip`（SHA256 `865cfb85...`，待实机重刷开机验证） |
| 2026-12-06 | Android 17 Bring-up 全量编通 | 修复 Soong 内存透传、SELinux `vendor_*` / `coredomain` 迁移、ION ABI v2 与头文件序、4.19 `LLVM_IAS` / UAPI 去重、WFD `libaudiobase` shim 封装及 prebuilt ELF 依赖、关闭非 GKI 4.19 内核 VINTF 强检与 `PRODUCT_ENABLE_UFFD_GC`、补全 Doze 帮助文案 | `polaris-pixelos/builder`（[scripts/](../scripts/)、[patches/](../patches/)、[trees/device/xiaomi/sdm845-common/](../trees/device/xiaomi/sdm845-common/)）、`kernel/xiaomi/sdm845` (`fed20a21d`, `be2a2a9c1`)、`hardware/qcom-caf/sdm845/display` (`110b6e8`)、`hardware/qcom-caf/sdm845/media` (`b6ca67c`)、`vendor/xiaomi/sdm845-common` (`87cda49`)、`build/soong` (`500e497`)、`hardware/lineage/compat` (`4d6801e`) | `apply-patches.sh --check`、SELinux / `check_vintf` / 分区容量校验全通过；`./scripts/build.sh` 成功产出 `PixelOS_polaris-17.0-20261205-1704.zip`（`testkey`，待个人密钥与实机刷机验证） |
| 2026-12-05 | 组织与构建编排 | 迁移整合为 `polaris-pixelos/builder` 与 6 个组织源码仓；脚本支持自动识别 `~/polaris-pixelos/`；锁定 `QCOM_SOONG_NAMESPACE := hardware/qcom-caf/sdm845` | `polaris-pixelos/builder` (`cc4b97f`, `1c6f52a`)、[manifests/polaris-17.xml](../manifests/polaris-17.xml)、[BoardConfigCommon.mk](../trees/device/xiaomi/sdm845-common/BoardConfigCommon.mk) | Kernel CI Run `47476068786` 通过；`repo sync` 与 `breakfast polaris userdebug` 通过 |
| 2026-12-04 | 相机与属性 | 排除 `Camera2` 与 `Aperture` 内置；保留底层相机 HAL 并在 `vendor.prop` 放行 3 个 GCam 包名以使用 AUX 副摄 | `polaris-pixelos/builder` (`281be9b`)、[parts/Android.bp](../trees/device/xiaomi/sdm845-common/parts/Android.bp)、[vendor.prop](../trees/device/xiaomi/sdm845-common/vendor.prop) | 待整包实机开机验证 |
| 2026-12-04 | `XiaomiParts` 增强 | 新增不依赖 `lineage-sdk` 的充电限制/旁路供电（含 QS 磁贴）与高通 SDM DisplayColor（模式 + HSIC）模块，补充 `xiaomiparts_app` sepolicy | `polaris-pixelos/builder` (`748f4fe`, `c519867`)、[parts/](../trees/device/xiaomi/sdm845-common/parts/)、[sepolicy/private/xiaomiparts_app.te](../trees/device/xiaomi/sdm845-common/sepolicy/private/xiaomiparts_app.te) | 待整包编译与实机验证 |
| 2026-12-04 | 系统补丁与设备树基底 | 适配 `system/sepolicy` ION 回退及 `vold` 豁免补丁（rebase 至 PixelOS `seventeen`）；启用 EROFS + `lz4hc`、FCM `target-level="7"`、Face Unlock 与 `ro.bpf.kver_override=5.10.239` | `polaris-pixelos/builder` (`5974086`, `9e2432f`, `236116d`)、[patches/](../patches/)、[fstab.qcom](../trees/device/xiaomi/polaris/init/fstab.qcom) | `apply-patches.sh --check` 与 `breakfast polaris userdebug` 通过 |
