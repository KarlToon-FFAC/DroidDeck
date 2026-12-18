#!/usr/bin/env python3
"""Local (non-CI) builds must pin every add-on pack to a published Droid-Deck/DroidDeck-Components release.

Without a pin, app/build.gradle writes an empty PACK_<NAME>_SHA256 and AddonPack fails immediately with
"this build has no pack" (the Linux runtime install needs the proot and directaudio packs).
"""
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PINS = ROOT / "tools" / "packs" / "published-pins.env"
BUILD = ROOT / "app" / "build.gradle"


def read_pins():
    pins = {}
    for line in PINS.read_text().splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        pins[key.strip()] = value.strip()
    return pins


def pack_names():
    m = re.search(r"def addonPacks = \[([^\]]+)\]", BUILD.read_text())
    assert m, "addonPacks list not found in app/build.gradle"
    return re.findall(r"'([a-z0-9]+)'", m.group(1))


class PublishedPackPinsTest(unittest.TestCase):
    def test_every_addon_pack_has_a_published_pin(self):
        pins = read_pins()
        names = pack_names()
        self.assertIn("directaudio", names)
        self.assertIn("proot", names)
        for name in names:
            key = name.upper()
            sha = pins.get(f"{key}_PACK_SHA256", "")
            size = pins.get(f"{key}_PACK_SIZE", "")
            self.assertRegex(sha, r"^[0-9a-f]{64}$", f"{name}: missing or invalid pinned SHA-256")
            self.assertTrue(size.isdigit() and int(size) > 0, f"{name}: missing or invalid pinned size")

    def test_proot_pin_matches_existing_proot_release_env(self):
        pins = read_pins()
        env = (ROOT / "tools" / "packs" / "proot" / "release.env").read_text()
        self.assertIn(pins["PROOT_PACK_SHA256"], env)

    def test_local_build_falls_back_to_published_pins(self):
        text = BUILD.read_text()
        self.assertIn("tools/packs/published-pins.env", text)
        self.assertIn('publishedPackPins[pinKey + "_PACK_SHA256"]', text)


if __name__ == "__main__":
    unittest.main()
