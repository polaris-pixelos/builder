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
   - **`2026-12-12` 根因最终定位（新内核刷机后复测，`.cache/post-flash-20261212/`）**：硬件与内核**完全正常**，瓶颈是 **composer HAL 的硬件 vsync 注册失败后被永久latch**（详见下方 `c191502` 修复条目），SF 收不到硬件 vsync 时间戳，`VSyncPredictor` 学成 ~50 ms 周期并自我锁死 20 fps。（早前"HAL 把 commit-done 当 vsync 上报"的表述已被 strace 否定：HAL 稳态根本不发 WAIT_VBLANK，不存在把 commit 事件转成 vsync 的路径。）逐层证据：
     - **内核 retire fence 精确 60 Hz**：自编译 freestanding `vpoll`（`.cache/post-flash-20261212/vpoll.c`，ppoll sysfs 节点）实测 `/sys/class/drm/sde-crtc-0/retire_frame_event` **44/44 次间隔均为 1 个 vsync，均值 16.70 ms → 59.9 fps**；`measured_fps` 59.2。
     - **`vsync_event` 节点死寂**：同工具 poll `/sys/class/drm/sde-crtc-0/vsync_event` **3 次 500 ms 全超时**，且 `cat` 恒为 `VSYNC=0`。内核 `sde_evtlog` 证实 `sde_encoder_register_vblank_callback` **0 次调用**（`register_frame_event_callback` 9 次）→ `_sde_crtc_vblank_enable_no_lock` 从未执行 → `sde_crtc_vblank_cb` 未注册 → `sysfs_notify_dirent(vsync_event_sf)` 永不触发。
     - **HAL 从不请求 DRM vblank**：`strace -f -p <composer> -e ioctl,ppoll` 6 s 滑动期间 `DRM_IOCTL_MODE_ATOMIC` **141 次**、`DRM_IOCTL_WAIT_VBLANK` **0 次**；`SDM_EventThread` 仅 `ppoll(fd=/dev/dri/card0, POLLIN|POLLPRI|POLLERR)`，每次返回后紧跟 **2 次固定地址的 MODE_ATOMIC**（即 Perfetto 所见"每 present 3 次 commit"）。
     - **SF 侧后果**：Perfetto `addVsyncTimestamp` 仅 9–125 次、间隔 **50 ms（众数）/53–237 ms**，而内核 `encoder_vblank_callback` **391 次、间隔 17 ms**；SF `vsync in 46.4 ms`、`averageFrameDuration≈50 ms`、`sfSchedulingJankyFrames` 主导、`missedFrames≈73–100%`。曾观察到 `SurfaceFlinger: Enabling synthetic vsync`（收不到硬件 vsync 时的软件兜底）。
     - **已排除的假设（勿重走）**：① cpuset——把 SF+composer 全线程从 `system-background`(0-3) 移入 `foreground`(0-3,6-7) 后 P2P 仍 50 ms（116 帧），**无改善**（但 SF/composer 落在小核本身是可疑配置，可另行修）；② 闲鱼虚拟显示器 `rh_ka`——`am force-stop` 后 GPU client composition 从 190/190 降到 4/169（**该问题真实存在但只是叠加因素**），P2P 仍锁 50 ms；③ AD4 `mm-pp-dpps`——`stop ppd` 后仍 49.6 ms；④ `vendor.display.disable_skip_validate` / `idle_time=0` / `disable_dest_scaler` 均无效；⑤ GPU 算力——`averageRenderEngineTiming≈2.6 ms`、`sfLongGpuJankyFrames` 占比低；⑥ 刷新率投票——所有图层 `requestedFrameRate 0.00 Hz Default`，`renderRate 60 Hz`，无 20 Hz 投票。
     - **复现条件**：全新启动、无第三方 app 前台、launcher 滑动 / 快速 fling / 窗口动画（`am start` + HOME）**三种场景均 50 ms**，故为 ROM 固有缺陷而非 app 行为。
     - **好消息：display HAL 是自维护源码，不是 blob**。`sdm845.mk:142` 的 `hwcomposer.qcom` 属 `PRODUCT_PACKAGES`（源码编译），仓库 = `polaris-pixelos/hardware_qcom_display@seventeen`（manifests/polaris-17.xml:18，path `hardware/qcom-caf/sdm845/display`）。**可直接改源码修复**。已 clone 到 `.cache/hw_display`（sparse: `sdm/libs/core`、`sdm/libs/hwc2`、`libdrmutils`、`sdm/include`）。
     - **相关源码路径（已核对，均为标准 CAF 实现，无明显逻辑错误）**：
       - `sdm/libs/core/display_primary.cpp:82/90`：video mode 的 `event_list_` **含 `HWEvent::VSYNC`**（第一项）。
       - `sdm/libs/core/display_base.cpp:1090 SetVSyncState`：先 `hw_intf_->SetVSyncState()`；`hw_device_drm.cpp:1511` 该函数**直接 `return kErrorNotSupported`** → 必然回退到 `hw_events_intf_->SetEventState(VSYNC)` → `RegisterVSync()`。
       - `sdm/libs/core/drm/hw_events_drm.cpp:350 RegisterVSync()`：`drmWaitVBlank(fd, &vblank)`，type = `DRM_VBLANK_RELATIVE|DRM_VBLANK_EVENT|(crtc_index<<1)`，sequence=1；失败仅 `DLOGE("drmWaitVBlank failed with err %d")` 并返回 `kErrorResources`，**调用方 `Init()`/`SetEventState()` 忽略返回值照样置 `vsync_registered_=true`** → 静默失效。
       - `hw_events_drm.cpp:464 HandleVSync` → `drmHandleEvent` → `VSyncHandlerCallback` → `event_handler_->VSync(timestamp)`。
       - **附带发现（非本 bug）**：`DRMDisplayToken::crtc_index`（`libdrmutils/drm_interface.h:532`）**全仓库无任何赋值点**，恒为 0（`token_ = {}`）；对 primary(crtc 0) 恰好正确，但对 crtc 1 会错。
     - **内核侧支持完备**：`msm_drv.c:1847` driver_features 含 `DRIVER_HAVE_IRQ|DRIVER_ATOMIC|DRIVER_MODESET`，`.enable_vblank=msm_enable_vblank`；`drm_ioctl.c:656` 有 `DRM_IOCTL_WAIT_VBLANK`。故不是内核不支持。
     - **自写 ioctl 探测（`.cache/post-flash-20261212/vbltest{,2}.c`）**：以独立 fd（非 DRM master、无 lease）打开 `/dev/dri/card0` 发 `DRM_IOCTL_WAIT_VBLANK`(0xc018643a)，**6 种 type 全返回 `-EINVAL`**（含最简 query type=0）。**注意此结果不足以定罪 HAL**——`drm_vblank.c:1596` 用 `drm_lease_held()` 把 lease-relative index 转全局 pipe，非 master/无 lease 的 fd 会走到 `pipe >= num_crtcs` 而 EINVAL，属测试工具自身限制。**HAL 侧是否同样失败尚未取到直接证据**（composer 的 `libdisplaydebug` 有独立 log mask，不受 `persist.log.tag.SDM` 控制；开机日志抓不到 `SDM` tag 输出）。
     - **`2026-12-12` 决定性证据 + 修复已落地（display 仓 `c191502`）**：
       - **稳态 strace 铁证**：`strace -f -p <composer> -e raw=ioctl` 跨完整"灭屏→亮屏→解锁"（必然触发 `SetVSyncState(true)`）抓 12 s，ioctl 清单为 `0xc0306201`(binder)×416、`0xc01864ba`(MODE_ATOMIC)×203、`0xc03864bc`/`0xc01064bd`/`0xc00464be`(PROPBLOB/SETPROPERTY) 各 168、ADDFB2/PRIME_FD/GEM_CLOSE 各 15 —— **`0xc018643a`(WAIT_VBLANK) 出现 0 次**。即注册只在 `Init()` 尝试过唯一一次，此后**没有任何路径再调**。
       - **失败latch机制（代码可证）**：`Init()` L202 `RegisterVSync(); vsync_registered_=true;` 丢弃返回值；`SetEventState()` L231 条件 `vsync_enabled_ && !vsync_registered_` 因已被标 true 而永不重试；`HandleVSync()` L474 是唯一清 flag 的地方，但它只在 poll 收到 vblank 事件时才跑——注册失败就永远收不到。**首次失败即永久锁死整个 boot**。
       - **失败机制（最终定论：CRTC `inmodeset` 窗口，非"异步竞态"）**：全新 reboot 后**不做任何灭屏/亮屏**直接测，`vsync_event` 依旧 `VSYNC=0` 且 poll 全超时 → **失败发生在 `Init()`，不是重注册**（此前两种猜测均已作废）。真正的门是 `drm_crtc_vblank_off()`（`drm_vblank.c:1154`）：它**置 `vblank->inmodeset=1` 并额外 `atomic_inc(&vblank->refcount)`，注释明写"Prevent subsequent drm_vblank_get() from re-enabling"**，于是在 `drm_crtc_vblank_on()` 跑之前，任何 `drm_vblank_get` 都走 `drm_vblank.c:1001` 的 `refcount>1 && !enabled` 分支返回 **`-EINVAL`**。SDE 侧：`sde_crtc.c:3991` 在 `atomic_disable` 调 `vblank_off`，`sde_crtc.c:4125` 在 `atomic_enable` 且 **`!sde_crtc->enabled`** 时才调 `vblank_on`——HAL 在这个窗口内注册就必然失败，而旧代码把失败latch成成功，整个 boot 不再重试。CRTC 重新 enable 后 `inmodeset` 清零，故**有界重试 + 事件线程持续重试能够恢复**（这也是 `9cd0822` 自愈逻辑的必要性所在）。附带澄清：`sde_crtc_funcs`（`sde_crtc.c:6123`）确实没有 `.enable_vblank`，`__enable_vblank` 会 fall through 到 `msm_enable_vblank`，但那不是本 bug 的失败点。
       - **修复内容**（`sdm/libs/core/drm/hw_events_drm.cpp`）：① `Init()`/`SetEventState()`/`HandleVSync()` 三处均改为 `vsync_registered_ = (RegisterVSync() == kErrorNone)`，失败不再冒充成功；② `RegisterVSync()` 对 `-EINVAL` 做**有界重试 5×2 ms**覆盖 CRTC `inmodeset` 窗口，**每次重试重置 `request.type`**（`drmWaitVBlank` 每次调用会清掉 `DRM_VBLANK_RELATIVE`，见 libdrm `xf86drm.c:2039`）；③ 失败日志打出 `fd`/`crtc_index`/`strerror(errno)`，不再静默。已用 clang `-fsyntax-only` 校验新逻辑、括号配平校验全文件。
       - **补强（display 仓 `9cd0822`）**：只"不冒充成功"还不够——事件线程 `Sys::poll_(..., -1)` **无限阻塞**，而唯一重试点 `HandleVSync` 需要 vblank 事件才会跑；注册失败恰恰意味着没有该事件，于是**永远不会重试**。故改为：**当 `vsync_enabled_ && !vsync_registered_` 时用 100 ms 超时 poll**，超时即重试注册（自愈）；正常路径仍无限阻塞、行为不变。锁序已核对无倒置（重试只取 `vsync_mutex_` 且在进入事件分发前释放；事件分发是 `hw_events_mutex_`→`vsync_mutex_`）。新逻辑经 clang `-fsyntax-only` 校验。
       - **验证中**：display HAL 随 ROM 编译（不在 kernel CI），已 dispatch ROM build **48921674212**（`variant=user`、`installclean=false`）。**已按时间戳核实三个 display 提交确在本次构建内**：最后一次推送 `0adf2f1` 于 `03:13:55Z`，而 Sync 步骤 `03:14:28Z→03:16:51Z` 才执行（Build 步骤 `03:16:51Z` 起），且远端 `hardware_qcom_display@seventeen` HEAD = `0adf2f1`、`kernel_xiaomi_sdm845@seventeen` HEAD = `b6f61b051`（DFS 诊断）。**修复前基线已锁定（同一设备、未修复的 12-11 nightly，`.cache/post-flash-20261212/baseline-p2p.txt`）**：`averageFrameDuration = 51.622 ms`，P2P 非零档 **`{50ms:118, 54ms:2, 106ms:1, 110ms:183, 114ms:2, 130ms:32}`**，**16ms+17ms 帧数 = 0**（完全没有正常节奏的帧）；`missedFrames == totalFrames`（80/80）；`vsync_event` 恒 `VSYNC=0`。刷机后判据：`averageFrameDuration` → **~16.7 ms**、P2P 众数落在 **16–17 ms**、`missedFrames` 大幅下降；logcat `SDM` 出现 `vsync registered after N retries`（或无错误）；`vsync_event` 开始按 60 Hz 通知。验证脚本已 staged 到设备 `/data/local/tmp/verify-display.sh`（一并输出 SF 帧统计、`vsync_event`、`dmesg | grep clk-dfs`、SDM vsync 日志），刷机后直接跑即可对比。
       - **`2026-12-12` 交付方式已按用户意图定稿：ROM 保持纯净，BakaSU 只由内核 CI 提供（`94daeb3` 回退）**。曾一度把 SU 注入加进 ROM 侧（`3a71fbb`/`39a5e30`/`4d76005`/`67f4c8d`），**方向理解有误，已全部回退**，`scripts/build.sh` 与 `build-rom.yml` 恢复到 `5d1f87a` 状态（零 SU 引用，`su_type` 输入亦移除）。正确分工：`build-kernel.yml` 负责注入 BakaSU 驱动 + manual hook 并产出 `BakaSU-polaris-nightly.zip` / `boot-nightly.img`；ROM 只出纯净包。
         - **两者不冲突，已验证**：BakaSU zip 是 AnyKernel 式安装器（`kernel-new` + `tools/magiskboot`），其 `update-binary` 会 **dd 出当前 boot 分区 → `magiskboot unpack` → 换入 `kernel-new` → `repack` 回写**，即它修补的是"设备上现有的 boot"，不依赖 ROM 是否带 root。故刷机顺序为：**先刷纯净 ROM zip，再刷 BakaSU zip**（或 fastboot 刷 `boot-nightly.img`）。
         - 顺带留存两条仍然有效的通用坑（对内核 CI 同样适用）：① BakaSU `kernel/Kconfig` 里只有 `CONFIG_KSU` 是 `default y`，`KSU_MANUAL_HOOK` 与三个 auto-hook **无 default**，必须显式打开，否则"有驱动但 hook 不生效"；② `AndroidKernel.mk:158` 的 `$(KERNEL_CONFIG)` 规则**只依赖 `$(KERNEL_OUT)` 目录、不依赖 defconfig**，故 `installclean=false` + 还原 `out/` 缓存时，改 defconfig 不会触发重配，需主动删缓存 `.config` 与 `Image*`。
       - **CI 配额约束（12-12 踩坑）**：GCP 项目硬配额 **`CPUS_ALL_REGIONS` = 12 核（global）**，`gcp-c3d-30-highmem-spot` 等 >12 核机型会在建 VM 时直接失败（`Quota 'CPUS_ALL_REGIONS' exceeded`，非 spot 容量问题，重试无用）；须用 **`gcp-n2-12-ondemand`**（`n2-custom-12-81920`，与上次成功 run 一致）。另 `build-rom.yml` 无 `preflight` 输入，传未知输入会 422。
       - **`2026-12-12` 内核侧全面审计：已无值得修的问题**。整 boot dmesg 仅 ~20 条 error/fail，去重后全部低优或良性：`[ELUS] elliptic_data_write: Failed write to DSP` ×7（伴 `afe_callback cmd=0x100ef error=0x3`，即 **ADSP 侧不支持该超声波命令**，属固件能力缺失而非内核 bug；集中在 2 秒内、不刷屏，`techpack/audio/dsp/elliptic/` 由 `dsp/Kbuild:150-154` 无条件编入，改动收益低风险高，**判定不修**）；`snd_pcm_hw_constraint_integer failed` ×3；`dsi_ctrl_dma_cmd_wait_for_done: Command transfer failed` ×2（灭屏时正常）；`libprocessgroup cgroup.kill` ×1。**零** panic / swiotlb / list_add / RCU stall / wdsp bind 失败，`cpe_intl` fallback 本次 0 条。优化项复核均已生效：**BBR**（`tcp_congestion_control=bbr`）、**LRU_GEN**（`enabled=0x0003`）、**NTSYNC**（`/dev/ntsync` 存在）、双簇 `schedutil`。
       - **交付澄清（重要）**：**vsync/帧率修复在 display HAL（`hardware_qcom_display`），只随 ROM 走；单刷 BakaSU 内核不会改善帧率**。且 `/vendor` 是 EROFS 只读 + user 构建（`ro.debuggable=0`），**无法热替换 HAL 库**做快速验证，故帧率必须等 ROM 包。内核 CI 本次产出 = BakaSU + NFC/panic 修复 + BT `clk-dfs` 诊断（pin 已 bump 到 `b6f61b051`）。
       - **内核侧现状（12-12 复核，设备仍跑 12-11 nightly）**：`wcd-dsp-mgr ... bound spi0.0` **bind 成功**（DMA masking 修复生效），dmesg 零 `swiotlb: coherent`/`list_add`/`BUG:`/RCU stall，uptime 53 min 稳定 → **panic 与 NFC 两处内核修复持续有效**。当前设备内核 `4.19.325-BakaSU-polaris-nightly`，KernelSU `v4.2.0-rc3`（driver 35307）在位。**尚未刷入任何 12-12 新产物**。
       - **注意**：`setprop ctl.restart vendor.hwcomposer-2-3` 会连带 SF+system_server 崩溃并整机重启（实测），改 `vendor.display.*` 属性后须整机 reboot 验证。
2. **蓝牙 HAL 3.2 Mbps 初始化失败循环（高优，`2026-12-10` 复现）**：
   - 现状：`sys.init.updatable_crashing=1`、`sys.init.updatable_crashing_process_name=vendor.bluetooth-1-0-qti`，`Bluetooth` 崩溃 4 次后停在 `State: OFF`；`SocInit: Chipset Version (0x40a12224)` 后切换 `userial_vendor_set_baud: 17` 立即报 `ReadNewHciEvent: Got an invalid proto byte: 248`，`hci_hal_impl_android.cc:103` `SIGABRT`。
   - 根因已定位（`2026-12-10`）：内核 `clk-rcg2.c` DFS 频率表重建硬编码 `MAX_PERF_LEVEL=8`，截掉 SDM845 v2 硬件 DFS 第 9–15 档（96–128 MHz），BT UART `qupv3_wrap0_s6` 请求 102.4 MHz（3.2 Mbps × 32 过采样）只能落到 80 MHz/div1，实际线速 2.5 Mbps（-21.9%）→ `0xF8` 坏字节 → HAL 循环崩溃。非 vendor 配置可修（HAL 波特率档位 17 硬编码，无上限属性；DT assigned-clock 在 DFS 模式下无效）。完整分析、两枚内核补丁 diff 与验证步骤见 [kernel-polaris.md §1.7](kernel-polaris.md)。
   - 已落地：直接提交 kernel 仓 `b7d96c53b`（`clk-rcg2.c` DFS 表按硬件档数重建 + `gcc-sdm845.c` DFS 注册后重放 v2 fixup），builder `KERNEL_COMMIT` 已 bump 至 `35afd3b16`。重编内核刷机后验证 `userial_vendor_set_baud: 17` 无 `invalid proto byte`、`dumpsys bluetooth_manager` `State: ON`、`gcc_qupv3_wrap0_s6_clk` 速率 102400000。
   - **`2026-12-11` 复测进展（Build #12 内核已含 `b7d96c53b`）**：
     - **vendor HAL 日志其实直接进 logcat**（tag `vendor.qti.bluetooth@1.0-{uart_transport,patch_dl_manager,power_manager,ibs_handler}` + 内核 `bt_ioctl`），无需 uart console；此前"不进 logcat"结论作废。抓法：`svc bluetooth enable; logcat -b all -d | grep -E 'vendor.qti.bluetooth|bt_ioctl'`。
     - **`0xF8` 坏字节已消**：SocInit → Product 0x0a / SOC 0x40010214 / Chipset 0x40a12224（cherokee）→ `userial_vendor_set_baud: 17` → `SetBaudRate: in BOTHER` → `Current Baudrate = 3200000` 全部成功，随后 `ReadNewHciEvent: Got FD, responding with FC`（3.2 Mbps 下首个有效 HCI 事件，说明 DFS 修复让线速正确了）。
     - **新失败点**：`Got FD/FC` 之后 vendor HAL 静默 ~2.7s 无任何日志，framework `hci_hal_impl_android.cc:103 waitForInitialization: Can't start HAL` SIGABRT。疑点：cherokee 的 patch/NVM 下载段（`PatchVerReq: rsp[CMD_RSP_OFFSET]=0 rsp[RSP_TYPE_OFFSET]=2` 后直接跳 Chipset Version，未见 patch 下载日志）或 IBS 握手停摆。下一步：设备回连后抓完整 `vendor.qti.bluetooth` 序列 + `persist.vendor.bt.*` 日志开关（`persist.vendor.service.bt.pts.debug`/`vendor.bt.pts.log`），并核对 `/vendor/bt_firmware` cherokee patch 文件（`crbtfw*.tlv`/`crnv*.bin`）与 SoC 版本 0x40010214 匹配。
   - **`2026-12-12` 复测纠正（重要：上条"`0xF8` 已消"结论作废）**：新内核（含 `b7d96c53b`）刷机后现场 `svc bluetooth disable/enable` 重抓完整序列，**`0xF8` 依旧出现**：
     - `InitTransport @2400 → @115200 → HW flow control enabled` → `SocInit` → Product `0x0a` / Patch `0x0001` / ROM `0x0201` / SOC `0x40010214` / Chipset `0x40a12224`（cherokee）→ `userial_vendor_set_baud: 17` → `SetBaudRate: in BOTHER` → `Current Baudrate = 3200000` → **`ReadNewHciEvent: Got an invalid proto byte: 248`**（09:25:39.980）→ 3.4 s 后 `hci_hal_impl_android.cc:103 Can't start HAL` SIGABRT。
     - 12-11 那次"收到 FD/FC"是**偶发**，非修复生效；DFS 表补全**不足以**解决 3.2 Mbps 采样。整夜崩溃循环：23:25:22→23:25:50 **28 s 内 4 次** SIGABRT，`/data/tombstones` 50 个槽位全满，`persist.vendor.bluetooth.crash.reasons` 记录到 12-12 09:01。
     - **`2026-12-12` 再次复测（开 snoop/soclog 后，`.cache/post-flash-20261212/bt-snoop.txt`）**：失败点比之前更精确——vendor 自报 **`Primary Reason for SoC Crash: SOC init failed during patch downloading`** + `data_handler: Killing daemon to recover as firmware download is stuck`，即**卡在 patch 下载段**，非单纯 FD/FC 之后。时序铁证：`10:57:59.504 userial_vendor_set_baud: 17` → `.516 Current Baudrate = 3200000` → **同一毫秒 `.516 invalid proto byte: 248`**。`0xF8 = 0b11111000` 是典型**波特率不匹配的采样错位**图样（非随机噪声），支持"高速档时钟不准"方向。已确认 `b7d96c53b` **确在已刷内核内**（`git merge-base --is-ancestor` 通过，`clk-rcg2.c:48 MAX_PERF_LEVEL=16`），故**该补丁不足以解决**。另核对固件齐全且与 SoC 匹配：SOC `0x40010214`/Chipset `0x40a12224` = cherokee v2.1 → `crbtfw21.tlv`(222988 B)/`crnv21.bin`(4591 B) 均存在。**新怀疑点（待验）**：`clk_rcg2_dfs_populate_freq_table` 的循环在**首个非递增 rate 处 break**（`freq_tbl[i].freq <= freq_tbl[i-1].freq`），若硬件 DFS 槽位并非严格单调，会**提前截断**表而丢掉 102.4 MHz 档——需实读各槽位 rate 验证（当前内核无 `CONFIG_DEBUG_FS`，`/sys/kernel/debug/clk` 不可用；建议 CI 临时开 DEBUG_FS 或在该函数加 `pr_info` 打印每档 freq）。
     - **已加诊断（kernel 仓 `b6f61b051`）**：在 `clk_rcg2_dfs_populate_freq_table` 逐档 `pr_info` 打印 `freq/pre_div/src/m/n` 与停止原因，**仅对 `gcc_qupv3_wrap0_s6_clk_src` 生效**（其他 QUPv3 RCG 保持安静）。因 polaris defconfig 里 `CONFIG_DEBUG_FS`/`CONFIG_DYNAMIC_DEBUG` 均未开，这是拿到真实 DFS 档位的唯一途径。刷机后看 `dmesg | grep clk-dfs` 即可判定：若表在 102.4 MHz 之前被截断→确认"非递增提前 break"假设；若含 102.4 MHz 而仍 0xF8→问题不在 DFS 表，应转查 GENi 采样/过采样配置或 patch 下载协议。**注意 ROM 是内联编内核**（`BoardConfigCommon.mk:39 TARGET_KERNEL_SOURCE := kernel/xiaomi/sdm845`，manifest revision=seventeen HEAD），故 ROM 构建会带上该诊断，无需单独 kernel CI。
     - **`2026-12-12` 离线把"需要哪一档"算死了，刷机后只需比对 dmesg**：`msm_geni_serial.c:104` `UART_OVERSAMPLING=32`，`:2694` `desired_clk_rate = baud * 32` → 3.2 Mbps 需要 **102,400,000 Hz**。`get_clk_cfg()`（`:2660` 附近）在 `root_freq[] = {7372800, 14745600, 19200000, 29491200, 32000000, 48000000, 64000000, 80000000, 96000000, 100000000, 102400000, 112000000, 120000000, 128000000}` 里找**第一个 ≥ 需求且能整除需求**的档：`102400000 % 102400000 == 0` → **只有 102.4 MHz 这一档可用**（96/100 MHz 都小于需求，112/120/128 不能整除）。故只要 DFS 表在 102.4 MHz 之前被截断，`qcom_find_freq()` 就取不到该档，实际输出频率偏低 → 32× 过采样错位 → `0xF8`。判据：刷机后 `dmesg | grep clk-dfs` 应看到 `gcc_qupv3_wrap0_s6_clk_src` 逐档 freq，**必须出现 `freq 102400000`**；若 `stops at slot N` 早于该档，即证实"首个非递增 rate 处 break"把高档截掉了，改为跳过 0 档并继续扫描（而非 break）即可。
     - 结论：`MAX_PERF_LEVEL` 修复方向正确但**未真正让 `qupv3_wrap0_s6` 输出 102.4 MHz**（或 32× 过采样假设本身有误）。下一步须实测该 clk 的真实速率（`/sys/kernel/debug/clk/...` 需 `CONFIG_DEBUG_FS`，当前内核未开 → 改用 `clk_summary` 替代手段或在 CI 内核临时开 DEBUG_FS），并核对 cherokee patch/NVM（`/vendor/bt_firmware` `crbtfw*.tlv`/`crnv*.bin`）与 SOC `0x40010214` 是否匹配。**降级验证法**：让 HAL 停在 115200 或 2 Mbps 档看是否稳定，以确认是否纯高速采样问题。
3. **指纹 HAL 启动崩溃及 `persist.vendor.sys.fp.vendor=none`（高优，`2026-12-10` 复现）**：
   - 现状：`pid 1496 (vendor.fingerprint-default)` 在 `FingerprintStartUserClient` 触发 `SIGSEGV`（`fault addr 0xc0`，`mDevice == nullptr`），`HAL deaths since last reboot: 1`，`persist.vendor.sys.fp.vendor` 仍为 `none`；且存在 `hal_fingerprint_default` 访问 `sysfs_rtc` 与 `vendor_sysfs_spss` 的 `avc: denied`。
   - **根因已定位（`2026-12-10`）**：SIGSEGV 非 SELinux 拒绝所致。`fpc1020` 内核 probe 正常、`fpcpol` TA 加载后约 100 ms 即卸载，fpc blob 在 hwid/OTP 阶段失败 → `mDevice==nullptr`；`hardware/xiaomi` `Fingerprint::createSession()` 无空指针防护，`Session::Session()` 立即 `mDevice->set_active_group()`（偏移 `0xc0`）→ 崩溃。`sysfs_rtc`/`vendor_sysfs_spss` 拒绝是 blob 平台枚举噪声（非崩溃因）。
   - **防护补丁已回退（`2026-12-11`）**：曾加 `hardware/xiaomi` `createSession()` 空指针防护（`mDevice` 空时返回 `EX_ILLEGAL_STATE`），实测**更糟**——framework `FingerprintStartUserClient.startHalOperation` 未捕获该异常 → system_server `FATAL EXCEPTION IN SYSTEM PROCESS: FingerprintHandler` 崩溃循环（每 ~14s 一次），**开机进不了桌面**。打补丁前 HAL 是 SIGSEGV，framework 能优雅处理 HAL death（`HAL deaths: 1`）正常进桌面。故已删除该补丁，恢复原厂行为（HAL 崩溃 > 抛异常）。**遗留**：FP blob open 失败本体（hwid/OTP）未解；HAL 崩溃循环仍产生 tombstone churn 但不阻塞开机。
   - 保留：设备 vendor sepolicy `hal_fingerprint_default.te` 补 `sysfs_rtc`/`vendor_sysfs_spss` 只读（清 FP avc 噪声，与崩溃无关）。
   - **`2026-12-11` 源码级排查进展（HAL 开路径已理清，本体仍需真机 strace）**：
     - HAL 开路径（`hardware/xiaomi` lineage-24.0 `aidl/fingerprint/Fingerprint.cpp`）：构造函数遍历 `kModules={fortsense,fpc,fpc_fod,goodix,...}`，`openFingerprintHal()`→`hw_get_module_by_class`→`fingerprint_open`（闭源 `fingerprint.fpc.sdm845.so`）。**全部失败才设 `fp.vendor=none`**；polaris 用 `fpc`（`persist.vendor.fingerprint.type=rear`，DT `fpc,fpc1020` irq=tlmm121）。
     - 内核侧正常：`fpc1020_tee.c` probe ok、`device_prepare` 上电（`vdd_ana` 用 dummy regulator——polaris DT **无 `vdd_ana-supply`**，与 dipper 一致，非缺陷）、`hw_reset` 后 `IRQ after reset 0`、`fpcpol` TA 经 QSEECOM 加载成功（`App with id 2 now loaded`）。**TA 加载后 ~85–100ms 即 `disabled vdd_ana` 卸载** = 闭源 blob 在 hwid/OTP 校验失败后主动关电放弃。
     - `fpcpol.mdt/.bXX` 来自 **modem 分区** `/vendor/firmware_mnt/image/`（fstab 挂载，非 proprietary-files），TA 本体存在且能加载，排除"缺 TA"。
     - **`2026-12-12` 真机根因最终定位（推翻上文 hwid/OTP 假设，精确到 SCM 调用）**：开 `persist.log.tag.fpc_tac=V` + `fpc_fingerprint_hal=V` 后重启 HAL，拿到完整失败链：
       ```
       fpc_fingerprint_hal: fpc_hal_open
       fpc_tac: fpc_hw_resource_init OK          ← 上电/复位正常
       fpc1020: IRQ after reset 0
       QSEECOM: qseecom_load_app: App (fpcpol) does'nt exist, loading apps for first time
       scm_call failed: func id 0x72000101, ret: -2, syscall returns: 0xffffffffffffffff, 0x0, 0x0
       QSEECOM: qseecom_load_app: scm_call to load app failed
       QSEECOM: qseecom_ioctl: failed load_app request: -22
       fpc_tac: fpc_tac_open start_app failed: -1   ← 失败点在此
       fpc_fingerprint_hal: fpc_hal_open failed
       ```
       `0x72000101` = TZ app load（`SCM_SVC_TZSCHEDULER`/`QSEOS_APP_START_COMMAND`）。**`ret=-2` 已解码 = `SCM_EINVAL_ARG`（`drivers/soc/qcom/scm.c:26`，"参数无效"），经 `scm_remap_error()` 映射为 `-EINVAL`**；`desc.ret[0]=0xffffffffffffffff` 是 TZ 侧返回值。**故不是"加载配额/防重放限制"**（该猜测已作废），而是 **TZ 认为传入参数（最可能是 TA 镜像的物理地址/长度）无效**。失败在 TZ 拒绝加载 TA，不是 hwid/OTP 校验、不是 SELinux、不是缺固件。
       - 调用链已核对：`qseecom_load_app`（`drivers/misc/qseecom.c:2907`）→ `qseecom_scm_call` → `qseecom_scm_call2` → `__qseecom_scm_call2_locked` → `scm_call2`；`load_req_64bit.phy_addr = (uint64_t)pa` 来自 `qseecom_vaddr_map()`。**注意 `qsee_version=0x1400000`** 走 64 位分支。
       - 开机日志中的 `qseecom_register_heap_shmbridge: Could not get heap 26 info: No shmbridge created` 经查为**良性**（`qseecom.c:9607` 该分支 `return 0`），非失败因。
     - **时序规律（多次 reboot 复现；是现象，非"配额"——见上文 EINVAL_ARG）**：每次 boot **前 2 次 `fpcpol` 加载成功，第 3 次起恒失败**：
       - 开机 ~8.4 s 第 1 次 → `App with id 2 (fpcpol) now loaded` ✅ → ~130 ms 后 `__qseecom_unload_app: App (2) is unloaded`（blob 主动释放）
       - 开机 ~20.0 s 第 2 次 → `App with id 3 now loaded` ✅ → ~65 ms 后 unload
       - **此后任何一次（HAL 重启 / FP 服务重连）→ `scm_call ret=-2 (SCM_EINVAL_ARG)` 恒失败，直到下次 reboot**。疑与前两次 load/unload 后 **ION/dma-buf 物理地址或 cache 状态未正确复位**有关（`qseecom_vaddr_map` + `qseecom_dmabuf_cache_operations`），而非 TZ 计数限制。
       - 全新 reboot 后前 2 次仍成功，证明**不是 TA 文件损坏或签名不符**（`fpcpol.mdt` 7004 B 与 `fpcdip.mdt` 同尺寸，`.b00`–`.b07` 齐全，2020-12-28 原厂时间戳）。
     - **两次成功后 blob 仍放弃**：TA load 成功 → 创建 `uinput-fpc` input 设备 → **~70–130 ms 后 `disabled vdd_ana` + `Dropping the link to regulator.0`**，`fp.vendor` 最终仍为 `none`。说明**即便 TA 加载成功，blob 在后续握手/校验中仍失败**（这一段才是原 hwid/OTP 猜测可能成立的地方，但日志未打出细节）。
     - **纠正两条旧结论**：① **`/dev/fpc1020` 本就不存在**——`techpack/xiaomi-sdm845/fingerprint/fpc_tee/fpc1020_tee.c`（`CONFIG_FINGERPRINT_FPC_TEE=y`，polaris.config:8）**不含任何 `device_create`/`misc_register`/`input_register`**，只提供 sysfs + IRQ；字符设备节点不是该驱动的职责。② blob 也**不开 `/dev/fpc1020`**：`strings fingerprint.fpc.sdm845.so` 只有 `/dev/uinput`、`/dev/ion`、`/data/vendor/fpc/user.db`、`/data/vendor/fpc_tpl/error_log`，TA 通信走 **`/dev/qseecom` ioctl**。故"strace `/dev/fpc1020`"的原计划无效。
     - **附带事实**：`/mnt/vendor/persist/fpc` **不存在**；`/data/vendor/fpc/` 存在但**空**（无 `user.db`）；`/data/vendor/fpc_tpl/` 不存在。首次开机无校准数据属正常（未录入指纹），但需确认 blob 是否要求该目录预先存在。
     - **strace 实测 ioctl 序列（已完成，`.cache/post-flash-20261212/`）**：`strace -f -e trace=ioctl,openat /vendor/bin/hw/android.hardware.biometrics.fingerprint-service.xiaomi` 抓到——
       ```
       openat("/dev/qseecom", O_RDWR) = 7
       ioctl(7, _IOC(R|W, 0x97, 0xa, 0x4),  ...) = 0        # GET_QSEE_VERSION ok
       ioctl(7, _IOC(R|W, 0x97, 0xf, 0x48), ...) = 0        # ok
       ioctl(18,_IOC(R|W, 0x49, 0x0, 0x20), ...) = 0        # ION alloc ok
       ioctl(18,_IOC(R|W, 0x49, 0x2, 0x8),  ...) = 0        # ION map ok
       ioctl(7, _IOC(R|W, 0x97, 0x7, 0x54), ...) = -1 EINVAL  # ← LOAD_APP 失败
       ioctl(18,_IOC(R|W, 0x49, 0x1, 0x4),  ...) = 0        # ION free
       ```
       **ION 分配/映射全部成功，唯一失败是 `QSEECOM_IOCTL_LOAD_APP_REQ`（magic 0x97 nr 7）**，与 dmesg 的 `scm_call ret=-2` 完全对应。**HAL 是 32 位进程**（size `0x54`=84 B = `compat_qseecom_load_img_req`），但已核对该 compat 结构与原生 `qseecom_load_img_req` **字段与尺寸完全一致**（`mdt_len/img_len/ifd_data_fd/img_name[64]/app_arch/app_id`），**故不是 compat 结构错配**。
     - **已排除：TA 架构与 cmnlib 缺失**。`fpcpol.mdt` ELF header = `7f 45 4c 46 01 ... 03 00 28 00` → **class=01(ELFCLASS32)、machine=0x28(ARM)**，与 32 位 HAL 匹配（`cmnlib.mdt` 头完全相同）；`/vendor/firmware_mnt/image/` 下 **`cmnlib` 与 `cmnlib64` 的 `.mdt`+`.b00`–`.b05` 均齐全**。故 `app_arch`/cmnlib 路径不是失败因。
     - **下一步（明确、可执行）**：① 在自维护内核 `qseecom_load_app` 的 SCM 调用前加 `pr_err` 打出 `mdt_len/img_len/phy_addr/app_arch`，**对比成功的前 2 次与失败的第 3 次**，定位哪个参数变了（重点 `qseecom_vaddr_map` 返回的 `pa` 是否仍落在 TZ 可访问的 `qseecom_ta_region`/`qseecom_region@0x8ab00000` 内，以及 `qseecom_dmabuf_cache_operations(CLEAN)` 是否生效）。② 抓 TA load **成功**那次的后续 qseecom ioctl（`send_mod_req` 等）看 blob 为何在 70–130 ms 后主动关电放弃。③ 建 `/data/vendor/fpc_tpl/` 目录让 blob 能写 `error_log` 拿内部错误码。**注意**：每次实验后必须 reboot 才能恢复前 2 次加载机会；`strace` 直接启动的 HAL 进程与 init 启动的实例不同，需 attach live pid 或让 init 重启后再抓。
4. **NXP NFC 开机写失败与 HAL 崩溃（中优，`2026-12-10` 复现）**：
   - 现状：开机阶段 `nq-nci 1-0028` 连续打印 `nfc_write: failed to write -107`，`android.hardware.nfc-service.nxp`（`pid 701` / `3585`）`SIGABRT` 重启后才达到 `nfc.initialized=true`、`mState=on`，但 `nfc.core_reset_ntf_count` 仍为 `0`。
   - **根因已定位（`2026-12-10`）**：`-107=-ENOTCONN` 是 GENi I2C 从机 NACK（`i2c-qcom-geni.c` `I2C_NACK` 映射），NFCC 开机处于 standby。`nfcc_reboot()` 跨热重启保持 VEN 高电平 + `NXP_CORE_STANDBY={2F,00,01,01}` 使能 → 上一会话 standby 状态锁存 → 首个 `CORE_RESET` 被 NACK → 6 次重试→DL 模式失败→`SIGABRT`。缺 regulator 的 probe 消息为可选 DT 路径（与原厂一致，非真因）。
   - 已落地：`libnfc-nxp.conf` `NXP_CORE_STANDBY` 改 `{2F,00,01,00}` 关 standby（ROM 侧主修复）+ 调试日志；内核 VEN 冷复位直接提交 kernel 仓 `35afd3b16`（`NFC_POWER_ON` 时 VEN 已高且 eSE 未保持则强制低→高冷复位）。
   - **`2026-12-11` 根因最终定位 + 修复已落地（kernel `b2200fbd6`）**：用自编译 aarch64 char-dev 工具（`nfcctl`，ioctl `NFC_SET_PWR` + 直写 `/dev/nq-nci`）做受控实验证实——
     - HAL 完整初始化会把 NFCC 武装进 **NCI auto-standby**（`NXP_CORE_CONF_EXTN` 的 `A009=0x0190`=400ms 超时；`NXP_CORE_STANDBY={2F,00,01,xx}` 是**死配置**，HAL 从不发 `2F0001xx`，trace 实证）。standby 中 NFCC NACK 下一条 I2C 写，但**该 NACK 的地址相位本身即唤醒 NFCC**，~10ms 后重试即 ACK。
     - **决定性对照**：HAL 武装 standby 后停 HAL，单次写 `CORE_RESET` → `-EIO` + 1 次 NACK（失败）；3×10ms 重试写 → 首次即成功（`40 00 03 00 10 01` CORE_RESET_RSP，0 NACK）。
     - **真根因**：我们的 `nfc_write()` 单次 `i2c_master_send` 失败即返回 `-EIO`；可用 Lineage/ducky 内核有 `MAX_RETRY_COUNT`(3)×10ms 重试循环。单次放弃 → HAL 烧完 6 次 `write_unlocked` 重试 → 走 FW 下载恢复路径，但该路径**芯片误识别为 PN81T、找不存在的 `libpn557_fw.so`**（实际 PN553，只有 `libpn553_fw.so`）→ 恢复失败 → `core_reset_ntf_count=0`、无 RF discovery、NFC 假死（`mState=on` 但解锁后无任何 polling）。
     - **修复**：`nfc_write()` 恢复 3×10ms 重试循环（对齐可用内核），让 standby 唤醒透明完成。VEN 冷复位补丁 `35afd3b16` 保留（仅处理跨热重启 VEN 锁存，与运行时 standby 重试互补）。`NXP_CORE_STANDBY` conf 改动无效但无害，可后续清理。
     - **`2026-12-12` 刷机后验证：修复生效 ✅**（新内核 `4.19.325-BakaSU-polaris-nightly`）：
       - 内核 `retry 0/1/2` 日志确认补丁在跑。**冷开机阶段（25.17–26.21 s）3×10 ms 仍不够**（连续 `failed to write after 3 retries`，NFCC 上电初期唤醒更慢），但随后即恢复为**只 `retry 0` 一次即成功**（27.46 s / 29.58 s / HAL 重启后 1367–1372 s 均如此）——与实验室预测一致。
       - **HAL 重启后 NCI 全链路正常**：`2003020152`→`4003050001520104`（CORE_INIT_RSP）、**`21030B05…`→`41030100`（RF_DISCOVER_MAP 成功）**、`21060100`→`41060100`（RF_DISCOVER 成功）、`2002…` 系列 CORE_SET_CONFIG 全 `4002020000`（OK）。**无 `write_unlocked failed`、无 SIGABRT、无 FW 下载恢复路径**（芯片误识别 PN81T 问题不再触发）。
       - **`nfc.core_reset_ntf_count` 仍为 `0` 属计数器语义**（HAL 走 CORE_INIT 而非 CORE_RESET 通知），**不能作为失败判据**；判据应改为 `NxpNciX 2103`/`2106` 有成功 RSP。
       - **遗留小改进（低优）**：冷开机首轮重试窗口可加长（如 5×20 ms 或首次失败后先 `pwr` 冷复位），消除开机那 1 秒的 `after 3 retries` 噪声；当前已能自愈，不阻塞功能。实机读卡待用户日常使用确认。
   - **附带发现（非阻塞）**：HAL 把 PN553 误识别为 PN81T（`processChipType Wrong msg_len. Setting Default ChipType pn80T` → `Product : PN81T`），导致 FW 下载路径找 `libpn557_fw.so` 失败。重试修复后 standby 不再触发该恢复路径，故此误识别暂不影响功能；若后续需 FW 下载（如固件升级）再修芯片识别。
5. **`XiaomiParts` 与设置 UI 原生化精简打磨（中优，`2026-12-10` 真机实测新提需求；代码已落地，待上机目测）**：
   - 总体评估：全部 `XiaomiParts` 入口（系统、安全与隐私→更多安全与隐私、声音与振动、显示、电池/快捷磁贴）布局分布合理，整体可用，需按“无缝融入 Pixel 原生设置、浑然一体感”目标做细节打磨：
   - **全量检查入口与内部项命名、说明及图标取舍**：优先精简 [strings.xml](../trees/device/xiaomi/sdm845-common/parts/res/values-zh-rCN/strings.xml) 中 `perf_hub_title`（「设备性能与优化」）与 `perf_hub_summary`（「内核调度预设、RAM Plus (ZRAM) 与分应用温控配置」，英文亦同步优化），同步核对杜比/色彩/指纹支付等入口及子项命名与说明，将副标题控制到单行以内；**统一规划图标取舍**（一级/入口项与子项哪里需要图标、哪里遵循原生二级子页无图标规范，避免多余或风格割裂的图标）；
   - **统一设置卡片上下圆角与分组间距**：排查 `XiaomiParts` 6 个 XML/Fragment 及相关自定义设置页中上下卡片边框圆角不统一、块与块之间缺少间距的问题，按 PixelOS 17 / Pixel 原生 M3 Expressive 卡片容器规范补齐分组与间隔。
5b. **解锁触发内核 panic（紧急，`2026-12-11` 真机复现 + 根因定位 + 修复已落地）**：
   - 现象：进桌面后反复解锁/锁屏数次即触发重启，`ro.boot.bootreason=kernel_panic,bug`（**非** RescueParty）。`pstore/console-ramoops-0` 栈：`list_add corruption. next is NULL` → `kernel BUG at lib/list_debug.c:26` → `__list_add_valid / add_wait_queue / __pollwait / wdsp_ssr_entry_poll / snd_info_entry_poll / proc_reg_poll / do_sys_poll / __arm64_compat_sys_ppoll`，进程 `HwBinder:1124_2`（32 位音频 HAL）poll `/proc/asound/card0/cpe0_state`。
   - **根因链（完整闭合）**：① 我们的 `techpack/audio/config/sdm845autoconf.h` **缺 `CONFIG_WCD_SPI_DMA_MASKING`**（ducky 可用内核第 42 行有）→ wcd-spi 子设备 `coherent_dma_mask=0`（spi-geni 只给控制器 platform dev 设 mask，不给子 spi_device）→ `dma_alloc_attrs` WARN + 64KB tx/rx coherent 分配走 swiotlb 失败（`swiotlb: coherent allocation failed, size=65536`，开机 ~6.36s）。② wcd-spi component bind 失败 `-ENOMEM` → `wdsp_mgr_bind` 回滚整个 master → control 组件 `wcd_ctrl_component_unbind` **只删 sysfs/debugfs/miscdev，不删 `cpe0_state` proc 入口** → `wcd_dsp_cntl_init` 把 cntl `kfree`。③ proc 入口仍注册、`private_data` 指向已释放 cntl。④ 音频 HAL 解锁/音频活动时 poll 该入口 → `add_wait_queue` 操作已释放等待队列 → BUG → panic。ducky 内核因定义了 `CONFIG_WCD_SPI_DMA_MASKING`，DMA 成功、bind 成功，从不触发回滚，故无此 panic。
   - **修复（kernel `ae6ea4f5d` + `1df1bcb14`）**：① `sdm845autoconf.h` 与 `sdm845auto.conf` 补 `CONFIG_WCD_SPI_DMA_MASKING`（对齐可用内核，使 `arch_setup_spi_archdata` 给 spi 设备设 64 位 coherent mask，DMA 成功、bind 成功）；② `wcd_ctrl_component_unbind` 先 `snd_info_free_entry(cntl->ssr_entry.entry)` 再清指针（纵深防御，杜绝 proc 入口比 cntl 活得久）。
   - **`2026-12-12` 刷机后验证：修复生效 ✅**（用户 12-11 夜间刷入 `BakaSU-polaris-nightly-20261211.zip`）：内核 `4.19.325-BakaSU-polaris-nightly`（Dec 11 10:25 构建），**uptime 9 h 36 min 整夜无重启**（此前解锁数次即 panic）。当日 dmesg **无 `swiotlb`/`coherent allocation failed`/`wcd_spi`/`list_add`/`BUG:` 任何命中**；`pstore/console-ramoops-0` 是刷机前旧内核（Dec 9）记录且结尾为正常 `reboot: Restarting system with command 'userrequested,recovery'`（刷机动作），非 panic。**结论：WDSP UAF panic 已消除。**
   - 证据留档：`.cache/nfc-root-20261211/panic-console.txt`（完整 panic 栈 + 开机 wdsp bind 失败链）。
6. **偶发早期内核 `0.702s` 冷启动 RCU 假死（中优，观察项，`2026-12-10` 首次遇到）**：
   - 现象：`20261209-1425` 首次开机在 `0.702716s`（`Virtual Services transport driver for OKL4 Axons` 之后、`gpi_dma` 之前）卡死，`CPU 0` 停在 `do_idle`、`rcu_preempt` 饿死 147 秒（`pstore/console-ramoops-0` 已留档于 `.cache/bootloop-check-20261210/`）；第二次重启 41 秒正常开机。后续观察复现率并排查早期 `initcall`/RCU 时序。
   - **`2026-12-12` 再次复现（第 2 次，新内核 BakaSU nightly 上）**：`adb reboot` 后卡开机，用户手动进 recovery。`pstore/console-ramoops-0` 留档 `.cache/boot-stuck-20261212/console.txt`：最后一条正常日志 **`[0.711127] Virtual Services transport driver for OKL4 Axons`**，随后 **`[21.31] rcu: INFO: rcu_preempt self-detected stall on CPU`**、`rcu_preempt kthread starved for 6300 jiffies`，CPU 0 栈为 `arch_cpu_idle → do_idle → cpu_startup_entry`，RCU GP kthread 停在 `rcu_gp_kthread → schedule_timeout`；84.7 s `rcu_sched self-detected stall`、147.7 s 再次 `rcu_preempt` stall。**再 `adb reboot` 一次即 37 s 正常开机**（`boot_completed=1`）。
   - **与本轮改动无关**：卡死发生在 **0.71 s 内核 initcall 阶段**，远早于 init/system_server；当时唯一改动 `persist.log.tag.SDM=V` 需 userspace 起来才生效。且此前多次 reboot 均正常。**属已知偶发 bug，复现率约 2/10+**。
   - 下一步：`0.711s` 处正好是 `qcom_va_minidump`/`okl4` 传输驱动之后、`gpi_dma` probe 之前，疑早期 probe 的 `-EPROBE_DEFER` 循环（日志可见 `ipa3_smp2p_probe: fail to get smp2p clk resp bit -517` 反复出现）或 RCU/timer 早期时序。建议 CI 内核临时开 `CONFIG_DEBUG_FS`+`initcall_debug` 抓卡死时的 initcall 归属。
7. **Binder 冻结状态回调 `-38`（`-ENOSYS`，中低优，`2026-12-10` 复现）**：
   - 现状：`Freezer enabled` 正常，但 `AudioFlinger` 与 `SensorService` 调用 `addFrozenStateChangeCallback` 仍返回 `-38`。
   - **缺口已确认（`2026-12-10`）**：内核 `binder.c` 已含 `BINDER_FREEZE`/`BINDER_GET_FROZEN_INFO`（commit `33bf1986f`），但缺 `BC_REQUEST_FREEZE_NOTIFICATION`/`BR_FROZEN_BINDER` 及 `binder_request_freeze_notification()`/`binder_freeze_notification_done()`（android13-5.15 中约 300 行、跨 `binder_proc`/`binder_thread` 结构体与 `BINDER_FREEZE` 路径）。`addFrozenStateChangeCallback` 因此返回 `-ENOSYS`。
   - 下一步：从 android13-5.15 回移植 freeze notification 至 4.19（中低优，非崩溃），需 CI 重编内核验证；不宜盲写未测补丁。
8. **少量非阻塞 `avc: denied` 收口（低优，`2026-12-10` 实测）**：
   - **已落地（`2026-12-10`，修正架构）**：avc 收口改放**设备 vendor sepolicy**（`trees/device/xiaomi/sdm845-common/sepolicy/vendor/`，自维护）：`hal_fingerprint_default.te`（`sysfs_rtc`/`vendor_sysfs_spss`）、`hal_health_default.te`（`vendor_soc_name_prop`）、新增 `hal_graphics_composer_default.te`（`vendor_dpps_prop`）、`vendor_init.te`（`xiaomiparts_perf_prop`/`xiaomiparts_pay_prop`）。原 `patches/system/sepolicy/0003` 把 vendor 类型 allow 误放 plat private，致 `plat_sepolicy.cil` 编译失败（`unknown type sysfs_wireless_supply`），已删除。**遗留（非阻塞）**：`system_suspend→sysfs_wireless_supply`（plat private 域 × vendor 类型，需把该 sysfs 类型改 product-public 或重标 genfs 才能表达）、`vendor_init→init_service_status_private_prop`（plat private 类型）暂缓。重编后验证 `logcat -b all | grep 'avc: denied'` 已收口组消失。
8b. **`cacert@1.0::IService` 缺失致 GNSS 无限 getService 循环（中优，`2026-12-12` 新发现）**：
   - 现象：`xtra-daemon`（pid 1558，GNSS xtra 星历下载）在 `getService()` 上**死等** `vendor.qti.hardware.cacert@1.0::IService/default`，**每秒重试一次**并刷满内核 ring buffer——当日 dmesg 8503 行中 **2465 行（29%）** 是 `init: Control message: Could not find 'vendor.qti.hardware.cacert@1.0::IService/default' for ctl.interface_start`。
   - 根因：**vendor VINTF manifest 声明了该 HAL 但二进制不存在**——`/vendor/etc/vintf/manifest.xml` 有 `<name>vendor.qti.hardware.cacert</name> @1.0::IService/default`，而 `/vendor/bin/hw/` 无 cacert 服务、`/vendor/etc/init/*.rc` 无对应 service 定义。`hwservicemanager` 试图按 lazy HAL 拉起 → init 找不到 → `PROP_ERROR_HANDLE_CONTROL_MESSAGE (0x20)` → 客户端 1 s 后重试，永久循环。
   - 影响：持续 CPU/binder churn + 日志污染（掩盖真实错误），GNSS xtra 星历下载受阻（定位首次 fix 变慢）。**非崩溃、不阻塞开机**。
   - 修法（二选一，需真机验证）：① 从 proprietary-files 补齐 `vendor.qti.hardware.cacert@1.0-service` 及其 rc（若原厂 blob 有）；② **从 vendor VINTF manifest 移除该 hal 条目**（blob 确实缺失时更干净，可让 xtra-daemon 快速失败而非死循环）。倾向 ②，需确认无其他组件依赖 cacert。
   - 证据：`.cache/post-flash-20261212/{dmesg-boot.txt,logcat-now.txt}`。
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
