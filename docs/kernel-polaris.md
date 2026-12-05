# Xiaomi Mi Mix 2S (polaris) - SDM845 Linux 4.19 内核说明

> **Target Platform**: Android 17 (`PixelOS seventeen`)  
> **Kernel Source**: [`polaris-pixelos/kernel_xiaomi_sdm845`](https://github.com/polaris-pixelos/kernel_xiaomi_sdm845)（`seventeen` 分支）  
> **Kernel Version**: `4.19.325`（独立 CI 内核包默认标识 `-BakaSU-polaris`）  
> **Toolchain**: AOSP Clang 20.0.0 (`clang-r547379`) + Pure `LLVM=1` + ThinLTO

---

## 1. 核心架构演进与关键问题解决方案

### 1.1 eBPF 子系统升级（适配 Android 16 / 17 `bpfloader`）
Android 16/17 将 eBPF 运行时要求提升到 5.10+ 对齐水平，原生 4.19 会在 `netd.o` 等程序加载时失败（设备侧另在 `trees/device/xiaomi/sdm845-common/product.prop` 配置了 `ro.bpf.kver_override=5.10.239`）。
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
```
