# Changelog

## 27.0 – Rio de Janeiro (2026-12-28)

First release.

### Kernel
- Base: Samsung SM-G780G kernel source, firmware G780GXXS7EWH8
  (Linux 4.19.113, Android 13 / One UI 5.1), `vendor/r8q_eur_open_defconfig`.
- New: `/sys/kernel/aether/` read-only identity and feature interface (`CONFIG_AETHER_INFO`).
- New: kernel release `4.19.113-Aether-27.0`, builder `aether@rio-de-janeiro`.
- New: `CONFIG_CPU_FREQ_STAT` (per-cluster time in state).
- New: BFQ I/O scheduler available (default unchanged).
- New: LZ4 available for zram (default unchanged).
- Fixed (source repair): restored 13 netfilter files damaged when the source mirror
  was copied through a case-insensitive filesystem; removed two stray SCSI headers
  that broke the build.
- Fixed (link): `.bss.rtic` (holds `selinux_state`) is now kept inside the kernel image
  and zeroed with `.bss`; Samsung's script left it past `_end`.
- Fixed (link): genksyms CRC for `gsi_write_channel_scratch` (attribute placement only,
  identical code).
- Fixed (build): `stpcpy` backport for clang 14, `is_ib_init_succeed(void)`, `PROJECT_NAME=r8q`
  so the S20 FE audio configuration is used.
- Firmware: the four device firmware blobs missing from Samsung's source (wireless charger
  MFC, STM and Zinitix touch) are not embedded. The drivers then keep the firmware already
  on the controllers; this kernel never reflashes them.
- Changed: Samsung CFP (`CONFIG_CFP`, JOPP/ROPP) disabled — requires Samsung's unpublished compiler.
- Unchanged by design: CPU/GPU frequency tables and voltages (no overclock), boot
  governor, thermal/LMh configuration, RKP/KDP/DEFEX/SELinux.
- Packaging: AnyKernel3 zip with model + bootloader checks and mandatory boot backup;
  separate restore zip.

### Aether Kernel Manager 27.0
- Dashboard, CPU, GPU, Profiles, Memory, Thermal and Kernel screens.
- Material 3 Expressive theme and motion, Material You dynamic colour, edge-to-edge,
  adaptive navigation, light/dark.
- Root via a persistent `su` shell, batched reads, validated writes with read-back.
- Five profiles derived from the kernel's own tables; stock snapshot and restore;
  opt-in Apply at boot with a boot-loop guard.

### Not verified
- No on-device test was possible while preparing this release.
