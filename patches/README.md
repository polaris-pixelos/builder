# Android 17 QPR2 (`PixelOS seventeen-qpr2` / 17.2) + Linux 4.19 补丁说明

本目录按 AOSP 相对路径组织（共 **19** 枚：17 枚基础兼容/汉化与原生 UI 补丁 + 2 枚可选体验增强补丁），由 [`scripts/apply-patches.sh`](../scripts/apply-patches.sh) 自动幂等合入。

## 基础兼容与本地化补丁（17 枚）

| 目标仓库 | 补丁文件 | 上游来源 | 原因与作用 |
| :--- | :--- | :--- | :--- |
| `system/sepolicy` | `0001-revert-remove-ion-sepolicy.patch` | `xiaomi-msm8998-devs@3e45d3ac33` | 针对 `seventeen-qpr2` 变基（`private/fingerprintd.te`）：恢复 Android 17 上游移除的 `/dev/ion` 与 `ion_device` SELinux 策略，匹配 `TARGET_USES_ION := true`。 |
| `system/sepolicy` | `0002-exempt-data-between-core-and-vendor-violators.patch` | `xiaomi-msm8998-devs@7677fc7bad` | 为旧高通/小米 TZ 指纹等组件豁免 `vold` `neverallow` 校验。 |
| `hardware/xiaomi` | `0001-RemoteButtons-drop-Android.bp-referencing-missing-line.patch` | 本地 (`polaris-pixelos`) | 移除上游新增 ATV 遥控器模块 `packages/RemoteButtons/Android.bp`，避免在无 `device/lineage/atv` 的 PixelOS 17 源码树触发 Soong 命名空间报错。 |
| `hardware/xiaomi` | `0002-IFAAService-drop-android-persistent-for-on-demand-la.patch` | 本地 (`polaris-pixelos`) | 移除 `IFAAService` 不必要的 `android:persistent="true"`，使其改为支付宝按需拉起，消除关闭/闲置时的常驻进程占用。 |
| `build/soong` | `0001-ui-forward-SOONG_GOGC-and-SOONG_GOMEMLIMIT-to-soong_.patch` | 本地 (`polaris-pixelos`) | 针对 `seventeen-qpr2` 变基：上游已支持从 `config.Environment()` 透传 `GOMEMLIMIT`，本补丁继续透传 `SOONG_GOGC` / `SOONG_GOMEMLIMIT` 环境变量覆盖，配合 `scripts/build.sh` 控制内存峰值防 OOM。 |
| `system/core` | `0001-libprocessgroup-retry-cgroup2-mount-without-memory_rec.patch` | 本地 (`polaris-pixelos`，revert `599aaf056f`) | 恢复 `libprocessgroup/setup/cgroup_map_write.cpp` 中挂载 `cgroup2` 携带 `memory_recursiveprot`（需 Linux 5.7+）失败后去掉该选项重试的回退逻辑，修复 `4.19.325` 内核在 `seventeen-qpr2` 启动阶段因 `/sys/fs/cgroup` 挂载失败导致 `apexd-bootstrap` 触发 `bootloader,bootstrap-apexd-failed` 重启进 fastboot 的问题。 |
| `system/vold` | `0001-vold-guard-missing-metadata-fstab-entry.patch` | 本地 (`polaris-pixelos`) | 为无 `/metadata` 分区的 Oreo 出厂机型在 `is_metadata_wrapped_key_supported()` 补充空指针保护，防 `SIGSEGV`。 |
| `external/libbpf` | `0001-libbpf-probe-BPF_PROG_LOAD-func_info-support-separat.patch` | 本地 (`polaris-pixelos`) | 分离探测 `BPF_PROG_LOAD` 的 `FEAT_PROG_BTF_INFO`，避免 `4.19.325` 内核在带新 BTF 字段时触发 `-E2BIG`。 |
| `packages/modules/Connectivity` | `0001-bpf-adapt-Connectivity-25Q2-26Q2-loading-for-Linux-4.patch` | 本地 (`polaris-pixelos`) | 针对 `seventeen-qpr2` 变基：将 `NetBpfLoad` 的 `25Q2` / `25Q4` / `26Q3` / `27Q2` 与 `BpfHandler` 门槛统一放宽至 `4.19`，为 `BpfHandler.cpp` 中 `isAtLeast26Q4` 的 `CGROUP_SOCKOPS` attach/query 补充 `isAtLeastKernelVersion(5, 15)` 保护（防止 4.19 无 `prog_netd_sockops_prog` 触发 `netd1shot-fail` 重启），并适配 `bpf_helpers.h` / `netd.c` 中已回移植 `BPF_MAP_TYPE_RINGBUF` 的 `4.19.325` 分支。 |
| `system/media/audio_route` | `0001-libaudioroute-add-Soong-option-for-legacy-struct-ctl.patch` | 本地 (`polaris-pixelos`) | 新增 `libaudioroute:legacy_ctl_values` Soong 开关保留旧版 `struct ctl_values` ABI，兼容预编译 `libaudioroute_ext.so`。 |
| `vendor/qcom/opensource/dataservices` | `0001-librmnetctl-add-Soong-option-for-legacy-UL-agg-7-arg.patch` | 本地 (`polaris-pixelos`) | 新增 `rmnetctl:legacy_ul_agg_abi` Soong 开关保留 `rtrmnet_set_uplink_aggregation_params` 旧版 7 参数 ABI（`features = 0`），兼容预编译 MIUI Q `netmgrd` 并避免启机 `SIGSEGV`。 |
| `frameworks/base` | `0001-SystemUI-style-NetworkTraffic-compact-M3E-for-17.2.patch` | 本地 (`polaris-pixelos`) | 适配 `seventeen-qpr2` 新架构（`NetworkTrafficBindableIcon.kt` + `network_traffic_dimens.xml` + `SystemStatusIcons.kt`）：改用纯 Compose 双行紧凑渲染（`9sp` `tnum` 数值 + `6sp` 单位，宽度 `28sp`），对齐 17.2 `TextIcon.kt` 的 `displayLargeEmphasized` `FontWeight(650)` 与 `LineHeightStyle.Trim.Both`，消除 `AndroidView` 基线与粗细失配。 |
| `packages/apps/Settings` | `0001-ChargingControl-add-bypass-charging-toggle.patch` | 本地 (`polaris-pixelos`) | 适配 `seventeen-qpr2` Pixel 风格 `ChargingControlSettings`，以独立 M3 `UntitledPreferenceCategory` 卡片集成与 `HealthInterface` 互斥的旁路供电开关。 |
| `packages/apps/Settings` | `0002-Settings-add-Simplified-Chinese-translations-for-cus.patch` | 本地 (`polaris-pixelos`) | 同步 `seventeen-qpr2` 全部 358 项可翻译 `custom_strings.xml`（移除已废弃 `icon_manager` 与旧版网速词条，新增 `status_bar_icon_*`、`cert_overlay_*`、`charging_optimization_*` 与新版 `network_traffic_*`）及 `custom_plurals.xml`。 |
| `packages/apps/Settings` | `0003-Settings-polish-M3-card-grouping-for-sound-and-spoofing.patch` | 本地 (`polaris-pixelos`) | 为「声音与振动」底部新增「音效」分类独立承载杜比全景声，并将「伪装」页底部「恢复默认设置」收入无标题独立卡片组。 |
| `frameworks/av` | `0001-CameraService-ignore-INVALID_OPERATION-from-addFroze.patch` | 本地 (`polaris-pixelos`) | 当内核不支持 binder `FREEZE_NOTIFICATION`（Linux `<6.1` 返回 `INVALID_OPERATION/-38`）时，在 `ServiceListener::initialize()` 中清理 `mFrozenCallback` 并按 `NO_ERROR` 放行，修复 `17.2` 启用 `camera_freeze_aware` 后 `BiometricService` 导致 `system_server` 启机循环崩溃。 |
| `frameworks/native` | `0001-SensorService-ignore-INVALID_OPERATION-from-addFroze.patch` | 本地 (`polaris-pixelos`) | 当内核不支持 binder `FREEZE_NOTIFICATION` 返回 `INVALID_OPERATION` 时，在 `SensorService::registerClientListener()` 中继续完成 `linkToDeath()` 注册，并在 `unregisterClientListener()` 静音 `INVALID_OPERATION`，避免传感器客户端监听失败。 |

## 可选体验增强补丁（2 枚，源自 AxionOS）

| 目标仓库 | 补丁文件 | 上游来源 | 原因与作用 |
| :--- | :--- | :--- | :--- |
| `frameworks/base` | `0002-SystemUI-add-EdgeLight-notification-edge-glow.patch` | `AxionAOSP` 移植适配 | 针对 `seventeen-qpr2` 变基（`ids.xml`）：新增息屏通知边缘流光（EdgeLight），支持颜色模式、自定义色、扩散与亮度调节。 |
| `frameworks/base` | `0003-SystemUI-add-Axion-Dynamic-Bar.patch` | `AxionAOSP` 移植并升级 (`v2`) | 针对 `seventeen-qpr2` 变基并完成 v2 重塑：修复 `MediaIslandManager` 残留胶囊并接通 `KeyguardMediaController` 隐藏锁屏原生媒体开关；`AxDynamicBarChipsRefiner` 改为按已接管芯片选择性隐藏（保留其余 17.2 原生芯片）；对接 `Notification.ProgressStyle`（分段进度条 + 追踪图标）与 `Notification.MetricStyle`，新增高德/百度/滴滴/美团/饿了么/京东/航旅纵横/12306/菜鸟实况与验证码一键复制胶囊；展开卡片启用 SurfaceFlinger 原生 `max_shade_window_blur_radius` (34dp) 硬件毛玻璃与高光描边（同步系统模糊开关）；新增 Mi MIX 2S 无挖孔屏专属顶部居中曜黑灵动岛（含双活动分裂岛、音频律动频谱，单/双活动宽度收敛至 `152dp`/`128dp` 并联动 `PhoneStatusBarView` 动态撑开 `cutout_space_view` 防重叠），配合 `XiaomiParts` 设置项切换。 |

## 升级至 `seventeen-qpr2` 时已移除的 3 枚上游合入补丁

1. **`frameworks/base/0001-bootanimation-fit-oversized-animations-uniformly-wit.patch`**：上游 `BootAnimation.cpp` 已内置按等比缩放适配显示边界（`fminf(display.width / animation.width, display.height / animation.height)`）。
2. **`packages/apps/Settings/0003-Settings-move-Spoofing-to-Security-and-Privacy.patch`**：上游已将 `Spoofing` 移出开发者选项，迁至「设置 → 系统」（`com.android.settings.system.spoof.*`，带 `ic_settings_spoofing` 图标），且已移除 `DeveloperOptionAwareMixin` / `DevelopmentSettingsEnabler` 限制。
3. **`packages/apps/Settings/0005-Settings-add-icon-to-wireless-emergency-alerts.patch`**：上游 `emergency_settings.xml` 已为 `app_and_notif_cell_broadcast_settings` 添加 `android:icon="@drawable/ic_warning_tinted_24dp"`。

## 为什么没有沿用 `<4.14` 时代的旧版 `system/bpf` / `system/core` 补丁？

1. **eBPF 无需 `ro.bpf.kver_override`**：`kernel_xiaomi_sdm845@seventeen`（`4.19.325`）已完整回移植 `BPF_MAP_TYPE_SK_STORAGE`、`BPF_MAP_TYPE_RINGBUF`、`BPF_F_MMAPABLE` 及 `PTR_TO_MEM` verifier 支持；配合 `external/libbpf` 与 `Connectivity` 两枚最小补丁即可直接以 `bpf.progs_loaded=1` 原生通过加载。
2. **FBE 加密**：`4.19.325` 已具备 `fs/crypto/keyring.c` 与 `FS_IOC_ADD_ENCRYPTION_KEY`，仅在无 `/metadata` 设备上需要 `system/vold` 的空指针判空修复，搭配 `fstab.qcom` 中的 `fileencryption=...:v2` 即可正常通过用户存储初始化。
3. **`system/core` 仅保留最小回退**：当前唯一合入的 `system/core` 补丁仅精准回退 `599aaf056f` 以恢复 `<5.7` 内核的 `cgroup2` 挂载回退逻辑，不涉及旧版 `ro.bpf.kver_override` 或 FBE hack。
