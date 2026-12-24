"""Builds the app's eggs and buddies from the ChatGPT sheets in this folder.

eggs.png      -> egg_<egg>, egg_<egg>_depth                       (384x480, standing on the same line)
<egg>.png     -> buddy_<egg>_<stage>_{calm,joy,talk,depth}        (stages 2..5, 512x512)
                 buddy_<egg>_<stage>_eyes                         (the parts for blinking, see ../eyes.py)
The sheets hold two pictures per age: calm and laughing. Talking is the calm face with the laughing mouth, and
blinking borrows the laughing eyes' lashes. So every frame is the same creature in the same place.
Run:  python build.py [eggs love dream ...] [--preview <dir>]     (no names = everything)
"""
import sys
from pathlib import Path

import cv2
import numpy as np
from PIL import Image
from scipy import ndimage as nd

HERE = Path(__file__).parent
sys.path.insert(0, str(HERE.parent))
import eyes as lids

OUT = HERE.parent.parent / "app/src/main/res/drawable-nodpi"
PANEL = HERE.parent.parent.parent / "backend/public/characters"
EGGS = ["love", "dream", "nature", "mystic", "sunshine", "crystal"]
N, FEET = 512, 498


def key(rgb):
    """Flat green or magenta background -> float RGBA, with soft fur edges and no coloured fringe."""
    rgb = rgb.astype(np.float32)
    bg = np.median(np.concatenate([rgb[:8, :8].reshape(-1, 3), rgb[-8:, -8:].reshape(-1, 3), rgb[:8, -8:].reshape(-1, 3)]), 0)
    green = bg[1] > bg[0]
    def screen(c):
        r, g, b = c[..., 0], c[..., 1], c[..., 2]
        return g - np.maximum(r, b) if green else np.minimum(r, b) - g
    k, kb = screen(rgb), screen(bg[None, None])[0, 0]
    alpha = np.clip((kb * 0.92 - k) / (kb * 0.92 - 8), 0, 1)
    # Pink blossoms and rosy cheeks are a little magenta themselves. Away from the edge everything is solid.
    away = cv2.distanceTransform((k < kb * 0.55).astype(np.uint8), cv2.DIST_L2, 5)
    alpha = np.maximum(alpha, np.clip((away - 3) / 3, 0, 1))
    # Shadows and glows painted onto the screen are darker, but still purely its colour. They aren't the creature.
    pure = k / np.maximum(rgb.max(-1), 1)
    alpha = alpha * np.clip((0.66 - pure) / 0.18, 0, 1)
    a = np.maximum(alpha, 1e-3)[..., None]
    fg = np.clip((rgb - (1 - a) * bg) / a, 0, 255)
    edge = np.clip(1 - (away - 4) / 5, 0, 1)
    if green:
        fg[..., 1] = np.minimum(fg[..., 1], np.maximum(fg[..., 0], fg[..., 2]) * 0.99 + 1)
    else:
        spill = np.clip(np.minimum(fg[..., 0], fg[..., 2]) - fg[..., 1], 0, 255) * edge
        fg[..., 0] -= spill * 0.9
        fg[..., 2] -= spill * 0.9
    # The outermost pixels still carry a tint of the screen: give them the colour of the fur just inside.
    dist, (iy, ix) = nd.distance_transform_edt(away < 5, return_indices=True)
    inside = cv2.GaussianBlur(fg[iy, ix], (0, 0), 1.2)
    m = (np.clip(1 - (away - 1.5) / 3, 0, 1) * np.clip((11 - dist) / 3, 0, 1))[..., None]
    fg = fg * (1 - m) + inside * m
    return np.dstack([fg / 255, alpha])


def figures(img):
    """The sheet's figures as (box, pixels), top row first, left to right. Small floating parts stay with their owner."""
    solid = nd.binary_opening(img[..., 3] > 0.35, iterations=1)
    lab, n = nd.label(solid)
    boxes = nd.find_objects(lab)
    area = nd.sum(solid, lab, range(1, n + 1))
    big = [i for i in range(n) if area[i] > 20_000]
    big.sort(key=lambda i: (boxes[i][0].start > img.shape[0] * 0.44, boxes[i][1].start))
    out = []
    for i in big:
        mask = lab == i + 1
        ys, xs = boxes[i]
        for j in range(n):  # a halo or a spark above the head
            if j != i and 60 < area[j] < 20_000:
                y, x = boxes[j]
                if x.start >= xs.start - 8 and x.stop <= xs.stop + 8 and ys.start - 60 < y.stop <= ys.stop:
                    mask |= lab == j + 1
        mask = cv2.dilate(mask.astype(np.uint8), np.ones((9, 9))) > 0
        f = img.copy()
        f[..., 3] *= mask
        yy, xx = np.where(f[..., 3] > 0.3)
        out.append(((xx.min(), yy.min(), xx.max() + 1, yy.max() + 1), f))
    return out


def pre(c):
    return np.dstack([c[..., :3] * c[..., 3:], c[..., 3]]).astype(np.float32)


def unpre(w):
    a = np.clip(w[..., 3:], 0, 1)
    return np.dstack([np.clip(w[..., :3] / np.maximum(a, 1e-3), 0, 1), a])


def grey(c):
    return cv2.cvtColor((c[..., :3] * c[..., 3:]).astype(np.float32), cv2.COLOR_RGB2GRAY)


def place(fig, w=N, h=N, feet=FEET, tall=478, wide=500):
    """Puts a figure on its own canvas, standing on `feet`, as large as fits. Returns the canvas and the transform."""
    (x0, y0, x1, y1), img = fig
    s = min(tall / (y1 - y0), wide / (x1 - x0))
    warp = np.array([[1 / s, 0, (x0 + x1) / 2 - w / 2 / s], [0, 1 / s, y1 - feet / s]], np.float32)
    return warp, sample(img, warp, w, h), s


def sample(img, warp, w=N, h=N):
    return unpre(cv2.warpAffine(pre(img), warp, (w, h), flags=cv2.INTER_CUBIC | cv2.WARP_INVERSE_MAP))


def crisp(c, amount):
    """Small babies are enlarged; a light sharpening keeps their fur from going soft."""
    rgb = c[..., :3].astype(np.float32)
    c = c.copy()
    c[..., :3] = np.clip(rgb + (rgb - cv2.GaussianBlur(rgb, (0, 0), 1.6)) * amount, 0, 1)
    return c


def register(img, warp, ref):
    """Fine-tunes the laughing figure's placement so that everything but the face matches the calm one."""
    first = sample(img, warp)
    h = np.where(ref[..., 3] > 0.5)
    top, bottom = h[0].min(), h[0].max()
    care = np.full((N, N), 255, np.uint8)
    care[int(top + (bottom - top) * 0.25):int(top + (bottom - top) * 0.72), 140:372] = 0
    try:
        cc, w = cv2.findTransformECC(grey(ref), grey(first), np.eye(2, 3, dtype=np.float32), cv2.MOTION_AFFINE, (3, 200, 1e-6), care, 5)
    except cv2.error as e:
        print("  kept the first guess:", e.err)
        return warp, 0
    return (np.vstack([warp, [0, 0, 1]]) @ np.vstack([w, [0, 0, 1]]))[:2].astype(np.float32), cc


def face_masks(calm, joy):
    """Where the eyes and the mouth are: the two biggest changes side by side, and the one below them."""
    d = np.abs(calm[..., :3] - joy[..., :3]).max(-1) * np.minimum(calm[..., 3], joy[..., 3])
    change = joy[..., :3].mean(-1) - calm[..., :3].mean(-1)  # open eyes are darker than the lids that cover them
    pair = None
    for need in (0.30, 0.22, 0.15, 0.10):
        eyes = cv2.morphologyEx(((d > 0.2) & (change > need)).astype(np.uint8), cv2.MORPH_CLOSE, np.ones((7, 7)))
        eyes = cv2.morphologyEx(eyes, cv2.MORPH_OPEN, cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (11, 11)))
        lab, n = nd.label(eyes)
        info = [(nd.center_of_mass(lab == i + 1), int((lab == i + 1).sum()), i + 1) for i in range(n)]
        for (yi, xi), ai, i in info:
            for (yj, xj), aj, j in info:
                if xi < xj and abs(yi - yj) < 34 and 60 < xj - xi < 200 and min(ai, aj) > 0.3 * max(ai, aj) and 120 < yi < 340:
                    score = ai + aj - abs(yi - yj) * 25 - abs((xi + xj) / 2 - 236) * 8
                    if pair is None or score > pair[0]: pair = (score, *[tuple(f(np.where(lab == q)[ax]) for f in (np.min, np.max) for ax in (1, 0)) for q in (i, j)])
        if pair: break
    if pair is None: raise SystemExit("eyes not found")
    left, right = pair[1:]
    cx, gap = (left[0] + left[2] + right[0] + right[2]) / 4, (right[0] + right[2] - left[0] - left[2]) / 2
    eye_y = (left[1] + left[3] + right[1] + right[3]) / 4
    yy, xx = np.mgrid[0:N, 0:N]
    # The mouth: the biggest change below the eyes, near the middle.
    zone = (yy > eye_y + gap * 0.3) & (yy < eye_y + gap * 1.1) & (np.abs(xx - cx) < gap * 0.42)
    ys, xs = np.where((d > 0.2) & zone)
    y0, y1, x0, x1 = np.percentile(ys, 3), np.percentile(ys, 97), np.percentile(xs, 3), np.percentile(xs, 97)
    mouth = np.zeros((N, N), np.float32)
    cv2.ellipse(mouth, (int((x0 + x1) / 2), int((y0 + y1) / 2)), (int((x1 - x0) / 2 + 14), int((y1 - y0) / 2 + 12)), 0, 0, 360, 1, -1)
    # The laughing face sits a little higher and its mouth is wide, so both nose and mouth must stay out of the blink.
    mx, half = (x0 + x1) / 2, (x1 - x0) / 2
    ramp = lambda v, w: np.clip(v / w, 0, 1).astype(np.float32)
    boxes = [left, right]
    for _ in range(3):  # each pass centres the eyes better, and so finds more of them
        nose = np.maximum(ramp(np.abs(xx - mx) - gap * 0.11, gap * 0.06), ramp(eye_y - yy, gap * 0.08))
        lips = np.maximum(ramp(np.abs(xx - mx) - half - 8, 8), ramp(eye_y + gap * 0.27 - yy, gap * 0.05))
        found = []
        for x0, _, x1, _ in boxes:
            near = (np.abs(xx - (x0 + x1) / 2) < gap * 0.42) & (np.abs(yy - eye_y) < gap * 0.40) & (nose * lips > 0.9)
            ys, xs = np.where(near & (d > 0.15))
            found.append((np.percentile(xs, 2), np.percentile(ys, 2), np.percentile(xs, 98), np.percentile(ys, 98)))
        boxes = found
        gap = (boxes[1][0] + boxes[1][2] - boxes[0][0] - boxes[0][2]) / 2
        cx, eye_y = sum(b[0] + b[2] for b in boxes) / 4, sum(b[1] + b[3] for b in boxes) / 4
    rx = min(max(b[2] - b[0] for b in boxes) / 2 + 9, gap * 0.44)
    ry = min(max(b[3] - b[1] for b in boxes) / 2 + 9, gap * 0.46)
    eye = np.zeros((N, N), np.float32)
    for x0, y0, x1, y1 in boxes:
        cv2.ellipse(eye, (int((x0 + x1) / 2), int((y0 + y1) / 2)), (int(rx), int(ry)), 0, 0, 360, 1, -1)
    soft = lambda m: cv2.GaussianBlur(m, (0, 0), 4)
    eye, mouth = soft(eye) * nose * lips, soft(mouth)
    avoid = (nose < 0.55) | (mouth > 0.05)  # the calm nose and mouth: blinking never touches them
    spots = [((b[0] + b[2]) / 2, (b[1] + b[3]) / 2, rx, ry) for b in boxes]
    return mouth * (1 - eye), dict(cx=cx, eye_y=eye_y, gap=gap, eyes=spots, avoid=avoid)


def mix(a, b, m):
    m = m[..., None]
    return unpre(pre(a) * (1 - m) + pre(b) * m)


def inflate(mask, power=0.5):
    d = cv2.distanceTransform(mask.astype(np.uint8), cv2.DIST_L2, 5)
    d /= max(d.max(), 1)
    return np.power(np.clip(d * (2 - d), 0, 1), power)


def bump(cx, cy, r, h=N, w=N):
    yy, xx = np.mgrid[0:h, 0:w]
    return np.exp(-(((xx - cx) ** 2 + (yy - cy) ** 2) / (2 * r * r)))


def save(c, name, quality=88):
    Image.fromarray((np.clip(c, 0, 1) * 255 + 0.5).astype(np.uint8), "RGBA").save(OUT / f"{name}.webp", "WEBP", quality=quality, method=6, alpha_quality=92)


def save_depth(d, name, w=192, h=192):
    d = cv2.GaussianBlur(np.clip(d, 0, 1).astype(np.float32), (0, 0), 8)
    g = cv2.resize(d, (w, h), interpolation=cv2.INTER_AREA)
    Image.fromarray((g * 255).astype(np.uint8), "L").save(OUT / f"{name}.webp", "WEBP", quality=88, method=6)


def eggs(preview):
    sheet = np.asarray(Image.open(HERE / "eggs.png").convert("RGB"))
    W, H = 384, 480
    for i, name in enumerate(EGGS):
        r, c = divmod(i, 3)
        cell = key(sheet[r * 512:(r + 1) * 512, c * 512 + 3:(c + 1) * 512 - 3])
        fig = max(figures(cell), key=lambda f: (f[0][2] - f[0][0]) * (f[0][3] - f[0][1]))
        _, egg, _ = place(fig, W, H, 470, 452, 378 if name == "mystic" else 340)
        egg = lids.heal(egg)
        save(egg, f"egg_{name}", 90)
        d = inflate(egg[..., 3] > 0.5, 0.6)
        save_depth(d, f"egg_{name}_depth", 144, 180)
        small = Image.fromarray((np.clip(egg, 0, 1) * 255).astype(np.uint8), "RGBA").resize((154, 192), Image.LANCZOS)
        small.save(PANEL / f"egg-{name}.webp", "WEBP", quality=88, method=6)
        preview.setdefault("eggs", []).append(egg)


def buddies(preview, names):
    for name in names:
        img = key(np.asarray(Image.open(HERE / f"{name}.png").convert("RGB")))
        if name == "love":  # the grown Rosalet's rose has a green shadow painted behind it
            for y in (0, 496):
                top = img[y:y + 62, 1220:1430]
                top[..., 3] *= np.clip((top[..., 0] - top[..., 1] - 0.05) / 0.06, 0, 1)
        figs = figures(img)
        assert len(figs) == 8, (name, len(figs))
        for col in range(4):
            stage = col + 2
            warp, calm, s = place(figs[col])
            guess, _, _ = place(figs[col + 4])
            guess[:, :2] = warp[:, :2]  # same size as the calm one; only the position differs
            guess[0, 2] += (figs[col + 4][0][0] + figs[col + 4][0][2]) / 2 - N / 2 / s - guess[0, 2]
            guess[1, 2] = figs[col + 4][0][3] - FEET / s
            fine, cc = register(figs[col + 4][1], guess, calm)
            joy = sample(figs[col + 4][1], fine)
            sharp = np.clip((s - 1) * 0.9, 0, 0.7)
            calm, joy = lids.heal(crisp(calm, sharp)), lids.heal(crisp(joy, sharp))
            mouth, face = face_masks(calm, joy)
            talk = mix(calm, joy, mouth)
            atlas, numbers = lids.build(calm, joy, face["eyes"], face["avoid"])
            alpha = calm[..., 3] > 0.5
            body = cv2.morphologyEx(alpha.astype(np.uint8), cv2.MORPH_OPEN, cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (71, 71))) > 0
            d = np.maximum(inflate(body, 0.55) * 0.7, 0.18 * alpha)
            d = d + 0.24 * bump(face["cx"], face["eye_y"] + face["gap"] * 0.28, face["gap"] * 0.75) + 0.12 * bump(face["cx"], face["eye_y"] + face["gap"] * 0.5, face["gap"] * 0.28)
            base = f"buddy_{name}_{stage}"
            for frame, c in (("calm", calm), ("joy", joy), ("talk", talk)): save(c, f"{base}_{frame}")
            save(atlas, f"{base}_eyes", 95)
            (HERE / "eyes").mkdir(exist_ok=True); (HERE / "eyes" / f"{name}{stage}.txt").write_text(" ".join(map(str, numbers)))
            save_depth(d * alpha, f"{base}_depth")
            print(f"{base}: scale {s:.2f}, match {cc:.3f}, face at {face['cx']:.0f},{face['eye_y']:.0f} gap {face['gap']:.0f}")
            preview.setdefault(name, []).append([lids.blink(calm, atlas, numbers, l) for l in (0, 0.3, 0.6, 1)] + [talk, joy])


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    preview = {}
    want = [a for a in sys.argv[1:] if a in EGGS + ["eggs"]] or EGGS + ["eggs"]
    if "eggs" in want: eggs(preview)
    buddies(preview, [e for e in EGGS if e in want])
    if "--preview" in sys.argv:
        to = Path(sys.argv[sys.argv.index("--preview") + 1]); to.mkdir(parents=True, exist_ok=True)
        def on(c, bg=(0.16, 0.07, 0.12)): return c[..., :3] * c[..., 3:] + np.array(bg) * (1 - c[..., 3:])
        if "eggs" in preview: Image.fromarray((np.hstack([on(e) for e in preview.pop("eggs")]) * 255).astype(np.uint8)).save(to / "eggs.png")
        for name, rows in preview.items():
            Image.fromarray((np.vstack([np.hstack([on(c) for c in r]) for r in rows]) * 255).astype(np.uint8)).resize((1536, 1024), Image.LANCZOS).save(to / f"{name}.png")


if __name__ == "__main__":
    main()
