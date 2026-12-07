/*
 * Minimal UEFI loader for the V0191 kernel.
 *
 * What it does:
 *   1. Finds the FAT filesystem the loader was booted from
 *   2. Loads \kernel.bin into physical memory at 0x00100000
 *   3. Exits UEFI boot services
 *   4. Calls the kernel entry point (PIExAddr) with EDI = PICDAddr
 *
 * Build (macOS, clang + lld):
 *   clang -target x86_64-pc-win32-coff -fno-stack-protector -ffreestanding \
 *         -fshort-wchar -mno-red-zone -c loader.c -o loader.o
 *   lld-link -subsystem:efi_application -entry:EfiMain -out:BOOTX64.EFI loader.o
 *
 * The resulting BOOTX64.EFI and kernel.bin go on a FAT disk image, e.g.:
 *   /EFI/BOOT/BOOTX64.EFI
 *   /kernel.bin
 */

#include <stdint.h>
#include <stddef.h>

/* ---- minimal UEFI types ---- */
typedef void *EFI_HANDLE;
typedef uint64_t UINTN;
typedef int64_t INTN;
typedef uint64_t UINT64;
typedef uint32_t UINT32;
typedef uint16_t UINT16;
typedef uint8_t UINT8;
typedef uint16_t CHAR16;
typedef UINTN EFI_STATUS;
typedef void *EFI_EVENT;

#define EFI_SUCCESS 0
#define EFI_ERROR_BIT ((UINTN)1 << 63)
#define EFI_LOAD_ERROR (EFI_ERROR_BIT | 1)
#define EFI_NOT_FOUND  (EFI_ERROR_BIT | 14)

#ifndef EFIAPI
#define EFIAPI __attribute__((ms_abi))
#endif


#define EFI_PAGE_SIZE 4096ULL
#define EFI_OPEN_PROTOCOL_BY_HANDLE_PROTOCOL 0x00000001

typedef enum { AllocateAnyPages, AllocateMaxAddress, AllocateAddress, MaxAllocateType } EFI_ALLOCATE_TYPE;
typedef enum { EfiLoaderCode, EfiLoaderData, EfiBootServicesCode, EfiBootServicesData,
               EfiRuntimeServicesCode, EfiRuntimeServicesData, EfiConventionalMemory,
               EfiUnusableMemory, EfiACPIReclaimMemory, EfiACPIMemoryNVS,
               EfiMemoryMappedIO, EfiMemoryMappedIOPortSpace, EfiPalCode,
               EfiPersistentMemory, EfiMaxMemoryType } EFI_MEMORY_TYPE;

typedef struct { UINT32 Data1; UINT16 Data2; UINT16 Data3; UINT8 Data4[8]; } EFI_GUID;

static inline int guid_eq(const EFI_GUID *a, const EFI_GUID *b) {
    const UINT8 *pa = (const UINT8 *)a, *pb = (const UINT8 *)b;
    for (UINTN i = 0; i < sizeof(EFI_GUID); i++) if (pa[i] != pb[i]) return 0;
    return 1;
}

/* ---- Simple Text Output ---- */
typedef struct EFI_SIMPLE_TEXT_OUTPUT_PROTOCOL EFI_SIMPLE_TEXT_OUTPUT_PROTOCOL;
struct EFI_SIMPLE_TEXT_OUTPUT_PROTOCOL {
    EFI_STATUS (*Reset)(EFI_SIMPLE_TEXT_OUTPUT_PROTOCOL *, UINT8);
    EFI_STATUS (*OutputString)(EFI_SIMPLE_TEXT_OUTPUT_PROTOCOL *, CHAR16 *);
    EFI_STATUS (*TestString)(EFI_SIMPLE_TEXT_OUTPUT_PROTOCOL *, CHAR16 *);
    EFI_STATUS (*QueryMode)(EFI_SIMPLE_TEXT_OUTPUT_PROTOCOL *, UINTN, UINTN *, UINTN *);
    EFI_STATUS (*SetMode)(EFI_SIMPLE_TEXT_OUTPUT_PROTOCOL *, UINTN);
    EFI_STATUS (*SetAttribute)(EFI_SIMPLE_TEXT_OUTPUT_PROTOCOL *, UINTN);
    EFI_STATUS (*ClearScreen)(EFI_SIMPLE_TEXT_OUTPUT_PROTOCOL *);
};

/* ---- Memory map ---- */
typedef struct { UINT32 Type; UINT32 Pad; UINT64 PhysicalStart; UINT64 VirtualStart; UINT64 NumberOfPages; UINT64 Attribute; } EFI_MEMORY_DESCRIPTOR;

/* ---- Boot Services (only the members we use) ---- */
typedef struct {
    char _hdr[24];
    /* Task Priority */
    void *RaiseTPL; void *RestoreTPL;
    /* Memory */
    EFI_STATUS (*AllocatePages)(EFI_ALLOCATE_TYPE, EFI_MEMORY_TYPE, UINTN, UINT64 *);
    EFI_STATUS (*FreePages)(UINT64, UINTN);
    EFI_STATUS (*GetMemoryMap)(UINTN *, EFI_MEMORY_DESCRIPTOR *, UINTN *, UINTN *, UINT32 *);
    EFI_STATUS (*AllocatePool)(EFI_MEMORY_TYPE, UINTN, void **);
    EFI_STATUS (*FreePool)(void *);
    /* Events/Timers */
    void *CreateEvent; void *SetTimer; void *WaitForEvent; void *SignalEvent; void *CloseEvent; void *CheckEvent;
    /* Protocols */
    void *InstallProtocolInterface; void *ReinstallProtocolInterface; void *UninstallProtocolInterface;
    EFI_STATUS (*HandleProtocol)(EFI_HANDLE, EFI_GUID *, void **);
    void *Reserved; void *RegisterProtocolNotify; void *LocateHandle; void *LocateDevicePath;
    void *InstallConfigurationTable;
    /* Image */
    void *LoadImage; void *StartImage; void *Exit; void *UnloadImage;
    EFI_STATUS (*ExitBootServices)(EFI_HANDLE, UINTN);
    /* misc */
    void *GetNextMonotonicCount; void *Stall; void *SetWatchdogTimer;
    void *ConnectController; void *DisconnectController;
    /* Open/Close Protocol */
    EFI_STATUS (*OpenProtocol)(EFI_HANDLE, EFI_GUID *, void **, EFI_HANDLE, EFI_HANDLE, UINT32);
    EFI_STATUS (*CloseProtocol)(EFI_HANDLE, EFI_GUID *, EFI_HANDLE, EFI_HANDLE);
    void *OpenProtocolInformation;
    void *ProtocolsPerHandle; void *LocateHandleBuffer; void *LocateProtocol;
} EFI_BOOT_SERVICES;

/* ---- System Table ---- */
typedef struct {
    char Hdr[24];
    CHAR16 *FirmwareVendor;
    UINT32 FirmwareRevision;
    EFI_HANDLE ConsoleInHandle;
    void *ConIn;
    EFI_HANDLE ConsoleOutHandle;
    EFI_SIMPLE_TEXT_OUTPUT_PROTOCOL *ConOut;
    EFI_HANDLE StdErrHandle;
    EFI_SIMPLE_TEXT_OUTPUT_PROTOCOL *StdErr;
    void *RuntimeServices;
    EFI_BOOT_SERVICES *BootServices;
    UINTN NumberOfTableEntries;
    void *ConfigurationTable;
} EFI_SYSTEM_TABLE;

/* ---- File Protocol ---- */
typedef struct EFI_FILE_PROTOCOL EFI_FILE_PROTOCOL;
struct EFI_FILE_PROTOCOL {
    UINT64 Revision;
    EFI_STATUS (*Open)(EFI_FILE_PROTOCOL *, EFI_FILE_PROTOCOL **, CHAR16 *, UINT64, UINT64);
    EFI_STATUS (*Close)(EFI_FILE_PROTOCOL *);
    EFI_STATUS (*Delete)(EFI_FILE_PROTOCOL *);
    EFI_STATUS (*Read)(EFI_FILE_PROTOCOL *, UINTN *, void *);
    EFI_STATUS (*Write)(EFI_FILE_PROTOCOL *, UINTN *, void *);
    void *GetPosition; void *SetPosition;
    EFI_STATUS (*GetInfo)(EFI_FILE_PROTOCOL *, EFI_GUID *, UINTN *, void *);
    void *SetInfo; void *Flush;
};

typedef struct {
    UINT64 Revision;
    EFI_STATUS (*OpenVolume)(void *This, EFI_FILE_PROTOCOL **Root);
} EFI_SIMPLE_FILE_SYSTEM_PROTOCOL;

/* ---- Loaded Image Protocol (partial) ---- */
typedef struct {
    UINT32 Revision;
    EFI_HANDLE ParentHandle;
    EFI_SYSTEM_TABLE *SystemTable;
    EFI_HANDLE DeviceHandle;
    void *FilePath;
    void *Reserved;
    UINT32 LoadOptionsSize;
    void *LoadOptions;
    void *ImageBase;
    UINT64 ImageSize;
    EFI_MEMORY_TYPE ImageCodeType;
    EFI_MEMORY_TYPE ImageDataType;
    void *Unload;
} EFI_LOADED_IMAGE_PROTOCOL;

/* ---- GUIDs ---- */
static const EFI_GUID gEfiSimpleFileSystemProtocolGuid = {0x964e5b22, 0x6459, 0x11d2, {0x8e,0x39,0x0,0xa0,0xc9,0x69,0x72,0x3b}};
static const EFI_GUID gEfiLoadedImageProtocolGuid      = {0x5B1B31A1, 0x9562, 0x11d2, {0x8E,0x3F,0x0,0xA0,0xC9,0x69,0x72,0x3B}};
static const EFI_GUID gEfiFileInfoGuid                 = {0x09576e92, 0x6d3f, 0x11d2, {0x8e,0x39,0x0,0xa0,0xc9,0x69,0x72,0x3b}};

/* ---- helpers ---- */
static void print(EFI_SYSTEM_TABLE *ST, const CHAR16 *s) {
    ST->ConOut->OutputString(ST->ConOut, (CHAR16 *)s);
}

static void print_hex(EFI_SYSTEM_TABLE *ST, UINT64 v) {
    CHAR16 buf[19];
    const CHAR16 *hex = u"0123456789ABCDEF";
    buf[0] = '0'; buf[1] = 'x';
    for (int i = 15; i >= 0; i--) { buf[2 + (15 - i)] = hex[(v >> (i * 4)) & 0xF]; }
    buf[18] = 0;
    print(ST, buf);
}

static void fatal(EFI_SYSTEM_TABLE *ST, const CHAR16 *msg, EFI_STATUS st) {
    print(ST, msg);
    print(ST, u" status=");
    print_hex(ST, (UINT64)st);
    print(ST, u"\r\n");
}

/* ---- kernel handoff params (match boot sector) ---- */
#define KERNEL_LOAD_ADDR 0x00100000ULL
#define KERNEL_ENTRY     0x00102E48ULL   /* PIExAddr from boot sector */
#define KERNEL_PICDADDR  0x00100398ULL   /* PICDAddr from boot sector */

typedef void (*kernel_entry_fn)(void);

/*
 * Jump to the kernel. We pass PICDAddr in RDI (System V) and also in RCX
 * (Win64) for robustness. The kernel entry was observed to read its args
 * from memory/stack in its own convention; EDI is set to PICDAddr to match
 * the original bootloader (mov edi, [0x7c22]; call eax).
 */
static void __attribute__((noreturn)) jump_to_kernel(UINT32 picd, UINT32 entry) {
    /*
     * Match BIOS stage2 handoff:
     *   mov edi, [0x7c22]   ; PICDAddr
     *   mov eax, [0x7c26]   ; PIExAddr
     *   call eax
     *
     * We jump (not call) because boot services are already exited.
     * Use explicit registers to avoid arg-order mistakes.
     */
    register UINT64 rdi __asm__("rdi") = (UINT64)picd;
    register UINT64 rax __asm__("rax") = (UINT64)entry;
    __asm__ volatile (
        "cli\n\t"
        "xorl %%esi, %%esi\n\t"
        "xorl %%ebp, %%ebp\n\t"
        "xorl %%edx, %%edx\n\t"
        "xorl %%ebx, %%ebx\n\t"
        "xorl %%ecx, %%ecx\n\t"
        "jmp *%0\n\t"
        :
        : "r"(rax), "r"(rdi)
        : "rbx", "rcx", "rdx", "rsi", "rbp", "memory"
    );
    __builtin_unreachable();
}

EFI_STATUS EFIAPI EfiMain(EFI_HANDLE ImageHandle, EFI_SYSTEM_TABLE *ST) {
    EFI_STATUS st;
    EFI_BOOT_SERVICES *BS = ST->BootServices;

    ST->ConOut->ClearScreen(ST->ConOut);
    print(ST, u"V0191 UEFI loader\r\n");

    /* Get LoadedImage to find our device */
    EFI_LOADED_IMAGE_PROTOCOL *LoadedImage = NULL;
    st = BS->HandleProtocol(ImageHandle, (EFI_GUID *)&gEfiLoadedImageProtocolGuid, (void **)&LoadedImage);
    if (st != EFI_SUCCESS) { fatal(ST, u"LoadedImage failed", st); return st; }

    /* Get filesystem on the device we were booted from */
    EFI_SIMPLE_FILE_SYSTEM_PROTOCOL *FS = NULL;
    st = BS->HandleProtocol(LoadedImage->DeviceHandle, (EFI_GUID *)&gEfiSimpleFileSystemProtocolGuid, (void **)&FS);
    if (st != EFI_SUCCESS) { fatal(ST, u"SimpleFileSystem failed", st); return st; }

    EFI_FILE_PROTOCOL *Root = NULL;
    st = FS->OpenVolume(FS, &Root);
    if (st != EFI_SUCCESS) { fatal(ST, u"OpenVolume failed", st); return st; }

    /* Open kernel.bin */
    EFI_FILE_PROTOCOL *KernelFile = NULL;
    st = Root->Open(Root, &KernelFile, u"\\kernel.bin", 1 /*EFI_FILE_MODE_READ*/, 0);
    if (st != EFI_SUCCESS) { fatal(ST, u"Open \\kernel.bin failed", st); return st; }

    /* Get file size */
    UINT8 info_buf[256];
    UINTN info_size = sizeof(info_buf);
    st = KernelFile->GetInfo(KernelFile, (EFI_GUID *)&gEfiFileInfoGuid, &info_size, info_buf);
    if (st != EFI_SUCCESS) { fatal(ST, u"GetInfo failed", st); return st; }
    /* EFI_FILE_INFO: Size is at offset 8 (after UINT64 Size field? actually struct is: Size,FileSize,PhysicalSize,... ) */
    UINT64 file_size = *(UINT64 *)(info_buf + 8);
    print(ST, u"kernel.bin size="); print_hex(ST, file_size); print(ST, u"\r\n");

    /* Allocate pages at 0x00100000 for the kernel */
    UINTN pages = (UINTN)((file_size + EFI_PAGE_SIZE - 1) / EFI_PAGE_SIZE);
    if (pages == 0) pages = 1;
    UINT64 kernel_addr = KERNEL_LOAD_ADDR;
    st = BS->AllocatePages(AllocateAddress, EfiLoaderData, pages, &kernel_addr);
    if (st != EFI_SUCCESS) {
        /* fallback: allocate anywhere (kernel may not be relocatable) */
        fatal(ST, u"AllocatePages@0x100000 failed (trying anywhere)", st);
        kernel_addr = 0;
        st = BS->AllocatePages(AllocateAnyPages, EfiLoaderData, pages, &kernel_addr);
        if (st != EFI_SUCCESS) { fatal(ST, u"AllocatePages(any) failed", st); return st; }
        print(ST, u"Allocated at "); print_hex(ST, kernel_addr); print(ST, u" (WARNING: kernel expects 0x100000)\r\n");
    } else {
        print(ST, u"Allocated at 0x100000 OK\r\n");
    }

    /* Read kernel */
    UINTN read_size = (UINTN)file_size;
    st = KernelFile->Read(KernelFile, &read_size, (void *)(UINTN)kernel_addr);
    if (st != EFI_SUCCESS) { fatal(ST, u"Read kernel failed", st); return st; }
    print(ST, u"Kernel loaded. bytes="); print_hex(ST, read_size); print(ST, u"\r\n");

    KernelFile->Close(KernelFile);
    Root->Close(Root);

    /* Exit boot services */
    UINTN map_size = 0, map_key = 0, desc_size = 0;
    UINT32 desc_ver = 0;
    EFI_MEMORY_DESCRIPTOR *map = NULL;
    /* first call to get size */
    BS->GetMemoryMap(&map_size, map, &map_key, &desc_size, &desc_ver);
    map_size += desc_size * 8;
    st = BS->AllocatePool(EfiLoaderData, map_size, (void **)&map);
    if (st != EFI_SUCCESS) { fatal(ST, u"AllocatePool map failed", st); return st; }
    st = BS->GetMemoryMap(&map_size, map, &map_key, &desc_size, &desc_ver);
    if (st != EFI_SUCCESS) { fatal(ST, u"GetMemoryMap failed", st); return st; }
    st = BS->ExitBootServices(ImageHandle, map_key);
    if (st != EFI_SUCCESS) {
        /* retry once (map key may have changed) */
        map_size += desc_size * 8;
        BS->GetMemoryMap(&map_size, map, &map_key, &desc_size, &desc_ver);
        st = BS->ExitBootServices(ImageHandle, map_key);
        if (st != EFI_SUCCESS) {
            /* Can't print after failed ExitBootServices reliably; just hang */
            for(;;) { __asm__ volatile("hlt"); }
        }
    }

    /* Jump to kernel entry (same state as bootloader: EDI=PICDAddr) */
    jump_to_kernel((UINT32)KERNEL_PICDADDR, (UINT32)KERNEL_ENTRY);

    for(;;) { __asm__ volatile("hlt"); }
    return EFI_SUCCESS;
}
