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

### 0.4 待继续跟进的实机硬件/内核问题
- **`arm-memlat-mon` 启动 `-13` (`-EACCES`)**：`init.qcom.power.rc` 启用 `mem_latency` 时 `perf_event_create_kernel_counter()` 返回 `-13`（需结合内核 `dmesg` 与 `kernel/events/core.c` / `security_perf_event_alloc` / `msm-pmu` 排查）。
- **超声波距离传感器 DSP 写入失败**：内核日志持续报 `afe_callback: cmd = 0x100ef returned error = 0x3` 与 `[ELUS]: (elliptic_data_write) : Failed write to DSP`。
- **NFC 开机早期 `phNxpNciHal_write_unlocked` SIGABRT**（虽重启后 `dumpsys nfc` 显示 `mState=on`，仍需确认冷启时序）与 `HealthLoop: wakealarm_event: read wakealarm fd failed`。

---

## 三、Phase 1：低风险高收益减负（永驻内存回收与死资产清理）

### 1.1 `XiaomiParts` 解除全局永驻（最高内存收益）
- [parts/AndroidManifest.xml](../trees/device/xiaomi/sdm845-common/parts/AndroidManifest.xml) 设置了全局 `android:persistent="true"`，导致打开一次设置 UI 后 `Native Heap (40.7 MB)` + `Graphics (4.7 MB)` 永久驻留。
- **优化方案**：移除全局 `android:persistent="true"`，或将全部 Activity 拆分到独立 `:ui` 进程，仅按需维持轻量级后台 Service，预计回收 **50–60 MB 不可回收的永驻内存**。

### 1.2 无用 HAL / 永驻服务与历史死资产清理
- **WFD（Miracast 无线投屏）**（若日常不用）：移除 `wfdhdcphalservice`、`/system_ext/priv-app/WfdService`、闭源 `libwfd*.so`（及 `extract-files.py` 对应 PATHELF）、[manifest.xml](../trees/device/xiaomi/sdm845-common/manifest.xml) `wfdhdcp`/`wifidisplaysession` 声明，并移除不再需要的 [0001-libwfdservice_shim-adapt-for-Android-17-libaudiobase.patch](../patches/hardware/lineage/compat/0001-libwfdservice_shim-adapt-for-Android-17-libaudiobase.patch)。
- **无效安全/支付永驻链**：
  - 移除 `soter@1.0-service`、`tui_comm@1.0-service-qti`、`esepowermanager@1.0-service`、`vendor.qti.secure_element@1.0-service`；
  - 评估一并停用/移除依赖 eSE 的 `com.android.se`（`PERS`）、解锁后基本不可用的 `IFAAService`（`org.ifaa.aidl.manager`，`PERS`）及 `mlipayd@1.1`。
- **大体积与遗留资产**：
  - 删除 [trees/device/xiaomi/sdm845-common/udfps/](../trees/device/xiaomi/sdm845-common/udfps/)、[pocketmode/](../trees/device/xiaomi/sdm845-common/pocketmode/) 与无用的 `overlay-lineage/`（`lineage-sdk` / AOSP `Dialer`）；
  - 清理 [polaris/proprietary-files.txt](../trees/device/xiaomi/polaris/proprietary-files.txt) 与 [sdm845-common/proprietary-files.txt](../trees/device/xiaomi/sdm845-common/proprietary-files.txt) 中的 `/vendor/etc/scve`（`24 MB`）及非 GCam 依赖的 MIUI 相机专属算法/字体资产（`MIUI_Time.ttf`、`Miui-Light.ttf`、`beauty_ui9_*`、`watermark_font_*` 等）；
  - 评估在用户刷入自定义 Recovery 的场景下关闭 `/vendor/etc/recovery.img`（原始 `64 MB` / EROFS `35 MB`）打包，兼顾防覆盖与释放 `/vendor` `10%` 空间；
  - 精简内核打包避免 `beryllium-*.dtb` 一并打入 `Image.gz-dtb`。
- **废弃配置清理**：
  - 从 [sdm845.mk](../trees/device/xiaomi/sdm845-common/sdm845.mk) 移除 `libqti-perfd-client`，从 [vendor.prop](../trees/device/xiaomi/sdm845-common/vendor.prop) 删除 `ro.vendor.extension_library=libqti-perfd-client.so`、`vendor.audio.feature.fm.enable=true`、`debug.egl.hw=0`、`debug.sf.hw=0`、`ro.vendor.display.cabl=2`；
  - 清理 [init.qcom.rc](../trees/device/xiaomi/sdm845-common/init/init.qcom.rc) 中失效的 `/sys/fs/cgroup/memory/bg`（已在 Phase 0 清理）、上古 `MPU6050`/`apds9930`、`fod_ui`、`/data/vendor/fm` 等死条目；
  - 对比 `TouchGestures` 与 `XiaomiParts` (`doze/`)，确认各自功能后去重或按需保留。

---

## 四、Phase 2：可逆高收益裁剪（需实机回归验证）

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

## 五、Phase 3：架构取舍与发版收敛

- **保持原生 `NavigationBar`**：6 GB / `1080x2160` 直板机保留 [0002-SystemUI-keep-native-NavigationBar-on-handheld-phone.patch](../patches/frameworks/base/0002-SystemUI-keep-native-NavigationBar-on-handheld-phone.patch)，不引入 `enable_taskbar_on_phones` 额外内存开销与布局适配风险。
- **ZRAM 与 Cgroups 务实策略**：
  - 保留 `fstab.qcom` `swapon_all` + `zramsize=50%`（实测 `3.55x` 压缩且天然无 writeback 磨损 UFS 2.1），暂不强迁 `mmd`；后续仅评估 `lz4` 与内核已编入的 `zstd` 实机延迟/压缩比差异。
  - 真机已是 cgroup v1 (`cpuset`/`cpu`/`schedtune`/`blkio`) + v2 (`memory`/`cpuacct`/`freezer`) 混合挂载，不盲目切往依赖 `uclamp` 的新版 `task_profiles.json`。
- **放弃高危 ART UFFD GC 回移植**：在 Linux `4.19` 回移植 `MREMAP_DONTUNMAP` + `userfaultfd` 稳定性风险极高，维持 `PRODUCT_ENABLE_UFFD_GC := false`。
- **SELinux 收窄与正式发版**：审查收窄 [0002-exempt-data-between-core-and-vendor-violators.patch](../patches/system/sepolicy/0002-exempt-data-between-core-and-vendor-violators.patch)，并在全量回归后切换个人签名密钥与 `user` 构建。
