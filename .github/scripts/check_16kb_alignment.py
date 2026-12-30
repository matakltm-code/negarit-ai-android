#!/usr/bin/env python3
"""
Audit 64-bit native ELF (.so) libraries and Android APK/AAB zip entries
for Android 15/16+ 16 KB (16384-byte) memory page alignment.

Checks:
  1. Standalone .so files under app/src/**/jniLibs/ (arm64-v8a, x86_64)
  2. .so entries inside any APK or AAB archive passed as arguments
     - ELF64 PT_LOAD segment p_align >= 16384
     - Uncompressed ZIP data offset % 16384 == 0 (for APKs)

Exits 0 if all present 64-bit libraries are 16 KB aligned (or if none exist).
Exits 1 if any 64-bit library or uncompressed APK entry fails alignment.
"""

from __future__ import annotations

import pathlib
import struct
import sys
import zipfile

PAGE_SIZE_16KB = 16384
ELF_MAGIC = b"\x7fELF"
ELFCLASS64 = 2
PT_LOAD = 1
TARGET_64BIT_ABIS = ("arm64-v8a", "x86_64")


def check_elf64_alignment(data: bytes, label: str) -> tuple[bool, str]:
    if len(data) < 64 or data[:4] != ELF_MAGIC:
        return True, f"SKIP  {label}: not an ELF binary"

    ei_class = data[4]
    if ei_class != ELFCLASS64:
        return True, f"SKIP  {label}: 32-bit ELF (16 KB rule applies to 64-bit ABIs)"

    ei_data = data[5]
    endian = "<" if ei_data == 1 else ">"

    try:
        e_phoff = struct.unpack_from(f"{endian}Q", data, 32)[0]
        e_phentsize, e_phnum = struct.unpack_from(f"{endian}HH", data, 54)
    except struct.error as exc:
        return False, f"FAIL  {label}: truncated ELF64 header ({exc})"

    min_align: int | None = None
    for idx in range(e_phnum):
        offset = e_phoff + idx * e_phentsize
        if offset + 56 > len(data):
            return False, f"FAIL  {label}: truncated program header {idx}"
        p_type = struct.unpack_from(f"{endian}I", data, offset)[0]
        if p_type == PT_LOAD:
            p_align = struct.unpack_from(f"{endian}Q", data, offset + 48)[0]
            min_align = p_align if min_align is None else min(min_align, p_align)

    if min_align is None:
        return True, f"SKIP  {label}: no PT_LOAD segments"
    if min_align >= PAGE_SIZE_16KB:
        return True, f"PASS  {label}: PT_LOAD p_align=0x{min_align:x} ({min_align} B >= 16 KB)"
    return False, f"FAIL  {label}: PT_LOAD p_align=0x{min_align:x} ({min_align} B < 16 KB)"


def zip_data_offset(zf: zipfile.ZipFile, info: zipfile.ZipInfo) -> int:
    # Read local file header (30 bytes) to get exact filename & extra lengths
    fp = zf.fp
    assert fp is not None
    fp.seek(info.header_offset)
    header = fp.read(30)
    _, _, _, _, _, _, _, _, _, fname_len, extra_len = struct.unpack("<4sHHHHHIIIHH", header)
    return info.header_offset + 30 + fname_len + extra_len


def audit_archive(archive_path: pathlib.Path) -> tuple[int, int, list[str]]:
    checked = 0
    failures = 0
    lines: list[str] = []
    is_apk = archive_path.suffix.lower() == ".apk"

    with zipfile.ZipFile(archive_path, "r") as zf:
        for info in zf.infolist():
            name = info.filename
            if not name.endswith(".so"):
                continue
            if not any(f"/{abi}/" in f"/{name}" for abi in TARGET_64BIT_ABIS):
                continue

            checked += 1
            data = zf.read(name)
            ok, msg = check_elf64_alignment(data, f"{archive_path.name}!{name}")
            lines.append(msg)
            if not ok:
                failures += 1

            # Verify APK uncompressed ZIP entry alignment for zero-copy mmap
            if is_apk and info.compress_type == zipfile.ZIP_STORED:
                offset = zip_data_offset(zf, info)
                if offset % PAGE_SIZE_16KB == 0:
                    lines.append(f"PASS  {archive_path.name}!{name}: ZIP data offset {offset} (16 KB aligned)")
                else:
                    failures += 1
                    lines.append(
                        f"FAIL  {archive_path.name}!{name}: ZIP data offset {offset} "
                        f"(remainder {offset % PAGE_SIZE_16KB}, expected 0)"
                    )

    return checked, failures, lines


def audit_source_tree() -> tuple[int, int, list[str]]:
    checked = 0
    failures = 0
    lines: list[str] = []
    for so_path in sorted(pathlib.Path("app/src").rglob("*.so")) if pathlib.Path("app/src").exists() else []:
        if not any(abi in so_path.parts for abi in TARGET_64BIT_ABIS):
            continue
        checked += 1
        ok, msg = check_elf64_alignment(so_path.read_bytes(), str(so_path))
        lines.append(msg)
        if not ok:
            failures += 1
    return checked, failures, lines


def main(argv: list[str]) -> int:
    total_checked = 0
    total_failures = 0
    report: list[str] = ["=== Negarit AI 16 KB Page Alignment Audit ==="]

    src_checked, src_failures, src_lines = audit_source_tree()
    total_checked += src_checked
    total_failures += src_failures
    report.extend(src_lines)

    for arg in argv[1:]:
        path = pathlib.Path(arg)
        if not path.exists():
            report.append(f"WARN  Archive not found: {path}")
            continue
        if path.suffix.lower() in (".apk", ".aab"):
            arch_checked, arch_failures, arch_lines = audit_archive(path)
            total_checked += arch_checked
            total_failures += arch_failures
            report.extend(arch_lines)
        elif path.suffix.lower() == ".so":
            total_checked += 1
            ok, msg = check_elf64_alignment(path.read_bytes(), str(path))
            report.append(msg)
            if not ok:
                total_failures += 1

    if total_checked == 0:
        report.append("INFO  No 64-bit native .so libraries detected — 16 KB alignment check passed (pure JVM/Kotlin).")
    report.append(f"SUMMARY: checked={total_checked}, failures={total_failures}")

    output = "\n".join(report)
    print(output)
    return 1 if total_failures > 0 else 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
