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

---

## 2. 性能、调度与容器化支持

| 优化维度 | 关键配置 / 补丁 | 说明 |
|---|---|---|
| **网络调度** | `CONFIG_TCP_CONG_BBR=y`<br>`CONFIG_NET_SCH_FQ=y`<br>`CONFIG_DEFAULT_NET_SCH="fq"` | 默认全局启用 BBR + FQ 发包调步，改善高延迟网络吞吐与丢包。 |
| **闪存 I/O** | `CONFIG_DEFAULT_DEADLINE=y`<br>`# CONFIG_IOSCHED_CFQ is not set` | 移除机械硬盘时代的 CFQ 调度器，避免 vendor init 回切，保持 UFS 低延迟 `deadline`。 |
| **内存页回收** | `CONFIG_LRU_GEN=y`<br>`CONFIG_LRU_GEN_ENABLED=y` | 移植 Google MGLRU 多代页回收，减少高内存压力下后台被杀与 UI 掉帧。 |
| **内存压缩与 EROFS** | `CONFIG_CRYPTO_LZ4=y`<br>`CONFIG_CRYPTO_ZSTD=y`<br>`CONFIG_EROFS_FS_PCPU_KTHREAD=y` | 配合 `zram` 与 Android 17 EROFS 系统只读镜像提升解压效率。 |
| **Root 方案（CI 独立内核可选）** | `CONFIG_KSU=y`<br>`CONFIG_KSU_MANUAL_HOOK=y` | CI 默认支持 `bakasu` / `sukisu` / `ksu_next` / `ksu` / `none` 五种模式按需注入。 |

---

## 3. GitHub Actions 独立内核构建工作流

仓库内置 [`.github/workflows/build-kernel.yml`](../.github/workflows/build-kernel.yml) 与 [`kernel/polaris.env`](../kernel/polaris.env)：
- **ThinLTO 与 ccache 加速**：封装 `ld.lld` 注入 `--thinlto-cache-dir` 并缓存 AOSP Clang 编译对象。
- **纯净版本号**：构建期自动创建空 `.scmversion` 并传参 `LOCALVERSION=""`，避免内核版本号末尾出现 `+`。
- **双产物输出**：
  - Recovery 卡刷包：基于 AnyKernel3（`*-polaris-*.zip`）。
  - Fastboot 独立 `boot.img`：自动拉取 `BASE_BOOT_URL` 并通过 `kernel/tools/magiskboot-x86_64` 重新打包为可直接 `fastboot flash boot` 的完整镜像。
- **触发方式**：在 GitHub Actions 页面手动触发 `Build Kernel`（可选 `release` / `nightly` / `artifact_only`，以及 `su_type`、`enable_docker`、`enable_debug`、`kernel_localversion`）。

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
