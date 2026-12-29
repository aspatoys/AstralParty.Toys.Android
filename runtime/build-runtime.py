"""Build AspaToys.Runtime (.NET 11 NativeAOT) for Android jniLibs (libaspatoysrt.so)."""
from __future__ import annotations

import argparse
import os
from pathlib import Path
import platform
import re
import shutil
import struct
import subprocess
import sys

SCRIPT_DIR = Path(__file__).resolve().parent
REPO_ROOT = SCRIPT_DIR.parent
PROJECT = SCRIPT_DIR / "AspaToys.Runtime" / "AspaToys.Runtime.csproj"

ABI_SPECS = {
    "arm64-v8a": {
        "rid": "linux-bionic-arm64",
        "triple": "aarch64-linux-android",
        "e_machine": 183,  # EM_AARCH64
    },
    "x86_64": {
        "rid": "linux-bionic-x64",
        "triple": "x86_64-linux-android",
        "e_machine": 62,  # EM_X86_64
    },
}

ALLOWED_NEEDED = {
    "libc.so",
    "libm.so",
    "libdl.so",
    "liblog.so",
    "libz.so",
    "libandroid.so",
}


def parse_version_tuple(name: str) -> tuple[int, ...]:
    nums = [int(part) for part in re.findall(r"\d+", name)]
    return tuple(nums) if nums else (0,)


def read_sdk_dir_from_local_properties() -> Path | None:
    props = REPO_ROOT / "local.properties"
    if not props.is_file():
        return None
    for line in props.read_text(encoding="utf-8", errors="ignore").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, val = line.split("=", 1)
        if key.strip() == "sdk.dir":
            val = val.strip().replace("\\:", ":").replace("\\\\", "\\")
            candidate = Path(val)
            if candidate.is_dir():
                return candidate
    return None


def find_ndk(explicit: Path | None) -> Path:
    if explicit is not None:
        if not explicit.is_dir():
            raise SystemExit(f"Specified NDK directory does not exist: {explicit}")
        return explicit.resolve()

    for env_key in ("ANDROID_NDK_HOME", "ANDROID_NDK_ROOT", "ANDROID_NDK"):
        raw = os.environ.get(env_key)
        if raw and Path(raw).is_dir():
            return Path(raw).resolve()

    sdk_candidates: list[Path] = []
    for env_key in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        raw = os.environ.get(env_key)
        if raw:
            sdk_candidates.append(Path(raw))
    local_sdk = read_sdk_dir_from_local_properties()
    if local_sdk is not None:
        sdk_candidates.append(local_sdk)

    ndk_dirs: list[Path] = []
    for sdk in sdk_candidates:
        ndk_root = sdk / "ndk"
        if ndk_root.is_dir():
            ndk_dirs.extend(p for p in ndk_root.iterdir() if p.is_dir() and (p / "toolchains").is_dir())
        bundle = sdk / "ndk-bundle"
        if bundle.is_dir() and (bundle / "toolchains").is_dir():
            ndk_dirs.append(bundle)

    if not ndk_dirs:
        raise SystemExit(
            "Android NDK not found. Pass --ndk <dir> or install NDK r28+ under ANDROID_HOME/ndk."
        )

    ndk_dirs.sort(key=lambda p: parse_version_tuple(p.name), reverse=True)
    return ndk_dirs[0].resolve()


def resolve_prebuilt_bin(ndk: Path) -> Path:
    system = platform.system().lower()
    host_tag = {
        "windows": "windows-x86_64",
        "linux": "linux-x86_64",
        "darwin": "darwin-x86_64",
    }.get(system)
    if not host_tag:
        raise SystemExit(f"Unsupported host OS: {platform.system()}")
    bin_dir = ndk / "toolchains" / "llvm" / "prebuilt" / host_tag / "bin"
    if not bin_dir.is_dir():
        raise SystemExit(f"NDK LLVM prebuilt bin directory not found: {bin_dir}")
    return bin_dir


def verify_elf64(path: Path, expected_machine: int, readelf: Path | None) -> None:
    data = path.read_bytes()
    if len(data) < 64 or data[:4] != b"\x7fELF":
        raise SystemExit(f"Invalid ELF magic in {path}")
    ei_class, ei_data = data[4], data[5]
    if ei_class != 2 or ei_data != 1:
        raise SystemExit(f"Expected 64-bit little-endian ELF in {path}, got class={ei_class} data={ei_data}")

    e_type, e_machine = struct.unpack_from("<HH", data, 16)
    if e_machine != expected_machine:
        raise SystemExit(f"Unexpected ELF e_machine={e_machine} (expected {expected_machine}) in {path}")
    if e_type not in (2, 3):  # ET_EXEC or ET_DYN (PIE executable)
        raise SystemExit(f"Unexpected ELF e_type={e_type} in {path}")

    e_phoff = struct.unpack_from("<Q", data, 32)[0]
    e_phentsize, e_phnum = struct.unpack_from("<HH", data, 54)
    load_count = 0
    for idx in range(e_phnum):
        off = e_phoff + idx * e_phentsize
        p_type, _p_flags, _p_offset, _p_vaddr, _p_paddr, _p_filesz, _p_memsz, p_align = struct.unpack_from(
            "<IIQQQQQQ", data, off
        )
        if p_type == 1:  # PT_LOAD
            load_count += 1
            if p_align < 0x4000:
                raise SystemExit(
                    f"ELF PT_LOAD segment #{idx} in {path} has alignment 0x{p_align:x} (< 0x4000 / 16 KB)"
                )
    if load_count == 0:
        raise SystemExit(f"No PT_LOAD segments found in {path}")

    if readelf and readelf.is_file():
        proc = subprocess.run(
            [str(readelf), "-d", str(path)],
            capture_output=True,
            text=True,
            check=True,
        )
        needed = re.findall(r"Shared library:\s+\[([^\]]+)\]", proc.stdout)
        unexpected = [lib for lib in needed if lib not in ALLOWED_NEEDED]
        if unexpected:
            raise SystemExit(f"Unexpected DT_NEEDED libraries in {path}: {unexpected}")
        print(f"  ELF verified: machine={e_machine}, PT_LOAD={load_count} (16KB aligned), NEEDED={needed}")
    else:
        print(f"  ELF verified: machine={e_machine}, PT_LOAD={load_count} (16KB aligned)")


def ensure_local_patcher_feed() -> Path:
    import importlib.util

    spec = importlib.util.spec_from_file_location("fetch_patcher", SCRIPT_DIR / "fetch-patcher.py")
    assert spec and spec.loader
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    feed_dir = SCRIPT_DIR / ".nuget-local"
    mod.ensure_patcher(feed_dir)
    return feed_dir.resolve()


def build_abi(
    abi: str,
    api: int,
    ndk: Path,
    bin_dir: Path,
    out_root: Path,
    output_name: str,
    dotnet: str,
    feed_dir: Path,
) -> None:
    spec = ABI_SPECS[abi]
    rid = spec["rid"]
    triple = f"{spec['triple']}{api}"
    is_win = platform.system().lower() == "windows"
    clang_exe = bin_dir / ("clang.exe" if is_win else "clang")
    objcopy_exe = bin_dir / ("llvm-objcopy.exe" if is_win else "llvm-objcopy")
    readelf_exe = bin_dir / ("llvm-readelf.exe" if is_win else "llvm-readelf")
    sysroot = bin_dir.parent / "sysroot"

    if not clang_exe.is_file():
        raise SystemExit(f"NDK clang not found: {clang_exe}")
    if not sysroot.is_dir():
        raise SystemExit(f"NDK sysroot not found: {sysroot}")

    publish_dir = SCRIPT_DIR / "build" / abi / "publish"
    if publish_dir.exists():
        shutil.rmtree(publish_dir)
    publish_dir.mkdir(parents=True, exist_ok=True)

    env = os.environ.copy()
    env["PATH"] = str(bin_dir) + os.pathsep + env.get("PATH", "")

    # Use clang directly with --target + --sysroot so Windows does not choke on .cmd wrappers.
    cmd = [
        dotnet,
        "publish",
        str(PROJECT),
        "-c",
        "Release",
        "-r",
        rid,
        "-o",
        str(publish_dir),
        "--nologo",
        "-p:DisableUnsupportedError=true",
        "-p:PublishAotUsingRuntimePack=true",
        "-p:CppCompilerAndLinker=clang",
        f"-p:SysRoot={sysroot}",
        "-p:ObjCopyName=llvm-objcopy",
        f"-p:TargetArchitecture={'arm64' if abi == 'arm64-v8a' else 'x64'}",
        f"-p:LinkerFlavor=lld",
        f"-p:AndroidTargetTriple={triple}",
        f"-p:RestoreAdditionalProjectSources={feed_dir}",
    ]

    print(f"Building {abi} ({rid}, Android API {api}) with NDK {ndk.name} ...")
    subprocess.run(cmd, env=env, check=True)

    built = publish_dir / "AspaToys.Runtime"
    if not built.is_file():
        raise SystemExit(f"Expected NativeAOT output not found: {built}")

    dest_dir = out_root / abi
    dest_dir.mkdir(parents=True, exist_ok=True)
    dest = dest_dir / output_name
    shutil.copyfile(built, dest)
    if not is_win:
        os.chmod(dest, 0o755)

    size_mb = dest.stat().st_size / (1024 * 1024)
    print(f"  Staged {dest} ({dest.stat().st_size:,} B / {size_mb:.2f} MiB)")
    verify_elf64(dest, spec["e_machine"], readelf_exe)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--abi", default="arm64-v8a", help="Comma-separated ABIs (arm64-v8a,x86_64)")
    parser.add_argument("--ndk", type=Path, help="Path to Android NDK root (r28+)")
    parser.add_argument("--api", type=int, default=28, help="Android API level (default: 28)")
    parser.add_argument("--out", type=Path, default=REPO_ROOT / "app" / "src" / "main" / "jniLibs")
    parser.add_argument("--output-name", default="libaspatoysrt.so")
    parser.add_argument("--dotnet", default="dotnet")
    args = parser.parse_args()

    abis = [part.strip() for part in args.abi.split(",") if part.strip()]
    unknown = [a for a in abis if a not in ABI_SPECS]
    if not abis or unknown:
        raise SystemExit(f"Unsupported ABI(s): {unknown}. Supported: {', '.join(ABI_SPECS)}")

    ndk = find_ndk(args.ndk)
    bin_dir = resolve_prebuilt_bin(ndk)
    out_root = args.out.resolve()
    feed_dir = ensure_local_patcher_feed()

    for abi in abis:
        build_abi(abi, args.api, ndk, bin_dir, out_root, args.output_name, args.dotnet, feed_dir)

    return 0


if __name__ == "__main__":
    sys.exit(main())
