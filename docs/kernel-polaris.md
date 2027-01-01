# Xiaomi Mi Mix 2S (polaris) - SDM845 Linux 4.19 内核说明

> **Target Platform**: Android 17 (`PixelOS seventeen`)  
> **Kernel Source**: [`polaris-pixelos/kernel_xiaomi_sdm845`](https://github.com/polaris-pixelos/kernel_xiaomi_sdm845)（`seventeen` 分支）  
> **Kernel Version**: `4.19.325`（独立 CI 内核包默认标识 `-BakaSU-polaris`）  
> **Toolchain**: 整包内联编译 AOSP Clang 22.0.2 (`clang-r596125`) / 独立内核 CI `clang-r547379` + Pure `LLVM=1` + ThinLTO

---

## 1. 核心架构演进与关键问题解决方案

### 1.1 eBPF 子系统升级（适配 Android 16 / 17 `bpfloader` 与 `NetBpfLoad`）
Android 16/17 将 eBPF 运行时要求提升到 5.10+ 对齐水平，原生 4.19 会在 `netd.o` 等程序加载时失败。
- **BPF_MAP_TYPE_SK_STORAGE (Type 24)**:
  - 移植 `include/net/bpf_sk_storage.h` 与 `net/core/bpf_sk_storage.c`，使用 `map->pages` 和 `bpf_map_precharge_memlock` 进行内存计费。
  - 在 `include/net/sock.h` 中通过 `ANDROID_KABI_USE(2, ...)` 注入 `sk_bpf_storage` 指针，保持 struct 尺寸兼容 KABI。
  - 在 `net/core/sock.c` 的 `__sk_destruct` 中调用 `bpf_sk_storage_free`，并在 `sk_clone_lock` 中显式置空防止子套接字共享父存储。
  - 注册 `BPF_FUNC_sk_storage_get` (107) 与 `BPF_FUNC_sk_storage_delete` (108)。
- **BPF_MAP_TYPE_RINGBUF (Type 27)**:
  - 移植双重映射页（Double-mapped Data Pages）环形缓冲区 `kernel/bpf/ringbuf.c`，实现 `map_mmap` 与 `map_poll`。
  - 注册 Ringbuf 核心辅助函数（130-134）：`ringbuf_output`, `ringbuf_reserve`, `ringbuf_submit`, `ringbuf_discard`, `ringbuf_query`。
- **Verifier (验证器) PTR_TO_MEM 语义支持**:
  - 在 `verifier.c` 和 `bpf_verifier.h` 中回移植 `PTR_TO_MEM` / `PTR_TO_MEM_OR_NULL` 寄存器状态与 `mem_size` 边界校验，解决程序通过 `R0` 写入 Sample 数据被误判为非指针访问的问题。
- **cgroup sockopt & release 支持**:
  - 支持 `BPF_PROG_TYPE_CGROUP_SOCKOPT` (Type 25)、`BPF_CGROUP_INET_SOCK_RELEASE`，并在 `sock_filter_func_proto` 中注册 `bpf_get_socket_cookie`。

---

### 1.2 传感器与 SLPI 通信（解决 QMP AOP 邮箱探测死锁）
- **现象**: 引导后 `sscrpcd` 与 `android.hardware.sensors@1.0-service` 崩溃，36 个硬件传感器离线，PIL 驱动报 `subsys-pil-tz ... probe deferral (-517)`。
- **根因**: `drivers/mailbox/msm_qmp.c` 中，设备树 `qcom,qmp-aop` 节点未指定 `mboxes` 属性，导致 `mbox_request_channel()` 返回 `-ENOENT (-2)`。原代码仅检查了 `-ENODEV (-19)`，导致 probe 退出而未进入 IPC 寄存器回退路径。
- **修复**:
  ```c
  if (PTR_ERR(mdev->mbox_chan) != -ENODEV && PTR_ERR(mdev->mbox_chan) != -ENOENT)
  ```
  放行 `-ENOENT` 后顺利进入 `qmp_parse_ipc()`，SLPI 固件（`slpi.mdt`, `slpi.bXX`）正常加载。

---

### 1.3 充电控制与 VBUS 电源路径（解决充电状态与动画异常）
- **现象**: 插上充电器有物理电流，但系统状态显示 `Discharging`，锁屏无充电动画与状态栏闪电图标。
- **根因**:
  - LineageOS 的 `vendor.lineage.health-service.default`（`ChargingControl`）优先探测 `/sys/class/power_supply/battery/charging_enabled`，不存在时回退至 `/sys/class/power_supply/battery/input_suspend`。
  - 原内嵌驱动 `qpnp-smb2.c` 未暴露 `charging_enabled`，导致服务回退锁定 `input_suspend=1`，切断物理 VBUS 供电路径。
- **修复**:
  - 在 `drivers/power/supply/qcom/qpnp-smb2.c` 的 `smb2_batt_props` 中注册 `POWER_SUPPLY_PROP_CHARGING_ENABLED`（可写），映射到 `chg->chg_disable_votable`（`USER_VOTER`），并启用 `CONFIG_QPNP_QNOVO5=y`。
  - 这样仅控制入电池电流而保持 VBUS 在线（`USB powered: true`），恢复系统充电动画与状态显示。

---

### 1.4 Adreno 630 抢占与 `scratch` 非特权访问修复（`kgsl`）
- **现象**: Android 17 开机早期 GPU 初始化及 IB 提交期间出现 `kgsl-3d0` 卡死或页表异常，阻塞 `SurfaceFlinger` 启动。
- **根因**: SDM845（Adreno 630）未启用 `ADRENO_APRIV` 时，微码通过 `CP_WHERE_AM_I` 等指令以非特权方式访问 `device->scratch`，而内核在 `adreno_ringbuffer_probe()` 中错误附带 `KGSL_MEMDESC_PRIVILEGED`，且 `a6xx_platform_setup()` 对 `!ADRENO_FEATURE(adreno_dev, ADRENO_APRIV)` 置位 `cp_rb_cntl BIT(27)`（关闭硬件 RPTR shadow 更新）。
- **修复**:
  - `drivers/gpu/msm/adreno_ringbuffer.c`: 仅当 `ADRENO_FEATURE(adreno_dev, ADRENO_APRIV)` 为真时为 `scratch` 添加 `KGSL_MEMDESC_PRIVILEGED`。
  - `drivers/gpu/msm/adreno_a6xx.c`: 不再在 `!APRIV` 路径置位 `cp_rb_cntl BIT(27)`，保留硬件 RPTR shadow 写回。

---

### 1.5 显示 HAL (`libsdedrm.so`) 旋转属性与位掩码 ABI 兼容
- **现象**: `SurfaceFlinger`、`bootanimation` 与系统 UI 正常调度运行，但屏幕始终停留在 Mi MIX 启动 Logo，HWC 每次合成均报 `DRMAtomicReq::Commit` 失败（先 `-2` `-ENOENT`，随后 `-22` `-EINVAL`）。
- **根因**: 预编译 `/vendor/lib64/libsdedrm.so`（针对旧高通 4.9 内核编写）与 Linux `4.19` 标准 DRM `rotation` 属性存在两处 ABI 冲突：
  1. `sde_plane_rot_install_properties()` 调用 `drm_plane_create_rotation_property()` 为每个 plane 分配独立 property ID，而 `libsdedrm.so` 全局只缓存最后一次解析出的 `"rotation"` property ID 并复用至全部 plane（`Commit` 返回 `-ENOENT`）；
  2. `libsdedrm.so` 忽略 `"rotate-0"` 枚举值，仅拼接 `"reflect-x"` / `"reflect-y"` / `"rotate-90"`，直立帧下发 `rotation = 0x0`（或纯翻转不带 `BIT(0)`），被 `drm_atomic_plane_set_property()` 校检拒绝（`-EINVAL`）。
- **修复**:
  - `techpack/display/msm/msm_drv.h`: 在 `struct msm_drm_private` 新增共享字段 `struct drm_property *rot_property;`。
  - `techpack/display/msm/sde/sde_plane.c`: `sde_plane_rot_install_properties()` 仅首次创建 `"rotation"` 属性挂载至所有 plane 并清空 `plane->rotation_property`；在 `sde_plane_atomic_{set,get}_property()` 拦截 `priv->rot_property`，当 `!(val & DRM_MODE_ROTATE_MASK)` 时自动补齐 `DRM_MODE_ROTATE_0` 后再校验 2 的幂并赋值，同时在 `sde_plane_reset()` 初始化 `pstate->base.rotation = DRM_MODE_ROTATE_0`。

---

### 1.6 SDM845 CPUFreq (`clk-cpu-osm-sdm845`) 与 L3 Devfreq 修复
- **现象**: 开机后系统存在严重卡顿，`/sys/devices/system/cpu/cpufreq/` 为空（无任何 `policy`），`libperfmgr` 与 `init.qcom.power.rc` 调频写入失败，且 L3 devfreq 从节点未注册。
- **根因**: 旧版 `polaris_defconfig` 启用了仅适用于新型号的 `CONFIG_ARM_QCOM_CPUFREQ_HW=y`，同时关闭了 `CONFIG_CLOCK_CPU_OSM_SDM845`。而 `qcom-legacy/sdm845` 设备树仅定义 `qcom,clk-cpu-osm` / `qcom,clk-cpu-osm-v2`（由 `drivers/clk/qcom/clk-cpu-osm-sdm845.c` 注册 `qcom_osm_cpufreq_driver` 与 L3 `clock_cpucc` 时钟域），无 `qcom,cpufreq-hw` 节点。
- **修复**: 在 `arch/arm64/configs/vendor/xiaomi/polaris_defconfig` 关闭 `# CONFIG_ARM_QCOM_CPUFREQ_HW is not set` 并启用 `CONFIG_CLOCK_CPU_OSM_SDM845=y`（默认调速器保持 `CONFIG_CPU_FREQ_DEFAULT_GOV_SCHEDUTIL=y`）。

### 1.7 蓝牙 HAL 3.2 Mbps 崩溃（`qupv3_wrap0_s6` DFS 时钟表截断）— 根因已定位，已直接落地 kernel 仓 `seventeen`（commit `b7d96c53b`）
- **现象**（`2026-12-10` 真机 `9d4b969`，`.cache/boot-full-20261210/`）：`vendor.bluetooth-1-0-qti` 在 `SocInit: Chipset Version (0x40a12224)` 后执行 `userial_vendor_set_baud: 17`（3.2 Mbps），`GetBaudRate` 名义上返回 `3200000 bps`（termios 回读值，非实际线速），随即 `ReadNewHciEvent: Got an invalid proto byte: 248`（logcat-boot.txt L17902–17916）；3.6 秒后 HAL 记录 `SOC init failed during patch downloading`，`com.android.bluetooth` 以 `hci_hal_impl_android.cc:103 waitForInitialization: Can't start HAL` `SIGABRT`（tombstone-fp-or-bt.txt），循环崩溃后 `State: OFF`、`sys.init.updatable_crashing=1`。115200 bps 阶段（版本查询/NVM 读取）通信全部正常，故障只发生在高速档位。
- **通路核对**：BT UART = `qupv3_se6_4uart@898000`（`sdm845-qupv3.dtsi` L31，`hsuart0` 别名 → `/dev/ttyHS0`），SE 时钟 `GCC_QUPV3_WRAP0_S6_CLK`，父时钟 `gcc_qupv3_wrap0_s6_clk_src`（RCG2，父源 `gpll0_out_even` 300 MHz / `gpll0` 600 MHz）。真机为 **SDM845 v2.1**（dmesg `Machine model: Polaris MP v2.1`、`socinfo id=321 ver=2.1`），DTB 走 `polaris-mp-v2.1.dts` → `sdm845-v2.1.dtsi` → `qcom,gcc-sdm845-v2.1`，`gcc_sdm845_fixup_sdm845v2()` 已把软件频率表切到 `ftbl_..._sdm845_v2`。
- **根因（驱动缺陷，非 DT/时钟精度问题）**：QUPv3 RCG 使能硬件 DFS 后由 `clk_rcg2_enable_dfs()` 换用 `clk_rcg2_dfs_ops` 并置 `freq_tbl = NULL`；首次 `clk_round_rate()` 时 `clk_rcg2_dfs_populate_freq_table()` 从 `SE_PERF_DFSR(n)` 寄存器重建频率表，但 **`MAX_PERF_LEVEL` 硬编码为 8**（`clk-rcg2.c` L48），而 SDM845 v2 硬件 DFS 有 **15 档**（`SE_CMD_DFSR` PERF 字段 4 bit，最多 16 档）。被截掉的第 9–15 档恰好包含全部高速根频：`96 / 100 / 102.4 / 112 / 117.9648 / 120 / 128 MHz`。截断表以全零行结尾，`qcom_find_freq()` 对超过 80 MHz 的请求一律回退到最高可见档 80 MHz（`return f - 1`），`geni_se_clk_tbl_get()` 的 `clk_round_rate()` 枚举也永远看不到 96 MHz 以上档位。
- **失败机理（逐步推导，与日志逐条吻合）**：`msm_geni_serial_set_termios()` 以 32x 过采样请求 `3.2M × 32 = 102.4 MHz`；`geni_se_clk_freq_match()` 在截断表中找不到 ≥96 MHz 的档位，最优只能取第 8 档 **80 MHz**，`clk_div = DIV_ROUND_UP(80M, 102.4M) = 1`，实际线速 `80M / 32 = 2.5 Mbps`（**-21.9%**，UART 容限约 ±2–3%）。Geni 的 `SER_CLK_EN | clk_div<<4` 只写分频不改根频，SoC 侧已按 NVM 配置切到 3.2 Mbps 发 HCI 事件 → 主机采样错位收到 `0xF8`（248）→ patch 下载超时 → HAL 自杀重启。数值验证：115200 → 7.3728 MHz/div2（0% 误差，前 8 档内，故低速正常）；2 Mbps → 64 MHz（0%）；**3 Mbps → 80 MHz/div1 = 2.5 Mbps（-16.7%，同样会坏）**；3.2 Mbps → 2.5 Mbps（-21.9%）。v1 硅片（polaris-p*/mp 非 v2 DTB）更糟：表内最高 64 MHz，3.2 Mbps 实际只有 2.0 Mbps（-37.5%）。
- **排除项（为何不是 owned 配置能修）**：
  - `vendor.prop` BT 块与 HAL blob 字符串核查：波特率档位 17（3.2 Mbps）由 `android.hardware.bluetooth@1.0-impl-qti.so` 内 `userial_vendor_set_baud` 表硬编码，`persist.vendor.*` 无任何波特率上限属性；`vendor.qcom.bluetooth.soc=cherokee` 正确（WCN3990），改 `soc` 会走错固件路径。`vendor_xiaomi_*` 内无 `bt_vendor.conf`/`crbtfw*.tlv` 等外置 baud/NVM 配置；WCN3990 固件与 NVM 由内核 `bt_power`/`hci_uart`（serdev）路径管理，dmesg `bt_power_populate_dt_pinfo`/`bt_dt_parse_vreg_info` 正常 probe，115200 阶段版本查询与 patch 校验全部成功，证明固件与 NVM 无恙。
  - DT 侧 `assigned-clock-rates` 无效：DFS 模式下 RCG ops 无 `.set_rate`，probe 期赋值是 no-op；`assigned-clock-parents` 换父时钟也无法把 300/600 MHz 纯分频出 102.4 MHz（102.4M = 300M × 128/375，必须走 M/N 计数器即 DFS 高速档）。
  - `CONFIG_SERIAL_MSM_GENI_HALF_SAMPLING=y`（16x 过采样）：3.2 Mbps 需求降为 51.2 MHz，截断表内最优仍是 48 MHz/div1 = 3.0 Mbps（-6.25%，仍超容限），无法修复；且全局降低 UART 过采样抗噪容限，不采纳。
- **内核修复（自维护仓库直接提交，非补丁 overlay；已推送 `kernel_xiaomi_sdm845@seventeen` commit `b7d96c53b`，builder `KERNEL_COMMIT` 已 bump，完整 diff 见下）**：
  1. `drivers/clk/qcom/clk-rcg2.c`：`MAX_PERF_LEVEL` 8 → 16；`clk_rcg2_dfs_populate_freq_table()` 逐档填充全部已编程档位，在首个 0 Hz 或非递增（未编程槽位回读为 TCXO 19.2 MHz）处清零截断，保证表有序且以零结尾（`qcom_find_freq()`/`clk_round_rate()` 枚举语义要求），自动适配 v1（11 档）/v2（15 档）硬件。
  2. `drivers/clk/qcom/gcc-sdm845.c`：`qcom_cc_register_rcg_dfs()` 之后重跑 `gcc_sdm845_fixup(pdev)`。DFS 注册本身不动 `freq_tbl`，但当前代码顺序（fixup 在 DFS 注册前）在 `clk_rcg2_enable_dfs()` 未来清表或复用路径下易碎；显式重放保证 v2 软件表（含 102.4 MHz）与硬件一致，作为防御性兜底。
  修好后 3.2 Mbps 精确命中 102.4 MHz（软件表第 11 项，硬件 DFS level 10）/div1，误差 0%，与小米原厂 SDM845 v2 内核行为一致；3.0/2.0 Mbps 等档位同样恢复精确。**权衡**：不动 vendor 侧任何行为（保持 3.2 Mbps 满速 A2DP/LE 吞吐），代价是需要重编内核并重新验证所有 QUPv3 消费者（i2c/spi 低速档不受影响——它们只用前几档；风险集中在 DFS 表重建路径，补丁按硬件档数收敛，不引入新频率）。
- **补丁 1（clk-rcg2.c）**：
  ```diff
  --- a/drivers/clk/qcom/clk-rcg2.c
  +++ b/drivers/clk/qcom/clk-rcg2.c
  @@ -45,7 +45,7 @@
   #define D_REG			0x10
   
   /* Dynamic Frequency Scaling */
  -#define MAX_PERF_LEVEL		8
  +#define MAX_PERF_LEVEL		16
   #define SE_CMD_DFSR_OFFSET	0x14
   #define SE_CMD_DFS_EN		BIT(0)
   #define SE_PERF_DFSR(level)	(0x1c + 0x4 * (level))
  @@ -1652,11 +1652,28 @@
   		return -ENOMEM;
   	rcg->freq_tbl = freq_tbl;
   
  +	/*
  +	 * QUPv3 RCGs expose up to 16 DFS performance levels (4-bit PERF
  +	 * field in SE_CMD_DFSR). Parsing only the first 8 hides the
  +	 * high-speed entries - e.g. the SDM845 v2 102.4 MHz root needed by
  +	 * the BT HSUART (qupv3_wrap0_s6) at 3.2 Mbps with 32x oversampling -
  +	 * and caps qcom_find_freq() at 80 MHz for any faster request.
  +	 * Unprogrammed SE_PERF_DFSR slots read back as 0 and compute to
  +	 * the 19.2 MHz TCXO rate, so stop at the first 0 Hz or
  +	 * non-increasing rate: this keeps the table sorted and
  +	 * zero-terminated as qcom_find_freq() expects, and adapts to
  +	 * the programmed level count (11 on SDM845 v1, 15 on v2).
  +	 */
   	for (i = 0; i < MAX_PERF_LEVEL; i++) {
  -		ret =
  -		clk_rcg2_dfs_populate_freq(&rcg->clkr.hw, i, freq_tbl + i);
  +		ret = clk_rcg2_dfs_populate_freq(&rcg->clkr.hw, i,
  +						freq_tbl + i);
   		if (ret)
   			return ret;
  +		if (!freq_tbl[i].freq ||
  +		    (i && freq_tbl[i].freq <= freq_tbl[i - 1].freq)) {
  +			memset(&freq_tbl[i], 0, sizeof(freq_tbl[i]));
  +			break;
  +		}
   	}
   	return 0;
   }
  ```
- **补丁 2（gcc-sdm845.c，防御性）**：
  ```diff
  --- a/drivers/clk/qcom/gcc-sdm845.c
  +++ b/drivers/clk/qcom/gcc-sdm845.c
  @@ -4345,6 +4345,16 @@
   		return ret;
   	}
   
  +	/*
  +	 * clk_rcg2_enable_dfs() replaces the RCG ops with clk_rcg2_dfs_ops
  +	 * (no .set_rate/.enable - the consumer selects the DFS level from
  +	 * its own I/O region). Re-apply the v2 fixup so the software
  +	 * freq_tbl used for rate rounding matches the v2 hardware DFS
  +	 * entries (adds the 102.4 MHz root that the BT HSUART needs for
  +	 * 3.2 Mbps) instead of the stale v1 table.
  +	 */
  +	gcc_sdm845_fixup(pdev);
  +
   	ret = qcom_cc_really_probe(pdev, &gcc_sdm845_desc, regmap);
   	if (ret) {
   		dev_err(&pdev->dev, "Failed to register GCC clocks\n");
  ```
- **验证步骤**（合入后）：`adb shell su -c 'cat /sys/kernel/debug/clk/gcc_qupv3_wrap0_s6_clk/clk_rate'` 在 BT 开启时应为 `102400000`；logcat 中 `userial_vendor_set_baud: 17` 后不再出现 `invalid proto byte`，`dumpsys bluetooth_manager` `State: ON`；`ipc_logging` `898000.qcom,qup_uart_misc` 中 `set_termios` 无 `src_clk freq_diff` 非零记录。

---

## 2. 性能、调度与容器化支持

| 优化维度 | 关键配置 / 补丁 | 说明 |
|---|---|---|
| **网络调度** | `CONFIG_TCP_CONG_BBR=y`<br>`CONFIG_NET_SCH_FQ=y`<br>`CONFIG_DEFAULT_NET_SCH="fq"` | 默认全局启用 BBR + FQ 发包调步，改善高延迟网络吞吐与丢包。 |
| **闪存 I/O** | `CONFIG_DEFAULT_DEADLINE=y`<br>`# CONFIG_IOSCHED_CFQ is not set` | 移除机械硬盘时代的 CFQ 调度器，避免 vendor init 回切，保持 UFS 低延迟 `deadline`。 |
| **内存页回收** | `CONFIG_LRU_GEN=y`<br>`CONFIG_LRU_GEN_ENABLED=y` | 移植 Google MGLRU 多代页回收，减少高内存压力下后台被杀与 UI 掉帧。 |
| **内存压缩与 EROFS** | `CONFIG_CRYPTO_LZ4=y`<br>`CONFIG_CRYPTO_ZSTD=y`<br>`CONFIG_EROFS_FS_PCPU_KTHREAD=y` | 配合 `zram` 与 Android 17 EROFS 系统只读镜像提升解压效率。 |
| **Root 与隐身方案（CI 独立内核可选）** | `CONFIG_KSU=y`<br>`CONFIG_KSU_SUSFS=y`（或 `CONFIG_KSU_MANUAL_HOOK=y`） | CI 支持 `bakasu`（`-baka`）/ `sukisu`（`-suki`）/ `ksu_next`（`-ksun`）/ `none`（`-perf`）四种模式，并内置 **SuSFS v2.4.0**（`#ifdef CONFIG_KSU_SUSFS` 条件编译，纯净与关闭模式零侵入，`enable_susfs` 默认为 `bakasu` / `sukisu` 开启）。 |

---

## 3. GitHub Actions 独立内核构建工作流

仓库内置 [`.github/workflows/build-kernel.yml`](../.github/workflows/build-kernel.yml) 与 [`kernel/polaris.env`](../kernel/polaris.env)：
- **ThinLTO 与 ccache 加速**：封装 `ld.lld` 注入 `--thinlto-cache-dir` 并缓存 AOSP Clang 编译对象。
- **纯净版本号**：构建期自动创建空 `.scmversion` 并传参 `LOCALVERSION=""`，避免内核版本号末尾出现 `+`；内核 `uname -r` 统一采用全小写后缀（纯净版 `4.19.325-perf`，SU 版 `4.19.325-baka` / `4.19.325-suki` / `4.19.325-ksun`）。
- **双产物输出**：
  - Recovery 卡刷包：原生 64 位 Baka-Flash 引擎（`*-polaris-*.zip`）。
  - Fastboot 独立 `boot.img`：通过 [`scripts/github-release-helper.sh`](../scripts/github-release-helper.sh) 自动从 ROM Release（正式版优先 `polaris-rom-*`，每夜版/工件取最新 `polaris-rom-*` 或 `rom-nightly-polaris`）拉取 `boot.img`，并使用 `kernel/tools/magiskboot-x86_64` 重新打包为可直接 `fastboot flash boot` 的完整镜像。
- **触发与发布渠道**：`push`（`kernel/polaris.env` / 工作流变更）→ 仅分开上传 Actions Artifacts；每夜定时 `schedule`（`0 20 * * *`）→ 滚动更新 `nightly-polaris` Prerelease；手动 `workflow_dispatch` → 默认发布正式版 `release`（`make_latest: false`，可切换 `nightly` / `artifact`，并支持 `base_boot_tag`、`su_type`、`enable_susfs`、`enable_docker`）。

---

## 4. 关键验证指令手册

```bash
# 1. 验证内核版本与干净后缀
adb shell "uname -r"

# 2. 验证 BPF 运行时状态
adb shell "getprop init.svc.bpfloader; getprop bpf.progs_loaded"
# 预期: stopped / 1

# 3. 验证充电控制与 VBUS 状态
adb shell "su -c 'cat /sys/class/power_supply/battery/charging_enabled; cat /sys/class/power_supply/battery/input_suspend; dumpsys battery | grep powered'"

# 4. 验证硬件传感器
adb shell "dumpsys sensorservice | head -10"

# 5. 验证 I/O 调度器与网络 FQ
adb shell "cat /sys/block/sda/queue/scheduler; cat /proc/sys/net/core/default_qdisc"

# 6. 验证 CPUFreq、ZRAM 与 4.19 Devfreq 调速
adb shell "head -n 1 /sys/devices/system/cpu/cpufreq/policy*/scaling_{governor,cur_freq}; cat /proc/swaps"
adb shell "for d in /sys/class/devfreq/*; do echo \"\$d: \$(cat \$d/governor 2>/dev/null) (\$(cat \$d/cur_freq 2>/dev/null))\"; done"
```
