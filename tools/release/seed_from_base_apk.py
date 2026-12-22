#!/usr/bin/env python3
"""Extract unmodified prebuilt runtime assets and native libraries from a previous release APK."""

import argparse
import os
from pathlib import Path
import shutil
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[2]

CLEAN_DIRS = [
    ("assets/linuxfs/", ROOT / "app/src/main/assets/linuxfs"),
    ("assets/droiddeck-esync/", ROOT / "app/src/main/assets/droiddeck-esync"),
    ("assets/venus/", ROOT / "app/src/main/assets/venus"),
    ("assets/lsfg-npu/", ROOT / "app/build/prepared-assets/lsfg-npu"),
]

SINGLE_ASSETS = {
    "assets/pulseaudio.tzst": ROOT / "app/build/prepared-assets/pulseaudio.tzst",
    "assets/graphics_driver/adrenotools-turnip25.1.0-quest1.tzst":
        ROOT / "app/build/prepared-assets/graphics_driver/adrenotools-turnip25.1.0-quest1.tzst",
    "assets/graphics_driver/adrenotools-turnip26.3.0-a6xx.tzst":
        ROOT / "app/build/prepared-assets/graphics_driver/adrenotools-turnip26.3.0-a6xx.tzst",
    "assets/graphics_driver/adrenotools-turnip26.3.0-quest2.tzst":
        ROOT / "app/build/prepared-assets/graphics_driver/adrenotools-turnip26.3.0-quest2.tzst",
}

NATIVE_LIBS = [
    "libproot-loader.so",
    "libdirectaudiorelay.so",
    "libdroiddeck_tegra_epoxy.so",
    "libdroiddeck_tegra_virgl.so",
    "libdroiddeck_tegra_vtest.so",
    "libepoxy.so",
    "libsyncthingnative.so",
    "libvirgl_render_server.so",
    "libvirgl_test_server.so",
    "libvirglrenderer.so",
]


def safe_extract_entry(zf: zipfile.ZipFile, name: str, dest: Path, mode: int | None = None) -> None:
    dest.parent.mkdir(parents=True, exist_ok=True)
    with zf.open(name) as src, dest.open("wb") as dst:
        shutil.copyfileobj(src, dst)
    if mode is not None:
        os.chmod(dest, mode)


def seed_from_apk(base_apk: Path) -> None:
    if not base_apk.is_file():
        raise FileNotFoundError(f"Base APK not found: {base_apk}")

    with zipfile.ZipFile(base_apk, "r") as zf:
        names = set(zf.namelist())

        missing = [k for k in SINGLE_ASSETS if k not in names]
        missing += [f"lib/arm64-v8a/{lib}" for lib in NATIVE_LIBS if f"lib/arm64-v8a/{lib}" not in names]
        if missing:
            raise RuntimeError("Base APK is missing required entries:\n  " + "\n  ".join(missing))

        # Gradle's stageRuntimeAssets copies tools/linuxfs/innoextract directly into runtimeAssets.
        inno_root = ROOT / "tools/linuxfs/innoextract"
        skip_entries = {
            "assets/" + p.relative_to(inno_root).as_posix()
            for p in inno_root.rglob("*")
            if p.is_file()
        }

        dir_counts: dict[str, int] = {}
        for prefix, out_dir in CLEAN_DIRS:
            if out_dir.exists():
                shutil.rmtree(out_dir)
            out_dir.mkdir(parents=True, exist_ok=True)
            count = 0
            for entry in sorted(names):
                if not entry.startswith(prefix) or entry.endswith("/") or entry in skip_entries:
                    continue
                rel = entry[len(prefix):]
                target = (out_dir / rel).resolve()
                if not str(target).startswith(str(out_dir.resolve()) + os.sep):
                    raise RuntimeError(f"Unsafe zip entry path: {entry}")
                safe_extract_entry(zf, entry, target)
                count += 1
            if count == 0:
                raise RuntimeError(f"Base APK has no entries under {prefix}")
            dir_counts[prefix] = count

        for entry, dest in SINGLE_ASSETS.items():
            safe_extract_entry(zf, entry, dest)

        jni_dir = ROOT / "app/src/main/jniLibs/arm64-v8a"
        jni_dir.mkdir(parents=True, exist_ok=True)
        for lib in NATIVE_LIBS:
            safe_extract_entry(zf, f"lib/arm64-v8a/{lib}", jni_dir / lib, mode=0o755)

    summary = ", ".join(f"{k}={v}" for k, v in dir_counts.items())
    print(f"Seeded runtime inputs from {base_apk.name}: {summary}, assets={len(SINGLE_ASSETS)}, jniLibs={len(NATIVE_LIBS)}")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-apk", required=True, type=Path, help="Path to previous release APK")
    args = parser.parse_args()
    seed_from_apk(args.base_apk)
    return 0


if __name__ == "__main__":
    sys.exit(main())
