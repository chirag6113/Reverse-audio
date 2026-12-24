"""Builds the app's Foli sprites from the two ChatGPT sheets (faces.png, poses.png).

faces.png -> foli_body_<mood> x5, foli_wing_l/r, foli_ant_l/r   (a layered rig: every part shares one 512 canvas)
poses.png -> foli_pose_<name> x6                                (whole-body pictures)
Both      -> foli_eyes_<look>: the parts for blinking, for every look with open eyes (see ../eyes.py)
Both      -> *_depth: a soft greyscale "how close to you" map used for 3D shading and turning.
Run:  python build.py            (add --preview <dir> to write check images)
"""
import sys
from pathlib import Path

import cv2
import numpy as np

sys.dont_write_bytecode = True
sys.path[:0] = [str(Path(__file__).parent), str(Path(__file__).parent.parent)]
import eyes as lids
from keying import bbox, cells, key, save

HERE = Path(__file__).parent
OUT = HERE.parent.parent / "app/src/main/res/drawable-nodpi"
MOODS = ["happy", "blink", "laugh", "surprised", "curious", "worried"]
POSES = ["wave", "point", "cheer", "read", "sleep", "love"]
N = 512
# Where the open eyes are, left then right: x, y, half width, half height.
EYES = {
    "happy": [(232, 240, 31, 33), (334, 236, 31, 33)], "surprised": [(230, 238, 32, 34), (332, 237, 32, 34)],
    "curious": [(230, 237, 29, 29), (335, 222, 29, 29)], "worried": [(232, 238, 34, 32), (328, 238, 34, 32)],
    "wave": [(252, 240, 31, 33), (348, 238, 31, 33)], "point": [(174, 207, 27, 32), (257, 240, 32, 34)], "read": [(255, 288, 32, 31), (350, 286, 32, 31)],
}
CLOSED = [(227, 248), (335, 247)]  # the closed lashes in the blink picture


def closed_for(blink, spots):
    """The blinking face moved, turned and scaled so its closed eyes lie over the given open ones."""
    (ax, ay), (bx, by) = CLOSED
    (cx, cy, _, r1), (dx, dy, _, r2) = spots
    k = complex(dx - cx, dy - cy) / complex(bx - ax, by - ay)
    drop = 8 * abs(k)  # lashes close a little below the middle
    x0, y0 = cx + 0.0, cy + drop
    m = np.array([[k.real, -k.imag, x0 - k.real * ax + k.imag * ay], [k.imag, k.real, y0 - k.imag * ax - k.real * ay]], np.float32)
    pre = np.dstack([blink[..., :3] * blink[..., 3:], blink[..., 3]]).astype(np.float32)
    w = cv2.warpAffine(pre, m, (N, N), flags=cv2.INTER_CUBIC)
    a = np.clip(w[..., 3:], 0, 1)
    return np.dstack([np.clip(w[..., :3] / np.maximum(a, 1e-3), 0, 1), a])


def save_eyes(name, face, blink):
    atlas, numbers = lids.build(face, closed_for(blink, EYES[name]), EYES[name], np.zeros((N, N), bool), sure=0.97 if name == "curious" else 0)
    save(atlas, OUT / f"foli_eyes_{name}.webp")
    (HERE / "eyes").mkdir(exist_ok=True); (HERE / "eyes" / f"{name}.txt").write_text(" ".join(map(str, numbers)))


def soft(mask, px=3):
    return cv2.GaussianBlur(mask.astype(np.float32), (0, 0), px)


def ellipse(cx, cy, rx, ry, angle=0):
    m = np.zeros((N, N), np.float32)
    cv2.ellipse(m, (int(cx), int(cy)), (int(rx), int(ry)), angle, 0, 360, 1, -1, cv2.LINE_AA)
    return m


def poly(points):
    m = np.zeros((N, N), np.float32)
    cv2.fillPoly(m, [np.array(points, np.int32)], 1, cv2.LINE_AA)
    return m


def register(cell, ref):
    """Lines a face up with the first one, so swapping faces doesn't make the body jump."""
    def grey(c):
        g = cv2.cvtColor((c[..., :3] * c[..., 3:]).astype(np.float32), cv2.COLOR_RGB2GRAY)
        return g
    x0, y0, x1, y1 = bbox(ref); a0, b0, a1, b1 = bbox(cell)
    s = ((a1 - a0) / (x1 - x0) + (b1 - b0) / (y1 - y0)) / 2
    warp = np.array([[s, 0, (a0 + a1) / 2 - s * (x0 + x1) / 2], [0, s, (b0 + b1) / 2 - s * (y0 + y1) / 2]], np.float32)
    # Ignore the face itself: only the body, wings and antennae should drive the match.
    care = ((1 - ellipse(277, 235, 105, 60)) * 255).astype(np.uint8)
    crit = (cv2.TERM_CRITERIA_EPS | cv2.TERM_CRITERIA_COUNT, 200, 1e-6)
    try:
        _, warp = cv2.findTransformECC(grey(ref), grey(cell), warp, cv2.MOTION_AFFINE, crit, care, 5)
    except cv2.error as e:
        print("  registration kept the bounding-box guess:", e.err)
    pre = np.dstack([cell[..., :3] * cell[..., 3:], cell[..., 3]]).astype(np.float32)
    w = cv2.warpAffine(pre, warp, (N, N), flags=cv2.INTER_CUBIC | cv2.WARP_INVERSE_MAP)
    a = np.clip(w[..., 3:], 0, 1)
    return np.dstack([np.clip(w[..., :3] / np.maximum(a, 1e-3), 0, 1), a])


def body_mask():
    head = ellipse(278, 211, 121, 97)
    neck = poly([(186, 262), (370, 262), (380, 300), (378, 345), (182, 345), (178, 300)])
    torso = np.maximum(ellipse(279, 372, 101, 74), ellipse(279, 392, 95, 60))
    feet = poly([(214, 415), (344, 415), (336, 500), (222, 500)])
    return np.clip(np.maximum.reduce([head, neck, torso, feet]), 0, 1)


def antenna_masks():
    left = poly([(120, 20), (246, 20), (262, 118), (258, 134), (244, 134), (120, 110)])
    right = poly([(304, 20), (440, 20), (440, 110), (318, 132), (302, 132), (298, 118)])
    return left, right


def part(img, mask):
    out = img.copy(); out[..., 3] = img[..., 3] * np.clip(mask, 0, 1); return out


def extend_under(img, wing, body):
    """Continues the wing a little way underneath the body, so there's no seam and no gap when it flaps."""
    solid = img[..., 3] > 0.97
    rows = np.arange(N)[:, None]
    near = cv2.dilate((wing > 0.5).astype(np.uint8), np.ones((3, 3)), iterations=30) > 0
    hidden = (body > 0.02) & solid & near & (rows > 165) & (rows < 412)
    rgb = (img[..., :3] * 255).astype(np.uint8)
    known = (wing > 0.98) & (body < 0.02)
    # Start filling a few pixels inside the wing, so body fur along the border isn't smeared across it.
    known = cv2.erode(known.astype(np.uint8), np.ones((3, 3)), iterations=3) > 0
    fill = cv2.inpaint(rgb, (~known & solid & near).astype(np.uint8), 5, cv2.INPAINT_TELEA) / 255.0
    mix = soft(hidden, 1.5)[..., None]
    out = img.copy()
    out[..., :3] = img[..., :3] * (1 - mix) + fill * mix
    out[..., 3] = np.clip(img[..., 3] * np.clip(wing + mix[..., 0], 0, 1), 0, 1)
    return out


def inflate(mask, power=0.5):
    d = cv2.distanceTransform((mask > 0.5).astype(np.uint8), cv2.DIST_L2, 5)
    d = d / max(d.max(), 1)
    return np.power(np.clip(d * (2 - d), 0, 1), power)


def save_depth(d, name):
    d = cv2.GaussianBlur(np.clip(d, 0, 1).astype(np.float32), (0, 0), 7)
    g = cv2.resize(d, (256, 256), interpolation=cv2.INTER_AREA)
    from PIL import Image
    Image.fromarray((g * 255).astype(np.uint8), "L").save(OUT / f"{name}.webp", "WEBP", quality=90, method=6)


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    faces = [c.astype(np.float32) for c in cells(key(HERE / "faces.png"))]
    ref = faces[0]
    faces = [ref] + [register(c, ref) for c in faces[1:]]
    body, (al, ar) = body_mask(), antenna_masks()
    ants = np.maximum(al, ar)
    b_soft = soft(body, 1.6)
    xs = np.arange(N)[None, :].repeat(N, 0)
    wings = np.clip(1 - body - ants, 0, 1)
    blink = faces[MOODS.index("blink")]
    for i, f in enumerate(faces):
        if MOODS[i] == "blink": continue
        whole = part(lids.heal(f), b_soft)
        save(whole, OUT / f"foli_body_{MOODS[i]}.webp")
        if MOODS[i] in EYES: save_eyes(MOODS[i], whole, blink)
    for side, half in (("l", xs < 278), ("r", xs >= 278)):
        w = extend_under(ref, wings * half, body)
        # Drop stray strands of tummy fur that ended up on the wing's side of the line.
        _, labels, stats, _ = cv2.connectedComponentsWithStats((w[..., 3] > 0.5).astype(np.uint8), connectivity=4)
        w[..., 3] *= cv2.dilate((labels == 1 + stats[1:, cv2.CC_STAT_AREA].argmax()).astype(np.uint8), np.ones((5, 5)))
        save(w, OUT / f"foli_wing_{side}.webp")
    for side, m in (("l", al), ("r", ar)):
        save(part(ref, soft(m, 1.2)), OUT / f"foli_ant_{side}.webp")
    # The rig's depth: round head and tummy, a muzzle and paws that stick out, thin wings behind.
    alpha = ref[..., 3]
    d = 0.16 * (alpha > 0.5) * wings
    head, tummy = inflate(ellipse(278, 211, 121, 97)), inflate(ellipse(279, 372, 101, 74))
    neck = inflate(ellipse(278, 300, 92, 62)) * 0.66
    d = np.maximum(d, np.maximum.reduce([head * 0.86, tummy * 0.72, neck]) * (alpha > 0.5))
    for cx, cy, r, k in ((285, 262, 52, .14), (232, 350, 34, .16), (333, 350, 34, .16)):
        yy, xx = np.mgrid[0:N, 0:N]
        d = d + k * np.exp(-(((xx - cx) ** 2 + (yy - cy) ** 2) / (2 * (r * .7) ** 2)))
    save_depth(d * (alpha > 0.3), "foli_rig_depth")

    for name, c in zip(POSES, cells(key(HERE / "poses.png"))):
        c = c.astype(np.float32)
        # Keep only the biggest shape, in case a neighbour's wing tip crosses the cell edge.
        count, labels, stats, _ = cv2.connectedComponentsWithStats((c[..., 3] > 0.08).astype(np.uint8), connectivity=8)
        keep = cv2.dilate((labels == 1 + stats[1:, cv2.CC_STAT_AREA].argmax()).astype(np.uint8), np.ones((5, 5)))
        c[..., 3] *= keep
        x0, y0, x1, y1 = bbox(c, 0.1)
        # Same centre line as the rig, feet on the same baseline.
        out = np.zeros_like(c)
        dx, dy = int(round(N / 2 + 20 - (x0 + x1) / 2)), int(round((484 if name != "sleep" else 470) - y1))
        dx = max(-x0, min(dx, N - x1)); dy = max(-y0, min(dy, N - y1))
        out[y0 + dy:y1 + dy, x0 + dx:x1 + dx] = c[y0:y1, x0:x1]
        out = lids.heal(out)
        save(out, OUT / f"foli_pose_{name}.webp")
        if name in EYES: save_eyes(name, out, blink)
        save_depth(inflate(out[..., 3], 0.6) * 0.8, f"foli_pose_{name}_depth")

    if "--preview" in sys.argv:
        preview(Path(sys.argv[sys.argv.index("--preview") + 1]))


def preview(where):
    from PIL import Image
    load = lambda n: Image.open(OUT / f"{n}.webp").convert("RGBA")
    bg = lambda: Image.new("RGBA", (N, N), (0x15, 0x09, 0x10, 255))

    def rig(mood, wing=1.0, tilt=0):
        c = bg()
        for side, pivot in (("l", 190), ("r", 366)):
            w = load(f"foli_wing_{side}")
            m = (1 / wing, 0, pivot - pivot / wing, 0, 1, 0)
            c.alpha_composite(w.transform((N, N), Image.AFFINE, m, Image.BICUBIC))
        c.alpha_composite(load(f"foli_body_{mood}"))
        for side, p in (("l", (252, 134)), ("r", (308, 132))):
            c.alpha_composite(load(f"foli_ant_{side}").rotate(tilt if side == "l" else -tilt, Image.BICUBIC, center=p))
        return c
    row1 = [rig("happy"), rig("curious", .8, 5), rig("laugh", .6, -8), rig("surprised", .45, 10)]
    row2 = [bg() for _ in range(4)]
    for r, p in zip(row2, ["wave", "point", "cheer", "sleep"]): r.alpha_composite(load(f"foli_pose_{p}"))
    row3 = [bg(), bg(), load("foli_rig_depth").resize((N, N)), load("foli_pose_wave_depth").resize((N, N))]
    row3[0].alpha_composite(load("foli_pose_read")); row3[1].alpha_composite(load("foli_pose_love"))
    sheet = Image.new("RGB", (N * 4, N * 3))
    for y, row in enumerate((row1, row2, row3)):
        for x, im in enumerate(row): sheet.paste(im.convert("RGB"), (x * N, y * N))
    sheet.resize((1536, 1152), Image.LANCZOS).save(where / "rig.png")


if __name__ == "__main__":
    main()
