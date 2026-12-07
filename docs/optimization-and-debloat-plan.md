# PixelOS `seventeen` (`polaris`) 待办优化与精简规划

> **溯源说明**：已完成并落地的修复、减负裁剪、补丁与增强功能（Phase 0 / Phase 1A / Phase 1B / Phase 2A）已全部归档至 **[enhancements-and-diff.md](enhancements-and-diff.md)**（不再重复占用本规划）。本文档仅记录**尚未完成 / 待验证**的后续任务。
> **硬件与空间基线（`9d4b969` 真机 `CP2A.260605.016` / `4.19.325` 整包内核）**：`6 GB RAM` + `4.81 GiB` Super 分区（EROFS 只读分区已用 `2.81 GiB`，余量近 `2 GiB`）；规划重心是减少 **6 GB 内存常驻消耗**、补强核心音视频/系统体验并保持对 PixelOS 上游的低冲突可跟踪性。

---

## 一、待实机回归验证项（代码已就绪）

1. **内核 CI 编译与实机验证**（`polaris-pixelos/kernel_xiaomi_sdm845@seventeen` 最新本地提交 `c5d809953` 门控他机 DTB，配合 `builder` 的 `KERNEL_COMMIT` 自动触发构建，先推内核仓再推 `builder` 即可自动运行）：
   - 通过 [build-kernel.yml](https://github.com/polaris-pixelos/builder/actions/workflows/build-kernel.yml)（push `main` 修改 [kernel/polaris.env](../kernel/polaris.env) 自动以 `artifact_only` + `bakasu` 构建）刷入实测：
   - 核对 `c5d809953` 仅编入 `polaris-*.dtb`（不再含 `beryllium` 等他机 DTB）；
   - BakaSU 管理器识别生效（校验 `zcat /proc/config.gz | grep CONFIG_KSU=y`）与 `dumpsys activity` `use_freezer=true`（消除 `E Freezer : Unable to read freezer info: Invalid argument`，解锁开发者选项「暂停执行已缓存的应用」）；
   - 蓝牙 3.2 Mbps UART 初始化（不再 `ReadNewHciEvent: invalid proto byte: 248`）；
   - `arm-memlat-mon` 启动状态（确认消除 `-13` `-EACCES`）；
   - `cat /proc/sys/net/core/default_qdisc` 默认即为 `fq`。
2. **整包下一轮编译与 `base-assets/boot.img` 更新**：
   - 整包编完后，务必将产物目录中的干净 `out/target/product/polaris/boot.img` 上传**覆盖替换** GitHub Release [`base-assets`](https://github.com/polaris-pixelos/builder/releases/tag/base-assets) 内的旧 `boot.img`（不要删 tag）；**替换前禁止刷入独立内核 CI 产出的 `BakaSU-polaris-boot-*.img`**（旧 Ramdisk 会导致 init exit 127 启动循环），仅在 Recovery 刷入 `BakaSU-polaris-*.zip`；
   - 验证 `fpc1020` 指纹冷启无 `mDevice == nullptr` 崩溃；`system_suspend` 4 处 `sysfs_wakeup` 无 AVC；
   - 验证 Phase 1A/1B（`XiaomiParts` 非永驻、`mlipay`/`soter` 默认全关 0 进程、设置页面点开切换立即生效、充电控制原生旁路无覆写、`custom_strings` 中文无缺漏）；
   - 验证「设置 → 安全与隐私 → 更多安全与隐私设置」下 `伪装 (Spoofing)` 与 `指纹支付` 在关闭开发者选项时可见、可搜索且可正常生效；
   - 验证 Phase 2A「设置 → 系统 → 设备性能与优化」（内核预设、ZRAM 2G/3G/4G/LZ4/ZSTD 重启生效、PixelOS M3 重构版分应用温控弹窗与搜索/重置）；
   - 验证 Phase 3 杜比全景声（「设置 → 声音与振动 → 杜比全景声」无桌面图标与常驻异常、`libswdap.so` 加载与 `vendor.dolby.hardware.dms@2.0-service` 通信无 AVC、无 `Dirac` 残留）及 `Stk`/`BasicDreams`/`BookmarkProvider`/`SimAppDialog`/`TouchGestures` 已从镜像剔除；
   - 观察 NFC 冷启 `phNxpNciHal_write_unlocked` 时序与 `HealthLoop: wakealarm_event` 日志。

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
