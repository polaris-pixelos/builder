# PixelOS 17.2 (`seventeen-qpr2`) for Xiaomi Mi MIX 2S (`polaris`)

- Built on modernized Linux 4.19.325 LTS with stream-like `trace_marker`, `cgroup2` `memory_recursiveprot`, binder `freeze_notification`, `MADV_COLD`/`MADV_PAGEOUT`/`process_madvise` (syscall 440), `clone3` (syscall 435), MGLRU, PSI, EROFS, ZSTD/LZ4 ZRAM, PMI8998 LRA haptics, and DSI DMA stability fixes.
- Hardened & debloated kernel config: `CONFIG_BPF_UNPRIV_DEFAULT_OFF=y`, UFS single-queue + MQ writeback throttling (`CONFIG_BLK_WBT_SQ`/`CONFIG_BLK_WBT_MQ`), and removed OKL4/VServices, DVB/radio/tuners, deprecated `sdcardfs`, and legacy debug bloat.
- Includes PixelOS System Updater (online OTA + local zip update), compact M3E NetworkTraffic, Axion Dynamic Bar v2, EdgeLight, Glass Blur, Hardware Diagnostics, Performance/ZRAM & Optional Services controls, and isolated zero-UI `XiaomiDolbyService`.
- Full release notes and SHA256 checksums: https://github.com/polaris-pixelos/builder/releases
