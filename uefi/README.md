# UEFI loader for V0191 kernel

This builds a minimal x86_64 UEFI application that loads the SJC kernel and
jumps to it, mirroring what the legacy BIOS bootloader does.

## What it does

1. Uses UEFI SimpleFileSystem to open `\kernel.bin` from the boot volume.
2. Allocates physical pages at `0x00100000` and reads `kernel.bin` there.
3. Exits UEFI boot services.
4. Jumps to the kernel entry point with `EDI = PICDAddr` (same as the BIOS
   stage2: `mov edi, [0x7c22]; call [0x7c26]`).

Kernel parameters are taken from the original boot sector:

- load address: `0x00100000`
- `PICDAddr` (EDI): `0x00100398`
- entry (`PIExAddr`): `0x00102E48`
- kernel payload: `kernel.bin` (79 sectors = 40448 bytes copied from `BOOT_FLP.IMG` starting at sector 2)

## Build

Requires `clang` and `lld-link` (LLVM). On macOS with Homebrew LLVM:

```sh
cd uefi
./build.sh
```

Or manually:

```sh
clang -target x86_64-pc-win32-coff -fno-stack-protector -ffreestanding \
      -fshort-wchar -mno-red-zone -mno-mmx -mno-sse -O2 -c loader.c -o loader.o
lld-link -subsystem:efi_application -entry:EfiMain -out:BOOTX64.EFI loader.o
```

## Create a bootable UEFI disk image

```sh
# 64M FAT image
dd if=/dev/zero of=uefi_disk.img bs=1m count=64
# macOS: attach and format as FAT32 (or use mformat/mcopy from mtools)
hdiutil attach -nomount uefi_disk.img   # note the /dev/diskN
newfs_msdos -F 32 -v V0191 /dev/diskN
hdiutil detach /dev/diskN

# copy files (macOS)
mkdir -p /tmp/v0191_efi
hdiutil attach -mountpoint /tmp/v0191_efi uefi_disk.img
mkdir -p /tmp/v0191_efi/EFI/BOOT
cp BOOTX64.EFI /tmp/v0191_efi/EFI/BOOT/BOOTX64.EFI
cp kernel.bin  /tmp/v0191_efi/kernel.bin
hdiutil detach /tmp/v0191_efi
```

With `mtools` (portable):

```sh
mformat -i uefi_disk.img -F ::
mmd -i uefi_disk.img ::/EFI
mmd -i uefi_disk.img ::/EFI/BOOT
mcopy -i uefi_disk.img BOOTX64.EFI ::/EFI/BOOT/BOOTX64.EFI
mcopy -i uefi_disk.img kernel.bin ::/kernel.bin
```

## Run in QEMU (OVMF)

```sh
qemu-system-x86_64 \
  -drive if=pflash,format=raw,readonly=on,file=/path/to/OVMF_CODE.fd \
  -drive if=pflash,format=raw,file=/path/to/OVMF_VARS.fd \
  -drive format=raw,file=uefi_disk.img \
  -serial stdio
```

Notes:
- The kernel is a 64-bit SJC kernel (entry disassembles as x86-64). The loader
  runs in the normal UEFI x86_64 environment (long mode, identity-mapped by
  firmware), allocates the kernel at its linked physical address `0x100000`,
  exits boot services, then calls the entry.
- The original BIOS bootloader also set up identity paging and entered long mode
  before calling the same entry; exiting boot services preserves long mode and
  the firmware page tables remain valid until the kernel replaces them.
- If the kernel assumes specific BIOS-stage2 state beyond `EDI=PICDAddr`
  (e.g. page-table layout at `0x9A000`, GDT/IDT state), you may need to extend
  the loader to reproduce that state before the jump.
