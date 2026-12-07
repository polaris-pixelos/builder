# PixelOS `seventeen` (`polaris`) 后续精简减负与现代化优化规划

> **制定背景**：当前已打通小米 MIX 2S（`polaris`，`6 GB RAM` / `4.81 GiB` Super 分区）在 Linux `4.19.325` + Android 17 上的显示、音频、BPF、`XiaomiParts`、`CPUFreq (osm-sdm845)`、ZRAM（`2.73 GiB`，实测 `3.55x` 压缩比）与部分 `devfreq` 调频基线。
> 结合 `9d4b969` 实机（`CP2A.260605.016` / `4.19.325-BakaSU-polaris+`，`Enforcing`）体检发现：**EROFS (`lz4hc`) 压缩后只读分区合计仅占 `2.81 GiB / 4.81 GiB` Super**（`/` `591M`、`/system_ext` `261M`、`/product` `1.6G`、`/vendor` `362M`，余量近 `2 GiB`），真正的瓶颈是 **6 GB RAM 的永驻/绑定内存占用与未闭环的核心 HAL 故障**。本规划按“先核心可用性与 SELinux 闭环 → 再无风险永驻瘦身 → 再可逆 GMS/HAL 精简 → 最后发版收敛”执行。

---

## 一、实机基准体检（`9d4b969` 真机 `dumpsys meminfo` / `oom`）

`Free RAM` 评估必须以 **PSS + Swap PSS + OOM 状态（能否被 LMKD 回收）** 为准，而非单独看 RSS：

| 进程 | OOM 状态 | 实测 PSS | 实测 Swap PSS | 实测 RSS | 评估结论 |
| :--- | :--- | :---: | :---: | :---: | :--- |
| **`org.lineageos.settings` (`XiaomiParts`)** | **`PERS`（永驻不可杀）** | **64.6–74.2 MB** | 6.4 MB | 184 MB | **最大意外消耗**：`android:persistent="true"` 导致打开设置后 `Native Heap (40.7 MB)` + `Graphics (4.7 MB)` 永不释放 |
| `com.google.android.as` (AiAi) | `fg`（被 Settings 绑定） | **104.4 MB** | 18.8 MB | 207 MB | **头号 GMS 真实内存大户** |
| `com.google.android.apps.wellbeing` | `fg`（被 Settings 绑定） | **54.9 MB** | 1.9 MB | 187 MB | 次号 GMS 绑定大户，不用可裁 |
| `com.google.android.tts` | `cch-empty`（可回收） | **76.5 MB** | 22.6 MB | 145 MB | 唤醒后占用高且吃 Swap，不用可裁 |
| `com.google.android.apps.wallpaper` + `aiwallpapers` + `emojiwallpaper` | `cch-empty` | **155 + 31 + 18 MB** | 11.7 MB | 499 MB | 重型壁纸全家桶共占 `/product` 约 `201 MB` |
| `com.google.android.apps.safetyhub` | `cch-empty` | 25.6 MB | 0.1 MB | 113 MB | 中等，按需裁剪 |
| `com.google.android.gms:car` | `cch-empty` | **16.8 MB** | 0.1 MB | 132 MB | 实际独占 PSS 很小（多为 GmsCore 共享页） |
| `org.protonaosp.columbus` | **`PERS`（永驻）** | 9.4 MB | 2.5 MB | 88 MB | 背面轻敲，不用可裁 |
| `com.android.touch.gestures` | **`PERS`（永驻）** | 6.9 MB | 1.9 MB | 82 MB | 仅注册 `BootReceiver`，自身很轻 |
| `com.tencent.soter.soterserver` | **`PERS`（永驻）** | 4.3 MB | 1.4 MB | 77 MB | 叠加 native `soter`/`tui`/`ese` 共 4 个无效永驻进程 |
| `com.android.se` / `org.ifaa.aidl.manager` | **`PERS`（永驻）** | ~5–10 MB/个 | — | ~80 MB/个 | 原规划遗漏的 2 个无实际用途永驻安全进程 |

---

## 二、Phase 0：核心可用性与 SELinux / 网络基线闭环（最高优先级）

### 0.1 蓝牙 `3200000 bps` 初始化崩溃修复（内核仓根因已定位）
- **实机现象**：开机后 `Bluetooth crashed 5 times`（`ReadNewHciEvent: Got an invalid proto byte: 248` / `HciHalImpl: waitForInitialization: Can't start HAL`），蓝牙彻底 `OFF`。
- **源码根因**（`polaris-pixelos/kernel_xiaomi_sdm845@seventeen`）：
  1. `polaris_defconfig` 未启用 `CONFIG_SERIAL_MSM_GENI_HALF_SAMPLING`（SDM845 非 QUP > 2.5.0，正确），`drivers/tty/serial/msm_geni_serial.c` 使用 `UART_OVERSAMPLING = 32`，切换 `3200000 bps` 时请求 `desired_rate = 102,400,000 Hz`；
  2. `drivers/clk/qcom/gcc-sdm845.c` 频率表 `ftbl_gcc_qupv3_wrap0_s0_clk_src` 已包含 `102400000` 与 `128000000`，但 `gcc_qupv3_wrap0_s6_clk_src_init`（对应蓝牙 `898000.qcom,qup_uart`）仅配置了 `VDD_CX_FMAX_MAP3(MIN, 19200000, LOWER, 75000000, LOW, 100000000)`，最高频率被锁死在 `100 MHz`；
  3. `drivers/clk/clk.c` `clk_find_vdd_level()` 因 `102400000 > 100000000` 返回 `-EINVAL`，而 `msm_geni_serial.c` 未检查 `clk_set_rate()` 返回值，导致主控 UART 未升频而 WCN3990 已切 3.2 Mbps，首字节错位读成 `0xF8`（`248`）。
- **修复方案**（内核仓）：将 `gcc_qupv3_wrap0_s6_clk_src_init` 的 `VDD_CX_FMAX_MAP3` 升级为 `VDD_CX_FMAX_MAP4(MIN, 19200000, LOWER, 75000000, LOW, 100000000, NOMINAL, 128000000)`。**切勿开启 `CONFIG_SERIAL_MSM_GENI_HALF_SAMPLING`。**

### 0.2 指纹 `fpc1020` 无法初始化修复
- **实机现象**：硬件已绑定 `fpc1020`（`/sys/devices/platform/soc/soc:fingerprint_fpc/driver -> fpc1020`），但运行时 `persist.vendor.sys.fp.vendor=none`、`HAL deaths = 1`、`Session::Session` 因 `mDevice == nullptr` 触发 `SIGSEGV`。
- **根因**：[genfs_contexts](../trees/device/xiaomi/sdm845-common/sepolicy/vendor/genfs_contexts) 仅标注了 4 个 `soc:fingerprint_fpc/*` 节点，实机导出的 `clk_enable`、`hw_reset`、`irq_enable`、`pinctl_set`、`regulator_enable`、`screen_status`、`vreg_op_cnt` 仍为 `u:object_r:sysfs:s0`，导致 `fingerprint.fpc.sdm845.so` 访问被拒。
- **修复方案**（本仓库）：
  - [genfs_contexts](../trees/device/xiaomi/sdm845-common/sepolicy/vendor/genfs_contexts) 改为整目录标注 `/devices/platform/soc/soc:fingerprint_fpc` 为 `sysfs_fingerprint`；
  - [hal_fingerprint_default.te](../trees/device/xiaomi/sdm845-common/sepolicy/vendor/hal_fingerprint_default.te) 补充 `allow hal_fingerprint_default sysfs_fingerprint:dir r_dir_perms;`；
  - [init.qcom.rc](../trees/device/xiaomi/sdm845-common/init/init.qcom.rc) `on post-fs` 补齐 `clk_enable` 与 `pinctl_set` 的 `chown`/`chmod`；
  - **避坑说明**：不要添加 `binder_call(system_app, hal_fingerprint_default)`，该规则违反 AOSP SELinux `neverallow`。

### 0.3 SELinux `system_suspend` AVC 刷屏与 BBR `fq` 队列修复
- **`system_suspend` `sysfs_wakeup` 漏标**：实机抓取到 4 个未标 `sysfs_wakeup` 的 wakeup 节点（`188101c.qcom,spss/wakeup`、`a88000.i2c/.../0-0061/wakeup`、`a98000.i2c/.../synaptics_force.0/wakeup`、`pm8005@4:qcom,power-on@800/wakeup`），统一在 [genfs_contexts](../trees/device/xiaomi/sdm845-common/sepolicy/vendor/genfs_contexts) 补齐 `sysfs_wakeup`。
- **`default_qdisc = pfifo_fast` 导致 BBR 失去 FQ 调步**：真机 `/proc/config.gz` 显示 `# CONFIG_NET_SCH_DEFAULT is not set`，导致 `polaris_defconfig` 尾部的 `CONFIG_DEFAULT_FQ=y` 被 Kconfig 忽略。
  - **修复**：在 [init.qcom.rc](../trees/device/xiaomi/sdm845-common/init/init.qcom.rc) `on post-fs-data` 写入 `write /proc/sys/net/core/default_qdisc fq` 立即兜底，同时在内核仓 `polaris_defconfig` 补充 `CONFIG_NET_SCH_DEFAULT=y`。

### 0.4 已定位并修复 / 待回归的硬件内核问题
- **`arm-memlat-mon` 启动 `-13` (`-EACCES`)（已在内核仓 `58aa1e510` 修复并推送）**：在 `kernel/events/core.c` `find_get_context()` 对 `is_kernel_event(event)` 跳过 `perf_allow_cpu()` 的 SELinux 检查，避免 `vendor_init` 触发的内核态 `mem_latency` 事件被拒；待内核 CI 编译刷机验证。
- **超声波距离传感器 DSP 写入**：实机 `dumpsys sensorservice` 已确认 `Elliptic Proximity` 为 `result=OK` 正常工作；开机早期报出的零星 `afe_callback: cmd = 0x100ef returned error = 0x3` 为音频 DSP 初始化时序提示。
- **NFC 开机早期 `phNxpNciHal_write_unlocked` SIGABRT**（重启后 `dumpsys nfc` 显示 `mState=on`，后续观察冷启时序）与 `HealthLoop: wakealarm_event: read wakealarm fd failed`。

---

## 三、Phase 1：低风险高收益减负与设置原生整合（Phase 1A / 1B 已落地，待整包编译验证）

### 1.1 `XiaomiParts` 解除全局永驻与去重（已落地）
- 移除全局 `android:persistent="true"`，改造 `ThermalService` 仅存在自定义配置时运行并在关闭后自动 `unregisterTaskStackListener()` + `stopSelf()`；
- 删除 `XiaomiParts` 内与原生重复的 `ChargingControlActivity` / `ChargingControlFragment` / `ChargingControlService`，消除开机覆写原生充电状态的冲突；保留纯 HAL 调用的 `BypassChargingTileService` 快捷磁贴，并将「旁路供电」开关直接集成至 PixelOS 原生 `ChargingControlSettings`（[0001-ChargingControl-add-bypass-charging-toggle.patch](../patches/packages/apps/Settings/0001-ChargingControl-add-bypass-charging-toggle.patch)）。

### 1.2 无用 HAL / 废资产清理与指纹支付按需化（已落地）
- **WFD（Miracast 无线投屏）**（已彻底移除）：跨 `builder` 与 `vendor_xiaomi_sdm845-common` 清理 `WfdService`、`wfdhdcphalservice`、`wifidisplayhalservice`、`libOmxVideoDSMode`、`libwfd*`、`libmmosal*`、`libmmparser_lite`、`libmmrtp*`、`libFileMux_proprietary`，以及已无用处的 `libwfdservice_shim` 补丁。
- **TUI 与 eSE（保留 `SIM1` 给 `qcrild`）**（已彻底移除）：清理 `tui_comm@1.0-service-qti`、`libsecureui*`、`libSecureUILib`、`esepowermanager@1.0-service`、`vendor.qti.secure_element@1.0-service` 及 `polaris/manifest.xml` 中的 `eSE1`（保留 `SIM1` 确保多卡/运营商 STK 通道不受影响）。
- **国内指纹支付按需开关（默认关闭 = 0 进程 / 0 MB）**（已落地）：在「设置 → 安全与隐私」提供 **指纹支付** 页（`微信指纹支付 (Soter)` / `支付宝指纹支付 (IFAA)` 双开关），通过 `persist.sys.xiaomi.pay.*` 属性触发 `.rc` 服务 `disabled` 启停并联动 `PackageManager` 启用/禁用 `SoterService` 与 `IFAAService`，默认全关、开启后无需重启即刻生效。
- **大体积与遗留资产清理**（已落地）：
  - 删除 `udfps/`、`pocketmode/`、`overlay-lineage/`、9 项死 SELinux 策略、`libqti-perfd-client` 与废旧 `vendor.prop`/`init.qcom.rc` 条目；
  - 跨仓清理 **SCVE（33.83 MB）**（保留全部 `libfastcv*`）及 **18 项 MIUI 相机字体/人脸美学废资产（7.51 MB）**（保留 `camxoverridesettings.txt`、`hdr_ui9_params.config`、`beauty_ui9_intelligent_params.config`、`eyelineblush.cng`）；
  - **暂缓项**：是否在自定义 Recovery 场景下关闭 `/vendor/etc/recovery.img`（当前 Super 余量近 `2 GiB`）；精简内核 DTB（避免 `beryllium-*.dtb` 打入 `Image.gz-dtb`）。

---

## 四、设置页原生架构与 Phase 2–4 演进路线

遵循 PixelOS 极简原生路线（统一使用 `CollapsingToolbarBaseActivity` + `Theme.SubSettingsBase`，**拒绝零散堆砌一级设置入口**）：

| 系统设置位置 | 对接方式 | 内容与状态 |
| :--- | :--- | :--- |
| **安全与隐私 → 指纹支付** | `IA_SETTINGS` (`category.ia.security`) | **已落地**：微信 Soter / 支付宝 IFAA 双开关（默认关闭，0 常驻占用） |
| **安全与隐私 → 设备伪装（原生 Spoofing）** | PixelOS 原生内置 (`custom_strings.xml`) | **已内置 + 已补全中文**：实测 PixelOS `seventeen` 已完整内置 **Play Integrity Fix**（`sys.pif.overrides=1`）与 **TrickyStore**（密钥认证 Keybox、目标应用与安全补丁覆盖）。动态可吊销的日常 Keybox 更新也可配合 KernelSU/BakaSU 模块热更新或直接导入 |
| **电池 → 充电控制** | PixelOS 原生 + [Settings 旁路补丁](../patches/packages/apps/Settings/0001-ChargingControl-add-bypass-charging-toggle.patch) | **已落地**：原生限电/定时 + 同页「旁路供电」互斥开关 + 状态栏快捷磁贴 |
| **显示 → 色彩调节 / LiveDisplay** | `IA_SETTINGS` + PixelOS 原生 | **已补全中文**：[0002 补丁](../patches/packages/apps/Settings/0002-Settings-add-Simplified-Chinese-translations-for-cus.patch) 已翻译全部 LiveDisplay 与自定义设置条目 |
| **系统 → 设备性能与优化**（**Phase 2 规划**） | `IA_SETTINGS` (`category.ia.system`)，**合并现有 `ThermalActivity`（「温控与性能配置」）** | 将现有「温控与性能配置」升级整合为统一入口，包含 4 个分组：<br>1. 分应用温控配置文件（已有）<br>2. **RAM Plus（内存扩展）**：`zramsize` 档位（关闭 / 2G / 3G / 4G）及 `lz4`/`zstd` 算法切换（6 GB 老 UFS 2.1 不启用伤盘普通 swapfile）<br>3. **内核预设**：省电 / 均衡 / 性能（调度/I-O 预设，不暴露大量琐碎 sysfs 滑块）<br>4. **后台管理**：调用原生 `AppOps` / 电池受限状态与 Cached Apps Freezer |
| **声音与振动 → Dolby Atmos**（**Phase 3 规划**） | `IA_SETTINGS` (`category.ia.sound`) 替换 Dirac | 替换为精简无桌面图标、无独立冗余 App 的 Dolby Atmos 设置接入，移除冲突的全局 Dirac 效果 |
| **状态栏 / 界面 → 动态栏（Dynamic Bar）**（**Phase 4 延后**） | `SystemUI` + `Settings` 专项评估 | 等 Phase 1–3 与整包精简完全稳定后再单开分支评估（可参考 AxionOS 源码，控制与 PixelOS 季度更新的合并冲突范围） |

---

## 五、Phase 2：可逆高收益裁剪（需实机回归验证）

### 2.1 Pixel / GMS 重型与低频组件裁剪（使用 Soong `overrides`）
- **工程约束**：由于 `inherit-product` 延迟展开，`PRODUCT_PACKAGES` 排除不一定能可靠剔除 `vendor/custom/config/common_full_phone.mk` 嵌套包；**统一采用 Soong `overrides` 机制**（参考 [parts/Android.bp](../trees/device/xiaomi/sdm845-common/parts/Android.bp) 的 `PolarisDebloatOverrides` 空模块），完全不修改 `vendor/custom` 源码。
- **分梯队裁剪优先级（按实机 PSS + 磁盘收益）**：
  - **第一梯队**：`DevicePersonalizationAiAiPrebuiltPixel2025`（61M / **`104.4 MB` PSS**，连带 `DeviceIntelligenceNetworkPrebuiltAstrea` 20M）、重型壁纸（`PixelWallpapers2025` 82M、`PixelLiveWallpaperPrebuilt` 58M、`MagicPortraitWallpapers` 44M、`WallpaperAIPrebuilt` 10M、`WallpaperEmojiPrebuilt-foldable-wallpaper` 7M）、`GoogleTTS`（43M / **`76.5 MB` PSS**）、`WellbeingPrebuilt`（**`54.9 MB` PSS**）。
  - **第二梯队（按个人习惯）**：`SoundAmplifierPrebuilt`、`ScribePrebuilt`、`SafetyHubPrebuilt`、`talkback`、`SwitchAccessPrebuilt`、`HotwordEnrollment*WCD9340`、`AndroidAutoStubPrebuilt`（注：`com.google.android.gms:car` 为 GmsCore 自带子进程，占 `16.8 MB` PSS）。
  - **回归检查**：剔除 `Wellbeing` / `AiAi` 后需实机逐项点开设置菜单，验证无 `Settings` `ContentProvider` 缺失导致的崩溃。

### 2.2 高通 DPM / CNE 策略服务（先关后删）
- 真机存在 `.dataservices` 与 `.qtidataservices` 两个 `PERS` 进程以及 `cnd`、`dpmd`、`dpmQmiMgr`。
- **行动**：先在 [vendor.prop](../trees/device/xiaomi/sdm845-common/vendor.prop) 将 `persist.vendor.cne.feature=0`、`persist.vendor.dpmhalservice.enable=0` 停用并回归测试 VoLTE、Wi-Fi/数据切换、热点与待机功耗；确认完全稳定后再从 `proprietary-files.txt` 与 [manifest.xml](../trees/device/xiaomi/sdm845-common/manifest.xml) 彻底剥离。

---

## 六、Phase 3–4：架构取舍与发版收敛

- **保持原生 `NavigationBar`**：6 GB / `1080x2160` 直板机保留 [0002-SystemUI-keep-native-NavigationBar-on-handheld-phone.patch](../patches/frameworks/base/0002-SystemUI-keep-native-NavigationBar-on-handheld-phone.patch)，不引入 `enable_taskbar_on_phones` 额外内存开销与布局适配风险。
- **ZRAM 与 Cgroups 务实策略**：
  - 保留 `fstab.qcom` `swapon_all` + `zramsize=50%`（实测 `3.55x` 压缩且天然无 writeback 磨损 UFS 2.1），暂不强迁 `mmd`；后续仅评估 `lz4` 与内核已编入的 `zstd` 实机延迟/压缩比差异。
  - 真机已是 cgroup v1 (`cpuset`/`cpu`/`schedtune`/`blkio`) + v2 (`memory`/`cpuacct`/`freezer`) 混合挂载，不盲目切往依赖 `uclamp` 的新版 `task_profiles.json`。
- **放弃高危 ART UFFD GC 回移植**：在 Linux `4.19` 回移植 `MREMAP_DONTUNMAP` + `userfaultfd` 稳定性风险极高，维持 `PRODUCT_ENABLE_UFFD_GC := false`。
- **SELinux 收窄与正式发版**：审查收窄 [0002-exempt-data-between-core-and-vendor-violators.patch](../patches/system/sepolicy/0002-exempt-data-between-core-and-vendor-violators.patch)，并在全量回归后切换个人签名密钥与 `user` 构建。
