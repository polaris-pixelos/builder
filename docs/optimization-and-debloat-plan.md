# PixelOS `seventeen` (`polaris`) 待办优化与精简规划

> **溯源说明**：已完成并落地的修复、减负裁剪、补丁与增强功能（Phase 0 / Phase 1A / Phase 1B / Phase 2A）已全部归档至 **[enhancements-and-diff.md](enhancements-and-diff.md)**（不再重复占用本规划）。本文档仅记录**尚未完成 / 待验证**的后续任务。
> **硬件与空间基线（`9d4b969` 真机 `CP2A.260605.016` / `4.19.325` 整包内核）**：`6 GB RAM` + `4.81 GiB` Super 分区（EROFS 只读分区已用 `2.81 GiB`，余量近 `2 GiB`）；规划重心是减少 **6 GB 内存常驻消耗**、补强核心音视频/系统体验并保持对 PixelOS 上游的低冲突可跟踪性。

---

## 一、已确认待修复与待验证项（`20261209-1425` 真机 `9d4b969` 复测更新）

### 1.1 本轮真机实测待修问题（按优先级）
1. **显示合成 20 FPS / 50 ms 周期性卡顿（高优，`2026-12-10` `20261209-1425` 复测确认仍在）**：
   - 现状：三缓冲（`NUM_FRAMEBUFFER_SURFACE_BUFFERS=3`）与 `debug.sf.use_phase_offsets_as_durations=1` 已确认生效，但实机滑动仍卡顿；亮屏交互抓取 `dumpsys SurfaceFlinger --timestats -dump` 显示 `totalFrames=2804`、`missedFrames=2593`（`92.5%`），`presentToPresent` 中 `50 ms` 集中 `1729` 帧、`110 ms` `490` 帧、`averageFrameDuration=50.753 ms`，而 `averageRenderEngineTiming=2.802 ms`；`dumpsys SurfaceFlinger` 显示 `Total missed frame count: 497` 中 `HWC missed frame count: 496`（`GPU missed: 8`）。
   - **根因纠正（`2026-12-10` 全程 ftrace 实测，`.cache/boot-full-20261210/`）**：SDE `sde_evtlog` 证明 `_sde_encoder_rc_frame_done`/`sde_encoder_phys_vid_vblank_irq` 实际按 **60 Hz（16.7 ms）** 释放，`sde_fence_signal` 每帧正常——**硬件/retire_fence 无问题，原假设推翻**。真正瓶颈是 **SurfaceFlinger 调度/CPU jank**：`sfDeadlineMisses≈70 ms`、`sfSchedulingJankyFrames=39`、`sfLongCpuJankyFrames=36`、`averageRenderEngineTiming≈3 ms`（GPU 快）。SF 主线程被 `HighPerformance` profile 仅 join `cpu:foreground`（不含 cpuset），实际落在 `system-background` cpuset（小核 0–3，`scaling_cur_freq` 576 MHz）；运行时移入 `top-app` cpuset 复测仍 50 ms，排除 cpuset 单一因素。
   - 下一步：疑与内核调度延迟及 HAL 崩溃循环 churn（本 boot 写满 50 个 tombstone）耦合——先落地 BT/NFC/FP 崩溃修复后**复测** `presentToPresent`；若仍 50 ms，抓 Perfetto `sched`+`sf` 定位 SF 主线程就绪→运行延迟，评估 `HighPerformance` profile 补 cpuset/uclamp 或内核调度侧修复。
2. **蓝牙 HAL 3.2 Mbps 初始化失败循环（高优，`2026-12-10` 复现）**：
   - 现状：`sys.init.updatable_crashing=1`、`sys.init.updatable_crashing_process_name=vendor.bluetooth-1-0-qti`，`Bluetooth` 崩溃 4 次后停在 `State: OFF`；`SocInit: Chipset Version (0x40a12224)` 后切换 `userial_vendor_set_baud: 17` 立即报 `ReadNewHciEvent: Got an invalid proto byte: 248`，`hci_hal_impl_android.cc:103` `SIGABRT`。
   - 根因已定位（`2026-12-10`）：内核 `clk-rcg2.c` DFS 频率表重建硬编码 `MAX_PERF_LEVEL=8`，截掉 SDM845 v2 硬件 DFS 第 9–15 档（96–128 MHz），BT UART `qupv3_wrap0_s6` 请求 102.4 MHz（3.2 Mbps × 32 过采样）只能落到 80 MHz/div1，实际线速 2.5 Mbps（-21.9%）→ `0xF8` 坏字节 → HAL 循环崩溃。非 vendor 配置可修（HAL 波特率档位 17 硬编码，无上限属性；DT assigned-clock 在 DFS 模式下无效）。完整分析、两枚内核补丁 diff 与验证步骤见 [kernel-polaris.md §1.7](kernel-polaris.md)。
   - 已落地：直接提交 kernel 仓 `b7d96c53b`（`clk-rcg2.c` DFS 表按硬件档数重建 + `gcc-sdm845.c` DFS 注册后重放 v2 fixup），builder `KERNEL_COMMIT` 已 bump 至 `35afd3b16`。重编内核刷机后验证 `userial_vendor_set_baud: 17` 无 `invalid proto byte`、`dumpsys bluetooth_manager` `State: ON`、`gcc_qupv3_wrap0_s6_clk` 速率 102400000。
   - **`2026-12-11` 复测进展（Build #12 内核已含 `b7d96c53b`）**：
     - **vendor HAL 日志其实直接进 logcat**（tag `vendor.qti.bluetooth@1.0-{uart_transport,patch_dl_manager,power_manager,ibs_handler}` + 内核 `bt_ioctl`），无需 uart console；此前"不进 logcat"结论作废。抓法：`svc bluetooth enable; logcat -b all -d | grep -E 'vendor.qti.bluetooth|bt_ioctl'`。
     - **`0xF8` 坏字节已消**：SocInit → Product 0x0a / SOC 0x40010214 / Chipset 0x40a12224（cherokee）→ `userial_vendor_set_baud: 17` → `SetBaudRate: in BOTHER` → `Current Baudrate = 3200000` 全部成功，随后 `ReadNewHciEvent: Got FD, responding with FC`（3.2 Mbps 下首个有效 HCI 事件，说明 DFS 修复让线速正确了）。
     - **新失败点**：`Got FD/FC` 之后 vendor HAL 静默 ~2.7s 无任何日志，framework `hci_hal_impl_android.cc:103 waitForInitialization: Can't start HAL` SIGABRT。疑点：cherokee 的 patch/NVM 下载段（`PatchVerReq: rsp[CMD_RSP_OFFSET]=0 rsp[RSP_TYPE_OFFSET]=2` 后直接跳 Chipset Version，未见 patch 下载日志）或 IBS 握手停摆。下一步：设备回连后抓完整 `vendor.qti.bluetooth` 序列 + `persist.vendor.bt.*` 日志开关（`persist.vendor.service.bt.pts.debug`/`vendor.bt.pts.log`），并核对 `/vendor/bt_firmware` cherokee patch 文件（`crbtfw*.tlv`/`crnv*.bin`）与 SoC 版本 0x40010214 匹配。
3. **指纹 HAL 启动崩溃及 `persist.vendor.sys.fp.vendor=none`（高优，`2026-12-10` 复现）**：
   - 现状：`pid 1496 (vendor.fingerprint-default)` 在 `FingerprintStartUserClient` 触发 `SIGSEGV`（`fault addr 0xc0`，`mDevice == nullptr`），`HAL deaths since last reboot: 1`，`persist.vendor.sys.fp.vendor` 仍为 `none`；且存在 `hal_fingerprint_default` 访问 `sysfs_rtc` 与 `vendor_sysfs_spss` 的 `avc: denied`。
   - **根因已定位（`2026-12-10`）**：SIGSEGV 非 SELinux 拒绝所致。`fpc1020` 内核 probe 正常、`fpcpol` TA 加载后约 100 ms 即卸载，fpc blob 在 hwid/OTP 阶段失败 → `mDevice==nullptr`；`hardware/xiaomi` `Fingerprint::createSession()` 无空指针防护，`Session::Session()` 立即 `mDevice->set_active_group()`（偏移 `0xc0`）→ 崩溃。`sysfs_rtc`/`vendor_sysfs_spss` 拒绝是 blob 平台枚举噪声（非崩溃因）。
   - **防护补丁已回退（`2026-12-11`）**：曾加 `hardware/xiaomi` `createSession()` 空指针防护（`mDevice` 空时返回 `EX_ILLEGAL_STATE`），实测**更糟**——framework `FingerprintStartUserClient.startHalOperation` 未捕获该异常 → system_server `FATAL EXCEPTION IN SYSTEM PROCESS: FingerprintHandler` 崩溃循环（每 ~14s 一次），**开机进不了桌面**。打补丁前 HAL 是 SIGSEGV，framework 能优雅处理 HAL death（`HAL deaths: 1`）正常进桌面。故已删除该补丁，恢复原厂行为（HAL 崩溃 > 抛异常）。**遗留**：FP blob open 失败本体（hwid/OTP）未解；HAL 崩溃循环仍产生 tombstone churn 但不阻塞开机。
   - 保留：设备 vendor sepolicy `hal_fingerprint_default.te` 补 `sysfs_rtc`/`vendor_sysfs_spss` 只读（清 FP avc 噪声，与崩溃无关）。
   - **`2026-12-11` 源码级排查进展（HAL 开路径已理清，本体仍需真机 strace）**：
     - HAL 开路径（`hardware/xiaomi` lineage-24.0 `aidl/fingerprint/Fingerprint.cpp`）：构造函数遍历 `kModules={fortsense,fpc,fpc_fod,goodix,...}`，`openFingerprintHal()`→`hw_get_module_by_class`→`fingerprint_open`（闭源 `fingerprint.fpc.sdm845.so`）。**全部失败才设 `fp.vendor=none`**；polaris 用 `fpc`（`persist.vendor.fingerprint.type=rear`，DT `fpc,fpc1020` irq=tlmm121）。
     - 内核侧正常：`fpc1020_tee.c` probe ok、`device_prepare` 上电（`vdd_ana` 用 dummy regulator——polaris DT **无 `vdd_ana-supply`**，与 dipper 一致，非缺陷）、`hw_reset` 后 `IRQ after reset 0`、`fpcpol` TA 经 QSEECOM 加载成功（`App with id 2 now loaded`）。**TA 加载后 ~85–100ms 即 `disabled vdd_ana` 卸载** = 闭源 blob 在 hwid/OTP 校验失败后主动关电放弃。
     - `fpcpol.mdt/.bXX` 来自 **modem 分区** `/vendor/firmware_mnt/image/`（fstab 挂载，非 proprietary-files），TA 本体存在且能加载，排除"缺 TA"。
     - **结论**：失败在闭源 fpc blob 的 hwid/OTP 阶段（TA 已加载但校验不过），非内核/SELinux/缺固件。`sysfs_rtc`/`vendor_sysfs_spss` avc 已收口（噪声）。**下一步需真机**：`strace -f -e trace=openat,ioctl /vendor/bin/hw/android.hardware.biometrics.fingerprint-service.xiaomi` 抓 blob 打开 `/dev/fpc1020`/`/dev/qseecom` 的 ioctl 返回码，并对比 MIUI 原厂 `fpcpol` TA 版本与 `/mnt/vendor/persist/fpc` 校准数据是否缺失/损坏（hwid/OTP 常依赖 persist 校准）。设备回连刷入新内核后再做。
4. **NXP NFC 开机写失败与 HAL 崩溃（中优，`2026-12-10` 复现）**：
   - 现状：开机阶段 `nq-nci 1-0028` 连续打印 `nfc_write: failed to write -107`，`android.hardware.nfc-service.nxp`（`pid 701` / `3585`）`SIGABRT` 重启后才达到 `nfc.initialized=true`、`mState=on`，但 `nfc.core_reset_ntf_count` 仍为 `0`。
   - **根因已定位（`2026-12-10`）**：`-107=-ENOTCONN` 是 GENi I2C 从机 NACK（`i2c-qcom-geni.c` `I2C_NACK` 映射），NFCC 开机处于 standby。`nfcc_reboot()` 跨热重启保持 VEN 高电平 + `NXP_CORE_STANDBY={2F,00,01,01}` 使能 → 上一会话 standby 状态锁存 → 首个 `CORE_RESET` 被 NACK → 6 次重试→DL 模式失败→`SIGABRT`。缺 regulator 的 probe 消息为可选 DT 路径（与原厂一致，非真因）。
   - 已落地：`libnfc-nxp.conf` `NXP_CORE_STANDBY` 改 `{2F,00,01,00}` 关 standby（ROM 侧主修复）+ 调试日志；内核 VEN 冷复位直接提交 kernel 仓 `35afd3b16`（`NFC_POWER_ON` 时 VEN 已高且 eSE 未保持则强制低→高冷复位）。
   - **`2026-12-11` 根因最终定位 + 修复已落地（kernel `b2200fbd6`）**：用自编译 aarch64 char-dev 工具（`nfcctl`，ioctl `NFC_SET_PWR` + 直写 `/dev/nq-nci`）做受控实验证实——
     - HAL 完整初始化会把 NFCC 武装进 **NCI auto-standby**（`NXP_CORE_CONF_EXTN` 的 `A009=0x0190`=400ms 超时；`NXP_CORE_STANDBY={2F,00,01,xx}` 是**死配置**，HAL 从不发 `2F0001xx`，trace 实证）。standby 中 NFCC NACK 下一条 I2C 写，但**该 NACK 的地址相位本身即唤醒 NFCC**，~10ms 后重试即 ACK。
     - **决定性对照**：HAL 武装 standby 后停 HAL，单次写 `CORE_RESET` → `-EIO` + 1 次 NACK（失败）；3×10ms 重试写 → 首次即成功（`40 00 03 00 10 01` CORE_RESET_RSP，0 NACK）。
     - **真根因**：我们的 `nfc_write()` 单次 `i2c_master_send` 失败即返回 `-EIO`；可用 Lineage/ducky 内核有 `MAX_RETRY_COUNT`(3)×10ms 重试循环。单次放弃 → HAL 烧完 6 次 `write_unlocked` 重试 → 走 FW 下载恢复路径，但该路径**芯片误识别为 PN81T、找不存在的 `libpn557_fw.so`**（实际 PN553，只有 `libpn553_fw.so`）→ 恢复失败 → `core_reset_ntf_count=0`、无 RF discovery、NFC 假死（`mState=on` 但解锁后无任何 polling）。
     - **修复**：`nfc_write()` 恢复 3×10ms 重试循环（对齐可用内核），让 standby 唤醒透明完成。VEN 冷复位补丁 `35afd3b16` 保留（仅处理跨热重启 VEN 锁存，与运行时 standby 重试互补）。`NXP_CORE_STANDBY` conf 改动无效但无害，可后续清理。
     - **待 CI 重编刷机验证**：`nfc.core_reset_ntf_count>0`、解锁后 `NxpNciX 2103`（RF_DISCOVER_MAP）+ `NFA_RF_DISCOVERY_STARTED` 持续、无 `write_unlocked failed`/SIGABRT、实机读卡。
   - **附带发现（非阻塞）**：HAL 把 PN553 误识别为 PN81T（`processChipType Wrong msg_len. Setting Default ChipType pn80T` → `Product : PN81T`），导致 FW 下载路径找 `libpn557_fw.so` 失败。重试修复后 standby 不再触发该恢复路径，故此误识别暂不影响功能；若后续需 FW 下载（如固件升级）再修芯片识别。
5. **`XiaomiParts` 与设置 UI 原生化精简打磨（中优，`2026-12-10` 真机实测新提需求；代码已落地，待上机目测）**：
   - 总体评估：全部 `XiaomiParts` 入口（系统、安全与隐私→更多安全与隐私、声音与振动、显示、电池/快捷磁贴）布局分布合理，整体可用，需按“无缝融入 Pixel 原生设置、浑然一体感”目标做细节打磨：
   - **全量检查入口与内部项命名、说明及图标取舍**：优先精简 [strings.xml](../trees/device/xiaomi/sdm845-common/parts/res/values-zh-rCN/strings.xml) 中 `perf_hub_title`（「设备性能与优化」）与 `perf_hub_summary`（「内核调度预设、RAM Plus (ZRAM) 与分应用温控配置」，英文亦同步优化），同步核对杜比/色彩/指纹支付等入口及子项命名与说明，将副标题控制到单行以内；**统一规划图标取舍**（一级/入口项与子项哪里需要图标、哪里遵循原生二级子页无图标规范，避免多余或风格割裂的图标）；
   - **统一设置卡片上下圆角与分组间距**：排查 `XiaomiParts` 6 个 XML/Fragment 及相关自定义设置页中上下卡片边框圆角不统一、块与块之间缺少间距的问题，按 PixelOS 17 / Pixel 原生 M3 Expressive 卡片容器规范补齐分组与间隔。
5b. **解锁触发内核 panic（紧急，`2026-12-11` 真机复现 + 根因定位 + 修复已落地）**：
   - 现象：进桌面后反复解锁/锁屏数次即触发重启，`ro.boot.bootreason=kernel_panic,bug`（**非** RescueParty）。`pstore/console-ramoops-0` 栈：`list_add corruption. next is NULL` → `kernel BUG at lib/list_debug.c:26` → `__list_add_valid / add_wait_queue / __pollwait / wdsp_ssr_entry_poll / snd_info_entry_poll / proc_reg_poll / do_sys_poll / __arm64_compat_sys_ppoll`，进程 `HwBinder:1124_2`（32 位音频 HAL）poll `/proc/asound/card0/cpe0_state`。
   - **根因链（完整闭合）**：① 我们的 `techpack/audio/config/sdm845autoconf.h` **缺 `CONFIG_WCD_SPI_DMA_MASKING`**（ducky 可用内核第 42 行有）→ wcd-spi 子设备 `coherent_dma_mask=0`（spi-geni 只给控制器 platform dev 设 mask，不给子 spi_device）→ `dma_alloc_attrs` WARN + 64KB tx/rx coherent 分配走 swiotlb 失败（`swiotlb: coherent allocation failed, size=65536`，开机 ~6.36s）。② wcd-spi component bind 失败 `-ENOMEM` → `wdsp_mgr_bind` 回滚整个 master → control 组件 `wcd_ctrl_component_unbind` **只删 sysfs/debugfs/miscdev，不删 `cpe0_state` proc 入口** → `wcd_dsp_cntl_init` 把 cntl `kfree`。③ proc 入口仍注册、`private_data` 指向已释放 cntl。④ 音频 HAL 解锁/音频活动时 poll 该入口 → `add_wait_queue` 操作已释放等待队列 → BUG → panic。ducky 内核因定义了 `CONFIG_WCD_SPI_DMA_MASKING`，DMA 成功、bind 成功，从不触发回滚，故无此 panic。
   - **修复（kernel `ae6ea4f5d` + `1df1bcb14`）**：① `sdm845autoconf.h` 与 `sdm845auto.conf` 补 `CONFIG_WCD_SPI_DMA_MASKING`（对齐可用内核，使 `arch_setup_spi_archdata` 给 spi 设备设 64 位 coherent mask，DMA 成功、bind 成功）；② `wcd_ctrl_component_unbind` 先 `snd_info_free_entry(cntl->ssr_entry.entry)` 再清指针（纵深防御，杜绝 proc 入口比 cntl 活得久）。
   - **待 CI 重编刷机验证**：开机无 `swiotlb: coherent allocation failed`/`wcd_spi_component_bind` WARN；`wdsp_mgr_bind` 成功（`bound spi0.0`）；反复解锁/锁屏 + 播放音频无 panic；`/proc/asound/card0/cpe0_state` 正常可 poll。
   - 证据留档：`.cache/nfc-root-20261211/panic-console.txt`（完整 panic 栈 + 开机 wdsp bind 失败链）。
6. **偶发早期内核 `0.702s` 冷启动 RCU 假死（中优，观察项，`2026-12-10` 首次遇到）**：
   - 现象：`20261209-1425` 首次开机在 `0.702716s`（`Virtual Services transport driver for OKL4 Axons` 之后、`gpi_dma` 之前）卡死，`CPU 0` 停在 `do_idle`、`rcu_preempt` 饿死 147 秒（`pstore/console-ramoops-0` 已留档于 `.cache/bootloop-check-20261210/`）；第二次重启 41 秒正常开机。后续观察复现率并排查早期 `initcall`/RCU 时序。
7. **Binder 冻结状态回调 `-38`（`-ENOSYS`，中低优，`2026-12-10` 复现）**：
   - 现状：`Freezer enabled` 正常，但 `AudioFlinger` 与 `SensorService` 调用 `addFrozenStateChangeCallback` 仍返回 `-38`。
   - **缺口已确认（`2026-12-10`）**：内核 `binder.c` 已含 `BINDER_FREEZE`/`BINDER_GET_FROZEN_INFO`（commit `33bf1986f`），但缺 `BC_REQUEST_FREEZE_NOTIFICATION`/`BR_FROZEN_BINDER` 及 `binder_request_freeze_notification()`/`binder_freeze_notification_done()`（android13-5.15 中约 300 行、跨 `binder_proc`/`binder_thread` 结构体与 `BINDER_FREEZE` 路径）。`addFrozenStateChangeCallback` 因此返回 `-ENOSYS`。
   - 下一步：从 android13-5.15 回移植 freeze notification 至 4.19（中低优，非崩溃），需 CI 重编内核验证；不宜盲写未测补丁。
8. **少量非阻塞 `avc: denied` 收口（低优，`2026-12-10` 实测）**：
   - **已落地（`2026-12-10`，修正架构）**：avc 收口改放**设备 vendor sepolicy**（`trees/device/xiaomi/sdm845-common/sepolicy/vendor/`，自维护）：`hal_fingerprint_default.te`（`sysfs_rtc`/`vendor_sysfs_spss`）、`hal_health_default.te`（`vendor_soc_name_prop`）、新增 `hal_graphics_composer_default.te`（`vendor_dpps_prop`）、`vendor_init.te`（`xiaomiparts_perf_prop`/`xiaomiparts_pay_prop`）。原 `patches/system/sepolicy/0003` 把 vendor 类型 allow 误放 plat private，致 `plat_sepolicy.cil` 编译失败（`unknown type sysfs_wireless_supply`），已删除。**遗留（非阻塞）**：`system_suspend→sysfs_wireless_supply`（plat private 域 × vendor 类型，需把该 sysfs 类型改 product-public 或重标 genfs 才能表达）、`vendor_init→init_service_status_private_prop`（plat private 类型）暂缓。重编后验证 `logcat -b all | grep 'avc: denied'` 已收口组消失。
9. **OTA / `base-assets/boot.img` / Recovery 同步（发布收尾）**：
   - 云端 CI 构建（`release_mode != local_only`）已自动覆盖更新 `base-assets/boot.img`；仅本地手动编出新版本时需要手动替换 [`base-assets`](https://github.com/polaris-pixelos/builder/releases/tag/base-assets)（切勿删 tag）；
   - 当前包内暂不含第三方 `Updater` APK，待稳定后接入 Cloudflare R2 与在线 OTA（或评估开启 `persist.vendor.recovery_update=true` 同步 Recovery）。

### 1.2 已验证修复与待人工点按确认项
- **已由 `20261209-1425` 实机验证修复**：
  - **USB 文件传输（MTP）**：AIDL `android.hardware.usb-service.qti`（`usb_hal_version=20`）正常生效，实机文件传输（MTP）已恢复正常；
  - **`XiaomiParts` 基础 M3 迁移**：页面基础样式正常，剩余文案与卡片圆角/间距微调并入 1.1 第 5 项；
  - **基础特性**：`release-keys`、`Enforcing` 正常、`vendor.dolby.hardware.dms@2.0-service`、`zram0`、`BBR+FQ`、`use_freezer=true` 均正常。
- **待人工点按设置页与内核 CI 验证**：
  - [build-kernel.yml](../.github/workflows/build-kernel.yml)（移除 `enable_debug`/`kernel_localversion` 后）跑一轮 `artifact_only` + `bakasu` 构建：核对仅含 `polaris-*.dtb`（`c5d809953`）及 BakaSU 管理器识别（`CONFIG_KSU=y`）；
  - **刷机安全提醒**：替换 `base-assets/boot.img` 前**禁止**刷入旧 `boot.img` 打包的 `BakaSU-polaris-boot-*.img`，仅可在 Recovery 刷入 `BakaSU-polaris-*.zip`；
  - 人工点测 Phase 1A/1B（`XiaomiParts` 非永驻、`mlipay`/`soter` 默认 0 进程与开关、旁路供电磁贴、关闭开发者选项时「伪装」与「指纹支付」可见与搜索、`custom_strings` 中文无缺漏）；
  - 人工点测 Phase 2A（「设置 → 系统 → 设备性能与优化」预设切换、ZRAM 2G/3G/4G/LZ4/ZSTD 重启、PixelOS M3 分应用温控弹窗与搜索重置）与 Phase 3 杜比全景声音效切换。

### 1.3 本轮（`2026-12-10`）已落地修复批次（待 CI 重编刷机验证）
- **BakaSU 卡刷包签名校验失败**：根因为 nightly zip 仅 `zip -r9` 打包、**未签名**，ROM recovery 只认 releasekey 的 whole-file 签名。新增 `scripts/sign-zip.py`（复刻 `signapk -w` 格式，已用 ROM 包真实签名 + openssl 反向验证算法、测试密钥端到端签包验证），`build-kernel.yml` 加 `Sign Flasher Zip (releasekey)` 步骤复用 `SIGNING_KEYS_TAR_B64` secret。
- **XiaomiParts 开机 `ClassCastException`**：`display_color_settings.xml` 模式 `ListPreference` 补 `android:persistent="false"`，消除框架 String 覆盖 `DisplayColorUtils.putInt` 致 `restore()` `getInt` 崩溃（`BootCompletedReceiver`）。
- **HAL 崩溃三项 + avc 收口**：见 1.1 第 2/3/4/8 项（BT DFS 时钟表、FP 防护补丁**已回退**、NFC standby 关闭 + VEN 冷复位、设备 vendor sepolicy avc 收口）。
- **内核修复落地（自维护仓直接提交，非补丁）**：BT DFS 时钟表 + gcc-sdm845 fixup（kernel 仓 `b7d96c53b`）、NFC VEN 冷复位（`35afd3b16`）已推送 `kernel_xiaomi_sdm845@seventeen`；builder `kernel/polaris.env` `KERNEL_COMMIT` bump 至 `35afd3b16` 触发 Build Kernel CI。上游仓（`frameworks/base`、`system/sepolicy`、`hardware/xiaomi`）仍用 `patches/` 补丁形式。
- **开机全程日志与防恢复出厂**：`.cache/boot-full-20261210/`（logcat/dmesg/tombstone/dropbox/SF timestats/SDE+sched ftrace）；抓取前经 `device_config crashrecovery enable_rescue false` 关闭 RescueParty，避免复测崩溃循环触发恢复出厂。
- **SystemUI 导航栏 type-2019 崩溃循环（RescueParty 热重启触发源）**：`patches/frameworks/base/0003-SystemUI-retry-nav-bar-window-add-on-BadToken.patch`——`NavigationBar.onInit()` 的 singleton `TYPE_NAVIGATION_BAR`(2019) 窗口添加移入 `addBarWindow()`，`BadTokenException`（崩溃重启后旧实例窗口尚未被 WMS 回收）改为有界退避重试而非逃逸崩溃，`onViewDetached()` 取消重试（`git apply --check` 通过）。**遗留**：手势模式 bubblebar 标志下 Launcher 内置 taskbar 仍会与原生导航栏争抢同一 singleton 窗口（patch 0002 仅在 SystemUI 侧禁 taskbar），需后续在 Launcher/WM Shell 侧以 `SYSUI_STATE_NAVIGATION_BAR_DISABLED` 一致禁用；本补丁先止崩溃循环。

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
