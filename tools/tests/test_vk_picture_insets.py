import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import unittest

from tools.tests.test_vk_pending_completion import function

TESTS = Path(__file__).resolve().parent
SRC = TESTS.parents[1] / "app/src/main/cpp/waylandcomp/src"

HARNESS = r'''
#include <assert.h>
#include <math.h>

%(clamp)s
%(apply)s

static void check_rect(int bx, int by, int bw, int bh,
                       int l, int t, int r, int b,
                       int ex, int ey, int ew, int eh) {
    int rx = -1, ry = -1, rw = -1, rh = -1;
    apply_safe_insets(bx, by, bw, bh, l, t, r, b, &rx, &ry, &rw, &rh);
    assert(rx == ex && ry == ey && rw == ew && rh == eh);
}

int main(void) {
    int l, t, r, b;

    check_rect(0, 0, 2400, 1080, 0, 0, 0, 0, 0, 0, 2400, 1080);
    check_rect(0, 540, 2400, 540, 0, 0, 0, 0, 0, 540, 2400, 540);

    check_rect(0, 0, 2400, 1080, 500, 0, 500, 0, 120, 0, 2160, 1080);

    check_rect(10, 20, 2000, 1000, 250, 100, 750, 400, 60, 30, 1800, 950);

    l = 9000; t = 4001; r = 0; b = 0;
    clamp_insets_bp(&l, &t, &r, &b);
    assert(l == 4000 && t == 4000 && r == 0 && b == 0);

    l = 4000; t = 3800; r = 4000; b = 3800;
    clamp_insets_bp(&l, &t, &r, &b);
    assert(l >= 0 && l <= 4000 && r >= 0 && r <= 4000 && l + r <= 7000);
    assert(t >= 0 && t <= 4000 && b >= 0 && b <= 4000 && t + b <= 7000);
    assert(l == 3500 && r == 3500 && t == 3500 && b == 3500);

    l = 5000; t = 3200; r = 3500; b = 4500;
    clamp_insets_bp(&l, &t, &r, &b);
    assert(l >= 0 && l <= 4000 && r >= 0 && r <= 4000 && l + r == 7000);
    assert(t >= 0 && t <= 4000 && b >= 0 && b <= 4000 && t + b == 7000);
    assert(l == (4000 * 7000) / 7500 && r == 7000 - l);
    assert(t == (3200 * 7000) / 7200 && b == 7000 - t);

    l = -100; t = -1; r = -5000; b = 100;
    clamp_insets_bp(&l, &t, &r, &b);
    assert(l == 0 && t == 0 && r == 0 && b == 100);
    check_rect(0, 0, 1000, 500, -500, -250, -1, -999, 0, 0, 1000, 500);

    for (int w = 1; w <= 16; w++) {
        for (int h = 1; h <= 16; h++) {
            int rx = 0, ry = 0, rw = 0, rh = 0;
            apply_safe_insets(0, 0, w, h, 4000, 4000, 4000, 4000, &rx, &ry, &rw, &rh);
            assert(rw > 0 && rh > 0);
            assert(rx >= 0 && ry >= 0 && rx + rw <= w && ry + rh <= h);
        }
    }

    return 0;
}
'''


class VkPictureInsetsTest(unittest.TestCase):
    def test_clamp_and_apply_safe_insets(self):
        compiler = shutil.which(os.environ.get("CC", "cc"))
        if not compiler:
            self.fail("A C compiler is required for vk picture insets tests")
        vk = (SRC / "vk_present.c").read_text()
        source = HARNESS % {
            "clamp": function(vk, "clamp_insets_bp"),
            "apply": function(vk, "apply_safe_insets"),
        }
        with tempfile.TemporaryDirectory(prefix="droiddeck-vk-insets-") as tmp:
            c_file = Path(tmp) / "picture_insets_test.c"
            exe = Path(tmp) / "picture_insets_test"
            c_file.write_text(source)
            built = subprocess.run(
                [compiler, "-std=c11", "-Wall", "-Wextra", "-Werror", "-UNDEBUG", str(c_file), "-lm", "-o", str(exe)],
                capture_output=True,
                text=True,
            )
            self.assertEqual(built.returncode, 0, built.stdout + built.stderr)
            ran = subprocess.run([str(exe)], capture_output=True, text=True, timeout=30)
            self.assertEqual(ran.returncode, 0, ran.stdout + ran.stderr)

    def test_update_map_tracks_insets_and_safe_rect_alignments(self):
        body = function((SRC / "vk_present.c").read_text(), "update_map")
        self.assertRegex(body, r"const\s+int\s+has_insets\s*=\s*il_bp\s*>\s*0\s*\|\|\s*it_bp\s*>\s*0\s*\|\|\s*ir_bp\s*>\s*0\s*\|\|\s*ib_bp\s*>\s*0\s*;")
        self.assertRegex(body, r"g_game_picture_placed\s*=\s*has_insets\s*\|\|")
        self.assertIn("g_map.inset_l == il_bp && g_map.inset_t == it_bp", body)
        self.assertIn("g_map.inset_r == ir_bp && g_map.inset_b == ib_bp", body)
        self.assertRegex(body, r"if\s*\(align\s*==\s*VKP_ALIGN_PICTURE_TOP\)\s*g_map\.off_y\s*=\s*\(float\)g_map\.ry\s*;")
        self.assertRegex(body, r"else\s+if\s*\(align\s*==\s*VKP_ALIGN_PICTURE_BOTTOM\)\s*g_map\.off_y\s*=\s*\(float\)\(g_map\.ry\s*\+\s*g_map\.rh\)\s*-\s*scene_h\s*\*\s*g_map\.ky\s*;")
        self.assertRegex(body, r"else\s+if\s*\(align\s*==\s*VKP_ALIGN_PICTURE_LEFT\)\s*g_map\.off_x\s*=\s*\(float\)g_map\.rx\s*;")
        self.assertRegex(body, r"else\s+if\s*\(align\s*==\s*VKP_ALIGN_PICTURE_RIGHT\)\s*g_map\.off_x\s*=\s*\(float\)\(g_map\.rx\s*\+\s*g_map\.rw\)\s*-\s*scene_w\s*\*\s*g_map\.kx\s*;")
        self.assertRegex(body, r"else\s+if\s*\(align\s*==\s*VKP_ALIGN_PICTURE_LEFT\)\s*\{\s*g_map\.off_x\s*=\s*\(float\)g_map\.rx\s*;")
        self.assertRegex(body, r"else\s+if\s*\(align\s*==\s*VKP_ALIGN_PICTURE_RIGHT\)\s*\{\s*g_map\.off_x\s*=\s*\(float\)\(g_map\.rx\s*\+\s*g_map\.rw\)\s*-\s*image_w\s*;")
        self.assertRegex(body, r"else\s+if\s*\(align\s*==\s*VKP_ALIGN_PICTURE_TOP\)\s*\{\s*g_map\.off_y\s*=\s*\(float\)g_map\.ry\s*;")
        self.assertRegex(body, r"else\s+if\s*\(align\s*==\s*VKP_ALIGN_PICTURE_BOTTOM\)\s*\{\s*g_map\.off_y\s*=\s*\(float\)\(g_map\.ry\s*\+\s*g_map\.rh\)\s*-\s*image_h\s*;")
        self.assertIsNone(re.search(r"VKP_ALIGN_PICTURE_(?:LEFT|RIGHT)\)\s*\{\s*g_map\.off_x\s*=\s*(?:0|W)", body))
        self.assertIsNone(re.search(r"VKP_ALIGN_PICTURE_(?:TOP|BOTTOM)\)\s*\{\s*g_map\.off_y\s*=\s*(?:0|H)", body))


if __name__ == "__main__":
    unittest.main()
