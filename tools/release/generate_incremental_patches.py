#!/usr/bin/env python3
"""
Generate and verify bit-exact incremental APK update patches (DDDP v1) for DroidDeck.

Format (all multi-byte integers are big-endian):
  Header (uncompressed, 77 bytes):
    4B  magic: b"DDDP"
    1B  version: 1
    32B base_sha256   (SHA-256 of old.apk)
    32B target_sha256 (SHA-256 of new.apk)
    8B  target_size   (uint64 byte length of new.apk)
  Body (GZIP stream of opcodes):
    0x01 + uint64(old_offset) + uint64(length) : COPY bytes from old.apk
    0x02 + uint64(length) + <length bytes>     : LITERAL bytes
    0x00                                       : EOF

Because Android APKs are ZIP archives where ~95%+ of bytes (native libs, runtime
assets, icons) are unchanged ZIP entry payloads across releases, matching both
full local entries and entry payloads (independent of ZIP timestamps/extra
fields) shrinks a ~111 MiB APK update down to a few MB while reconstructing the
exact signed target APK byte-for-byte.

Usage examples:
  # Single pair:
  python3 tools/release/generate_incremental_patches.py \
      --old DroidDeck-0.8.0085-T2.apk \
      --new DroidDeck-0.8.0085-T3.apk \
      --out DroidDeck-0.8.0085-T3.from-0.8.0085-T2.dddp --verify

  # Release batch mode (generates patches from up to N recent APKs + SHA256SUMS):
  python3 tools/release/generate_incremental_patches.py \
      --new /workspace/droiddeck-release/DroidDeck-0.8.0085-T3.apk \
      --new-version 0.8.0085-T3 \
      --base-dir /workspace/droiddeck-release \
      --out-dir /workspace/droiddeck-release \
      --max-bases 3 --verify

  # Apply a patch:
  python3 tools/release/generate_incremental_patches.py \
      --apply old.apk patch.dddp reconstructed.apk
"""
import argparse
import gzip
import hashlib
import os
import re
import struct
import sys
import zipfile

MAGIC = b"DDDP"
VERSION = 1
OP_EOF = 0x00
OP_COPY = 0x01
OP_DATA = 0x02
MIN_COPY_LEN = 512
CHUNK_SIZE = 256 * 1024

APK_NAME_RE = re.compile(r"^DroidDeck-([0-9][0-9A-Za-z._-]*).apk$")
T_SUFFIX_RE = re.compile(r"^(.*?)(?:-T([0-9]+))?$", re.IGNORECASE)


def version_sort_key(ver: str):
    cleaned = ver.lstrip("vV")
    m = T_SUFFIX_RE.match(cleaned)
    base_part = m.group(1) if m else cleaned
    t_num = int(m.group(2)) if (m and m.group(2) is not None) else 0
    nums = [int(p) if p.isdigit() else 0 for p in re.split(r"[.-]", base_part) if p]
    return (nums, t_num)


def sha256_file(path: str) -> bytes:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        while True:
            buf = f.read(CHUNK_SIZE)
            if not buf:
                break
            h.update(buf)
    return h.digest()


def sha256_span(f, offset: int, length: int) -> bytes:
    h = hashlib.sha256()
    f.seek(offset)
    remaining = length
    while remaining > 0:
        buf = f.read(min(CHUNK_SIZE, remaining))
        if not buf:
            break
        h.update(buf)
        remaining -= len(buf)
    return h.digest()


def zip_entry_spans(path: str):
    """Return sorted list of (local_header_off, payload_off, payload_len, end_off) for ZIP entries."""
    spans = []
    with zipfile.ZipFile(path, "r") as zf, open(path, "rb") as raw:
        infos = sorted(zf.infolist(), key=lambda i: i.header_offset)
        for info in infos:
            off = info.header_offset
            raw.seek(off)
            hdr = raw.read(30)
            if len(hdr) < 30 or hdr[:4] != b"PK\x03\x04":
                continue
            name_len, extra_len = struct.unpack("<HH", hdr[26:30])
            payload_off = off + 30 + name_len + extra_len
            payload_len = info.compress_size
            end_off = payload_off + payload_len
            spans.append((off, payload_off, payload_len, end_off))
    return spans


def write_data(gz, raw_file, offset: int, length: int):
    if length <= 0:
        return
    gz.write(struct.pack(">BQ", OP_DATA, length))
    raw_file.seek(offset)
    remaining = length
    while remaining > 0:
        buf = raw_file.read(min(CHUNK_SIZE, remaining))
        if not buf:
            raise EOFError("Unexpected EOF reading target APK")
        gz.write(buf)
        remaining -= len(buf)


def create_delta(old_path: str, new_path: str, out_path: str):
    base_sha = sha256_file(old_path)
    target_sha = sha256_file(new_path)
    target_size = os.path.getsize(new_path)

    old_spans = zip_entry_spans(old_path)
    new_spans = zip_entry_spans(new_path)

    # Index old APK full entries and payloads by (length, sha256) -> offset.
    old_index = {}
    with open(old_path, "rb") as old_f:
        for hdr_off, pay_off, pay_len, end_off in old_spans:
            full_len = end_off - hdr_off
            if full_len >= MIN_COPY_LEN:
                key = (full_len, sha256_span(old_f, hdr_off, full_len))
                old_index.setdefault(key, hdr_off)
            if pay_len >= MIN_COPY_LEN:
                key = (pay_len, sha256_span(old_f, pay_off, pay_len))
                old_index.setdefault(key, pay_off)

    copied_bytes = 0
    literal_bytes = 0
    ops = []  # list of (OP_COPY, old_off, length) or (OP_DATA, new_off, length)

    def add_copy(old_off: int, length: int):
        nonlocal copied_bytes
        if length <= 0:
            return
        copied_bytes += length
        if ops and ops[-1][0] == OP_COPY and ops[-1][1] + ops[-1][2] == old_off:
            ops[-1] = (OP_COPY, ops[-1][1], ops[-1][2] + length)
        else:
            ops.append((OP_COPY, old_off, length))

    def add_data(new_off: int, length: int):
        nonlocal literal_bytes
        if length <= 0:
            return
        literal_bytes += length
        if ops and ops[-1][0] == OP_DATA and ops[-1][1] + ops[-1][2] == new_off:
            ops[-1] = (OP_DATA, ops[-1][1], ops[-1][2] + length)
        else:
            ops.append((OP_DATA, new_off, length))

    cursor = 0
    with open(new_path, "rb") as new_f:
        for hdr_off, pay_off, pay_len, end_off in new_spans:
            if hdr_off < cursor:
                continue
            if hdr_off > cursor:
                add_data(cursor, hdr_off - cursor)
                cursor = hdr_off

            full_len = end_off - hdr_off
            matched = False
            if full_len >= MIN_COPY_LEN:
                key = (full_len, sha256_span(new_f, hdr_off, full_len))
                old_off = old_index.get(key)
                if old_off is not None:
                    add_copy(old_off, full_len)
                    cursor = end_off
                    matched = True

            if not matched and pay_len >= MIN_COPY_LEN:
                key = (pay_len, sha256_span(new_f, pay_off, pay_len))
                old_off = old_index.get(key)
                if old_off is not None:
                    if pay_off > cursor:
                        add_data(cursor, pay_off - cursor)
                    add_copy(old_off, pay_len)
                    cursor = end_off
                    matched = True

            if not matched:
                add_data(cursor, end_off - cursor)
                cursor = end_off

        if cursor < target_size:
            add_data(cursor, target_size - cursor)

        os.makedirs(os.path.dirname(os.path.abspath(out_path)), exist_ok=True)
        with open(out_path, "wb") as out_f:
            out_f.write(MAGIC)
            out_f.write(struct.pack(">B", VERSION))
            out_f.write(base_sha)
            out_f.write(target_sha)
            out_f.write(struct.pack(">Q", target_size))
            with gzip.GzipFile(fileobj=out_f, mode="wb", compresslevel=6, mtime=0) as gz:
                for op in ops:
                    if op[0] == OP_COPY:
                        gz.write(struct.pack(">BQQ", OP_COPY, op[1], op[2]))
                    else:
                        write_data(gz, new_f, op[1], op[2])
                gz.write(struct.pack(">B", OP_EOF))

    patch_size = os.path.getsize(out_path)
    return {
        "base_sha256": base_sha.hex(),
        "target_sha256": target_sha.hex(),
        "target_size": target_size,
        "patch_size": patch_size,
        "copied_bytes": copied_bytes,
        "literal_bytes": literal_bytes,
        "patch_sha256": sha256_file(out_path).hex(),
    }


def apply_delta(old_path: str, patch_path: str, out_path: str):
    actual_base_sha = sha256_file(old_path)
    with open(patch_path, "rb") as pf:
        magic = pf.read(4)
        if magic != MAGIC:
            raise ValueError(f"Invalid magic: {magic!r}")
        (version,) = struct.unpack(">B", pf.read(1))
        if version != VERSION:
            raise ValueError(f"Unsupported version: {version}")
        expected_base_sha = pf.read(32)
        expected_target_sha = pf.read(32)
        (expected_target_size,) = struct.unpack(">Q", pf.read(8))
        if actual_base_sha != expected_base_sha:
            raise ValueError("Base APK SHA-256 mismatch")

        h = hashlib.sha256()
        written = 0
        with open(old_path, "rb") as old_f, open(out_path, "wb") as out_f:
            with gzip.GzipFile(fileobj=pf, mode="rb") as gz:
                while True:
                    op_b = gz.read(1)
                    if not op_b:
                        raise EOFError("Truncated DDDP stream")
                    op = op_b[0]
                    if op == OP_EOF:
                        break
                    elif op == OP_COPY:
                        old_off, length = struct.unpack(">QQ", gz.read(16))
                        old_f.seek(old_off)
                        rem = length
                        while rem > 0:
                            buf = old_f.read(min(CHUNK_SIZE, rem))
                            if not buf:
                                raise EOFError("Unexpected EOF in base APK")
                            out_f.write(buf)
                            h.update(buf)
                            written += len(buf)
                            rem -= len(buf)
                    elif op == OP_DATA:
                        (length,) = struct.unpack(">Q", gz.read(8))
                        rem = length
                        while rem > 0:
                            buf = gz.read(min(CHUNK_SIZE, rem))
                            if not buf:
                                raise EOFError("Truncated literal data")
                            out_f.write(buf)
                            h.update(buf)
                            written += len(buf)
                            rem -= len(buf)
                    else:
                        raise ValueError(f"Unknown opcode: {op}")
        if written != expected_target_size:
            raise ValueError(f"Size mismatch: got {written}, expected {expected_target_size}")
        if h.digest() != expected_target_sha:
            raise ValueError("Reconstructed APK SHA-256 mismatch")


def discover_bases(base_dir: str, new_path: str, new_version: str, max_bases: int):
    new_abs = os.path.abspath(new_path)
    candidates = []
    for entry in os.listdir(base_dir):
        m = APK_NAME_RE.match(entry)
        if not m:
            continue
        ver = m.group(1)
        full = os.path.abspath(os.path.join(base_dir, entry))
        if full == new_abs or ver == new_version:
            continue
        if not os.path.isfile(full):
            continue
        candidates.append((ver, full))
    candidates.sort(key=lambda item: version_sort_key(item[0]), reverse=True)
    return candidates[:max_bases]


def verify_patch(old_apk: str, patch_path: str):
    tmp_out = patch_path + ".verify.apk"
    try:
        apply_delta(old_apk, patch_path, tmp_out)
    finally:
        if os.path.exists(tmp_out):
            os.remove(tmp_out)


def main():
    parser = argparse.ArgumentParser(description="Generate and verify DroidDeck DDDP v1 incremental APK patches.")
    parser.add_argument("--apply", nargs=3, metavar=("OLD_APK", "PATCH", "OUT_APK"), help="Apply a DDDP patch to OLD_APK")
    parser.add_argument("--old", help="Single-pair mode: base APK path")
    parser.add_argument("--new", help="Target (new) APK path")
    parser.add_argument("--out", help="Single-pair mode: output .dddp patch path")
    parser.add_argument("--new-version", help="Batch mode: target release version (e.g. 0.8.0085-T3)")
    parser.add_argument("--base-dir", help="Batch mode: directory containing previous DroidDeck-*.apk files")
    parser.add_argument("--base", action="append", default=[], metavar="VER=PATH", help="Explicit base version=path pair")
    parser.add_argument("--out-dir", help="Batch mode: output directory for .dddp patches and SHA256SUMS")
    parser.add_argument("--max-bases", type=int, default=3, help="Maximum recent base APKs to patch from (default: 3)")
    parser.add_argument("--verify", action="store_true", help="Self-verify every patch reproduces the exact target APK")
    args = parser.parse_args()

    if args.apply:
        apply_delta(args.apply[0], args.apply[1], args.apply[2])
        print(f"Applied and verified: {args.apply[2]}")
        return

    if args.old and args.new and args.out:
        stats = create_delta(args.old, args.new, args.out)
        ratio = (stats["patch_size"] / max(1, stats["target_size"])) * 100.0
        print(
            f"Delta created: {args.out} "
            f"({stats['patch_size']:,} B = {ratio:.1f}% of {stats['target_size']:,} B; "
            f"copied {stats['copied_bytes']:,} B, literal {stats['literal_bytes']:,} B)"
        )
        if args.verify:
            verify_patch(args.old, args.out)
            print("Delta verify: OK (bit-exact SHA-256 match)")
        return

    if args.new and args.new_version and args.out_dir:
        bases = []
        for item in args.base:
            if "=" not in item:
                parser.error(f"Invalid --base value (expected VER=PATH): {item}")
            ver, path = item.split("=", 1)
            bases.append((ver.strip(), path.strip()))
        if args.base_dir:
            seen = {ver for ver, _ in bases}
            for ver, path in discover_bases(args.base_dir, args.new, args.new_version, args.max_bases):
                if ver not in seen:
                    bases.append((ver, path))
                    seen.add(ver)
        bases = bases[: args.max_bases]

        os.makedirs(args.out_dir, exist_ok=True)
        checksums = [(sha256_file(args.new).hex(), os.path.basename(args.new))]
        for base_ver, base_path in bases:
            patch_name = f"DroidDeck-{args.new_version}.from-{base_ver}.dddp"
            patch_path = os.path.join(args.out_dir, patch_name)
            stats = create_delta(base_path, args.new, patch_path)
            ratio = (stats["patch_size"] / max(1, stats["target_size"])) * 100.0
            print(
                f"[{base_ver} -> {args.new_version}] {patch_name}: "
                f"{stats['patch_size']:,} B ({ratio:.2f}% of {stats['target_size']:,} B; "
                f"copied {stats['copied_bytes']:,} B, literal {stats['literal_bytes']:,} B)"
            )
            if args.verify:
                verify_patch(base_path, patch_path)
                print(f"[{base_ver} -> {args.new_version}] verify: OK (bit-exact SHA-256 match)")
            checksums.append((stats["patch_sha256"], patch_name))

        sums_path = os.path.join(args.out_dir, f"SHA256SUMS-{args.new_version}.txt")
        with open(sums_path, "w", encoding="utf-8") as sf:
            for digest, name in checksums:
                sf.write(f"{digest}  {name}\n")
        print(f"Wrote checksums: {sums_path}")
        return

    parser.print_help(sys.stderr)
    sys.exit(2)


if __name__ == "__main__":
    main()
