# PixelOS `seventeen` (`polaris`) 待办优化与精简规划

> **溯源说明**：已完成并落地的修复、减负裁剪、补丁与增强功能（Phase 0 / Phase 1A / Phase 1B / Phase 2A）已全部归档至 **[enhancements-and-diff.md](enhancements-and-diff.md)**（不再重复占用本规划）。本文档仅记录**尚未完成 / 待验证**的后续任务。
> **硬件与空间基线（`9d4b969` 真机 `CP2A.260605.016` / `4.19.325` 整包内核）**：`6 GB RAM` + `4.81 GiB` Super 分区（EROFS 只读分区已用 `2.81 GiB`，余量近 `2 GiB`）；规划重心是减少 **6 GB 内存常驻消耗**、补强核心音视频/系统体验并保持对 PixelOS 上游的低冲突可跟踪性。

---

## 一、已确认待修复与待验证项（`20261207-1320` 真机 `9d4b969` 实测反馈）

### 1.1 本轮真机新暴露待修问题（下一轮优先处理）
1. **显示合成 20 FPS / 50 ms 周期性卡顿（高优，`2026-12-08` 真机实测确认）**：
   - 现象：`9d4b969` 实测滑动不跟手，抓取 `dumpsys SurfaceFlinger --timestats -dump` 显示 `totalFrames=30033`、`missedFrames=29159`（97.1%），`presentToPresent` 直方图中 `<46 ms` 为 `0` 帧、`50 ms` 集中 `22716` 帧，`averageFrameDuration=50.420 ms`，`latch2present=46..48 ms`，而 `averageRenderEngineTiming=3.184 ms`；`dumpsys gfxinfo` 显示 `Settings` 掉帧 `88.36%`（`50th=53 ms`，GPU `50th=3 ms`）、`NexusLauncher` 掉帧 `90.40%`（`50th=57 ms`，GPU `50th=4 ms`），`framestats` 中 `DequeueBufferDuration=45..82 ms` 被每 `50 ms`（`3 × 16.67 ms`）一次的 `DisplayPresentTime` 节拍卡住。
   - 已落地缓解：在 [system.prop](../trees/device/xiaomi/sdm845-common/system.prop) 将 `ro.surface_flinger.max_frame_buffer_acquired_buffers` 从 `2` 提升至 `3`（三缓冲），并改用现代 duration 调度（`debug.sf.use_phase_offsets_as_durations=1` + `debug.sf.{late,early,earlyGl}.{sf,app}.duration`，移除冲突的旧式 `debug.sf.early*phase_offset_ns`）。
   - 下一步：下轮编包后在亮屏交互态抓取 Perfetto / atrace 或内核 `dmesg` / `sde_evtlog`，定位 HWC/SDE `retire_fence` 为何固定按 3 个 VSYNC（约 `50 ms`）才释放信号。
2. **蓝牙 HAL 3.2 Mbps 初始化失败循环（高优）**：
   - 现象：`sys.init.updatable_crashing=1`、`sys.init.updatable_crashing_process_name=vendor.bluetooth-1-0-qti`；`com.android.bluetooth` 持续触发 `hci_hal_impl_android.cc:103 waitForInitialization: Can't start HAL`（`SIGABRT`）。
   - 日志定位：`vendor.qti.bluetooth@1.0-patch_dl_manager` 在 `115200 bps` 读取 `Chipset Version (0x40a12224)` 成功，随后 `userial_vendor_set_baud` 切换 `/dev/ttyHS0` 至 `3200000 bps` 并开流控后立即报错 `ReadNewHciEvent: Got an invalid proto byte: 248`（内核已包含 `b2257aa0f` 提频至 128 MHz）。
   - 下一步：核对 `polaris` 设备树/时钟驱动下 `qupv3_wrap0_s6` 实际父时钟与 `3.2 Mbps` 分频精度，或检查 `cherokee` 波特率协商/固件配置。
3. **指纹 HAL 启动崩溃及 `persist.vendor.sys.fp.vendor=none`（高优）**：
   - 现象：冷启 `pid 1508` 在 `Fingerprint::createSession` → `Session::Session` 触发 `SIGSEGV`（`fault addr 0x00000000000000c0`，即 `mDevice == nullptr` 下解引用 `mDevice->set_active_group`）；重启为 `pid 3207` 后进程存活，但 `[persist.vendor.sys.fp.vendor]` 仍为 `none`。
   - 内核证据：`goodix_fp` probe 返回 `-22`，`fpc1020_probe: ok` 且曾加载 `fpcpol`，但 `Fingerprint::Fingerprint()` 中 `openFingerprintHal()` 未能返回有效 `mDevice`（设置 `persist.vendor.sys.fp.vendor=none`），连带影响指纹录入与 `IFAAService` 厂商识别。
   - 下一步：抓取开机早段 `vendor.fingerprint-default`（`ALOGE`/`ALOGD`）日志，排查 `fpc` 预编译库加载、`qseecom` 时序或 SELinux/权限问题，并为空指针 `mDevice` 增加防护。
4. **NXP NFC 开机多次写失败与 HAL 崩溃重启（中优）**：
   - 现象：开机 `20:57:36`–`20:57:47` 内核 `nq-nci 1-0028` 连续打印 `nfc_write: failed to write -107`（`-ENOTCONN`），`android.hardware.nfc-service.nxp` 在 `phNxpNciHal_write_unlocked` 连续中止 6 次（后几次位于 `phNxpNciHal_core_initialized`）；待 `pid 6710` 稳态后 `[nfc.initialized]: [true]`、`dumpsys nfc` `mState=on`，但 `[nfc.core_reset_ntf_count]: [0]`。
   - 下一步：检查 [libnfc-nxp.conf](../trees/device/xiaomi/polaris/nfc/libnfc-nxp.conf) 与 NXP AIDL HAL eSE/上电重置配置，消除开机 6 次 HAL 崩溃并实测刷卡/读卡。
5. **Binder 冻结状态回调 `-38`（`-ENOSYS`，中低优）**：
   - 现象：虽然内核 `33bf1986f` 已合入 `BINDER_FREEZE`/`BINDER_GET_FROZEN_INFO`/`BR_FROZEN_REPLY` 且 `dumpsys activity` `use_freezer=true` 正常，但 Android 17 的 `AudioFlinger`（Warning）与 `SensorService`（`Error: Failed to addFrozenStateChangeCallback ... error=-38. Cleaning up linkToDeath and aborting registration.`）调用新版冻结回调返回 `-38`。
   - 下一步：评估回移植 `BC_REQUEST_FREEZE_NOTIFICATION` / `BR_FROZEN_BINDER` 至 `kernel_xiaomi_sdm845/drivers/android/binder.c`。
6. **OTA / `base-assets/boot.img` / Recovery 同步（发布收尾）**：
   - 用具有 `Contents: write` 权限的 Token（或手动在网页端）将已编好的干净 `boot.img`（SHA256 `d900c3fe...`）替换上传至 [`base-assets`](https://github.com/polaris-pixelos/builder/releases/tag/base-assets)（不要删 tag）；
   - 当前卡刷 `updater-script` 仅更新 `boot`/`vbmeta`/动态分区，需首次 `fastboot flash recovery recovery.img`（或后续在 Updater 启用 `persist.vendor.recovery_update=true` 由 `/vendor/bin/install-recovery.sh` 刷入 `/vendor/etc/recovery.img`）将旧 Recovery 升级为含个人 `release-keys` 的新版，此后卡刷与 OTA 即可免警告验签；待功能稳定后接入在线 OTA（Cloudflare）。

### 1.2 待实机交互验证项（底层已确认生效，待界面点测）
- **已由 `9d4b969` 日志确认生效**：`ro.build.tags=release-keys`、`Enforcing` 0 `avc: denied`、`arm-memlat-mon` 6 枚 devfreq 调速器全注册（`-13` 已消除）、`zram0`（`2795 MiB`）、`BBR+FQ`、`bpfloader`/`use_freezer=true`（`E Freezer` 已消除）、杜比全景声 `vendor.dolby.hardware.dms@2.0-service` + `DAP` 音效与 Play 商店更新 WebView（`145.0.7632.218`）正常。
- **待下轮整包重编后实机验证的已合入修复（`2026-12-08`）**：
  - **USB 文件传输（MTP）灰色不可选**：`4.19` 内核启用 `CONFIG_TYPEC=y` 暴露 `typec/port0` 而非 `/sys/class/dual_role_usb/`，已由 `android.hardware.usb@1.3-service.dual_role_usb` 迁移至 AIDL `android.hardware.usb-service.qti` 并补齐 `ueventd.qcom.rc` / `genfs_contexts` 权限，待重编实测切换 MTP 与 USB 角色；
  - **`XiaomiParts` PixelOS 17 M3 Expressive 风格统一**：全量 6 个 Fragment 改继承 `SettingsBasePreferenceFragment`、底部说明改用 `FooterPreference`、`ThermalSettingsFragment` 弹窗改用 `androidx.appcompat.app.AlertDialog`、移除「指纹支付」与同页不搭的图标，待实机复核卡片圆角、间距与图标对齐；
  - **SurfaceFlinger 三缓冲与 duration 调度**：[system.prop](../trees/device/xiaomi/sdm845-common/system.prop) 已切为 `max_frame_buffer_acquired_buffers=3` 与 `debug.sf.use_phase_offsets_as_durations=1`，待实机复测掉帧与 `presentToPresent` 直方图。
- **待人工点按设置页与内核 CI 验证**：
  - [build-kernel.yml](../.github/workflows/build-kernel.yml)（移除 `enable_debug`/`kernel_localversion` 后）跑一轮 `artifact_only` + `bakasu` 构建：核对仅含 `polaris-*.dtb`（`c5d809953`）及 BakaSU 管理器识别（`CONFIG_KSU=y`）；
  - **刷机安全提醒**：替换 `base-assets/boot.img` 前**禁止**刷入旧 `boot.img` 打包的 `BakaSU-polaris-boot-*.img`，仅可在 Recovery 刷入 `BakaSU-polaris-*.zip`；
  - 人工点测 Phase 1A/1B（`XiaomiParts` 非永驻、`mlipay`/`soter` 默认 0 进程与开关、旁路供电磁贴、关闭开发者选项时「伪装」与「指纹支付」可见与搜索、`custom_strings` 中文无缺漏）；
  - 人工点测 Phase 2A（「设置 → 系统 → 设备性能与优化」预设切换、ZRAM 2G/3G/4G/LZ4/ZSTD 重启、PixelOS M3 分应用温控弹窗与搜索重置）与 Phase 3 杜比全景声音效切换。

---

## 二、Phase 2B：可选高收益精简（暂缓按需）

### 2.1 Pixel / GMS 重型与低频组件裁剪（暂缓裁剪，先使用观察）
- **实机 PSS 基准（`9d4b969` `dumpsys meminfo`）** 与 **Google One 兼容性清单**：
  - **不可裁（保 Google One / 备份 / 帐号核心）**：保留 GmsCore、Google Photos、Google Drive、Google Contacts/Calendar Sync、SetupWizard/Restore。
  - **可安全裁剪（不影响 Google One，仅按个人功能取舍）**：
    - **第一梯队**：`DevicePersonalizationAiAiPrebuiltPixel2025`（61M / **`104.4 MB` PSS**，Pixel 离线智能/Live Caption/Now Playing，连带 `DeviceIntelligenceNetworkPrebuiltAstrea` 20M）、重型壁纸全家桶（`PixelWallpapers2025` 82M + `PixelLiveWallpaperPrebuilt` 58M + `MagicPortraitWallpapers` 44M + `WallpaperAIPrebuilt` 10M + `WallpaperEmojiPrebuilt-foldable-wallpaper` 7M，共 `/product` `201 MB`）、`GoogleTTS`（43M / **`76.5 MB` PSS**）、`WellbeingPrebuilt`（数字健康，**`54.9 MB` PSS**）。
    - **第二梯队（按需）**：`SoundAmplifierPrebuilt`、`ScribePrebuilt`、`SafetyHubPrebuilt`、`talkback`、`SwitchAccessPrebuilt`、`AndroidAutoStubPrebuilt`；另高通/社区 `PowerOffAlarm`（`77 MB` RSS）/`org.protonaosp.columbus`（`73 MB` RSS / `9.4 MB` PERS）/`vppservice`（`4 MB` RSS）也可视需求取舍。
- **实施约束**：不改 `vendor/custom`，通过 [parts/Android.bp](../trees/device/xiaomi/sdm845-common/parts/Android.bp) 的 Soong `overrides` 机制剔除，剔除 `Wellbeing` / `AiAi` 后必须实机逐项点开设置菜单确认无 `ContentProvider` 缺失崩溃。

### 2.2 高通 DPM / CNE 策略服务（先关后删）
- 实机存在 `.dataservices` 与 `.qtidataservices` 两枚 `PERS` 进程及 `cnd`、`dpmd`、`dpmQmiMgr`。
- **计划**：先在 [vendor.prop](../trees/device/xiaomi/sdm845-common/vendor.prop) 将 `persist.vendor.cne.feature=0`、`persist.vendor.dpmhalservice.enable=0` 关闭，回归测试 VoLTE、Wi-Fi/数据切换、热点与待机功耗无异常后，再跨仓清理 blobs 与 [manifest.xml](../trees/device/xiaomi/sdm845-common/manifest.xml)。

---

## 三、Phase 4：动态栏评估与发版收敛

- **动态栏（Dynamic Bar，延后评估）**：
  - 待 Phase 1–3 与整包精简稳定后再单开分支评估（可参考 AxionOS 实现，重点评估 `SystemUI` 补丁规模与对 PixelOS 季度更新合并冲突的影响）。
- **底层架构边界维持**：
  - 维持 `PRODUCT_ENABLE_UFFD_GC := false`、`cgroups_28.json`/`task_profiles_28.json` 混合挂载，以及原生 `NavigationBar`（[0002-SystemUI-keep-native-NavigationBar-on-handheld-phone.patch](../patches/frameworks/base/0002-SystemUI-keep-native-NavigationBar-on-handheld-phone.patch)）。
- **正式发版收敛**：
  - 审查收窄 [0002-exempt-data-between-core-and-vendor-violators.patch](../patches/system/sepolicy/0002-exempt-data-between-core-and-vendor-violators.patch)，全量回归后切换个人签名密钥与 `user` 构建。
