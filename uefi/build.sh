#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

# Build the UEFI loader (macOS: Apple clang + lld-link from Homebrew LLVM)
clang -target x86_64-pc-win32-coff \
  -fno-stack-protector -ffreestanding -fshort-wchar -mno-red-zone \
  -mno-mmx -mno-sse -mno-sse2 \
  -O2 -Wall -Wextra \
  -c loader.c -o loader.o

lld-link -subsystem:efi_application -entry:EfiMain -out:BOOTX64.EFI loader.o

echo "Built: uefi/BOOTX64.EFI"
