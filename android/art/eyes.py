"""Makes blinking parts from an open-eyed and a closed-eyed picture of the same face.

For each eye it cuts three small pieces that share one place on the face:
  skin  the face as it is without an eye (fur filled in from around it)
  open  only the eye and its lashes
  shut  the skin with the closed lashes on it
The app lays the skin over the eye, squeezes the open eye together on top of it and ends on the shut one. Nothing
outside the eyes is ever touched, so the nose, mouth and outline can't move when the creature blinks.
Everything is worked out in the gradient domain (Poisson): the pieces meet the face around them without a seam.
"""
import cv2
import numpy as np
from scipy import ndimage as nd
from scipy.sparse import coo_matrix
from scipy.sparse.linalg import splu
from scipy.spatial import cKDTree

PAD = 2


def poisson(base, gx, gy, region):
    """Fills `region` of `base` so it has the given gradients and joins what's around it."""
    h, w = region.shape
    region = region.copy(); region[[0, -1]] = False; region[:, [0, -1]] = False
    ys, xs = np.where(region)
    idx = -np.ones((h, w), int); idx[ys, xs] = np.arange(len(ys))
    n = np.arange(len(ys)); rows, cols, vals = [n], [n], [np.full(len(n), 4.0)]
    rhs = np.zeros((len(ys), 3))
    for dy, dx, g, sign in ((0, 1, gx, -1), (0, -1, gx, 1), (1, 0, gy, -1), (-1, 0, gy, 1)):
        yy, xx = ys + dy, xs + dx
        rhs += sign * (g[ys, xs] if sign < 0 else g[yy, xx])
        j = idx[yy, xx]; inside = j >= 0
        rows.append(n[inside]); cols.append(j[inside]); vals.append(np.full(inside.sum(), -1.0))
        rhs[~inside] += base[yy[~inside], xx[~inside]]
    solve = splu(coo_matrix((np.concatenate(vals), (np.concatenate(rows), np.concatenate(cols))), shape=(len(ys),) * 2).tocsc())
    out = base.copy()
    out[ys, xs] = np.clip(solve.solve(rhs), 0, 1)
    return out


def calm_edge(img, region, reach=9):
    """The ring around `region` with every stroke that crosses it (whisker, marking, nose) smoothed away, so none bleeds in."""
    ring = grow(region, 1) & ~region
    at = np.argwhere(ring); out = img.copy(); colour = img[ring]
    for p, friends in zip(at, cKDTree(at).query_ball_point(at, reach)):
        out[p[0], p[1]] = np.median(colour[friends], 0)
    return out


def grads(img):
    gx, gy = np.zeros_like(img), np.zeros_like(img)
    gx[:, :-1] = img[:, 1:] - img[:, :-1]
    gy[:-1] = img[1:] - img[:-1]
    return gx, gy


def ellipse(shape, cx, cy, rx, ry):
    yy, xx = np.mgrid[0:shape[0], 0:shape[1]]
    return ((xx - cx) / rx) ** 2 + ((yy - cy) / ry) ** 2 <= 1


def grow(m, r):
    return cv2.dilate(m.astype(np.uint8), cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (2 * r + 1, 2 * r + 1))) > 0


def piece(mask, middle):
    """The part of `mask` that owns the middle of the eye, whole."""
    lab, n = nd.label(mask, np.ones((3, 3)))
    if n == 0: return np.zeros_like(mask)
    inside = nd.sum(middle, lab, range(1, n + 1))
    return lab == int(np.argmax(inside)) + 1


def heal(c):
    """Closes pinholes: a few see-through pixels in the middle of a solid creature, left by keying dark colours."""
    solid = c[..., 3] > 0.97
    lab, n = nd.label(~solid)
    size = nd.sum(~solid, lab, range(1, n + 1))
    hole = np.isin(lab, [i + 1 for i in range(n) if size[i] < 60])
    if not hole.any(): return c
    c = c.astype(np.float32)
    around = cv2.medianBlur((np.clip(c[..., :3], 0, 1) * 255).astype(np.uint8), 5) / 255
    c[..., :3] = np.where(hole[..., None], around, c[..., :3])
    c[..., 3] = np.where(hole, 1, c[..., 3])
    return c


def one_eye(calm, joy, cx, cy, rx, ry, avoid, lashes=0.22, sure=0.0):
    """Works on the whole picture; returns skin, open and shut RGB, their masks and the line the eye closes on.
    `sure`: how much of the given oval is certainly eye, for whites that hardly differ from the fur."""
    rgb, other = calm[..., :3], joy[..., :3]
    near = ellipse(rgb.shape, cx, cy, rx * 1.22, ry * 1.22) & ~(avoid & ~ellipse(rgb.shape, cx, cy, rx * 0.8, ry * 0.95))
    zero = np.zeros_like(rgb)
    plain = poisson(rgb, zero, zero, near)
    # An eye is what isn't fur, and what the closed-eyed picture doesn't have: markings and brows are in both.
    gone = np.abs(rgb - other).max(-1) > 0.13
    odd = (np.abs(rgb - plain).max(-1) > 0.10) & gone & ellipse(rgb.shape, cx, cy, rx * 1.22, ry * 1.22)
    eye = nd.binary_fill_holes(cv2.morphologyEx(piece(odd & (np.abs(rgb - plain).max(-1) > 0.2) & near, ellipse(rgb.shape, cx, cy, rx * 0.5, ry * 0.5)).astype(np.uint8), cv2.MORPH_CLOSE, np.ones((7, 7))) > 0)
    # First the round eyeball, then only what sits right around it: lashes, but no piece of nose or cheek.
    for part in (0.55, 0.42, 0.34, 0.27, 0.2):
        r = int(min(rx, ry) * part)
        ball = cv2.morphologyEx(np.pad(eye, r + 2).astype(np.uint8), cv2.MORPH_OPEN, cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (2 * r + 1, 2 * r + 1)))[r + 2:-r - 2, r + 2:-r - 2] > 0
        if ball.any(): break
    if sure: ball |= ellipse(rgb.shape, cx, cy, rx * sure, ry * sure)
    ball = piece(ball, ball)
    by, bx = np.where(ball)
    cx, cy, rx, ry = (bx.min() + bx.max()) / 2, (by.min() + by.max()) / 2, (bx.max() - bx.min()) / 2 + 6, (by.max() - by.min()) / 2 + 6
    yy = np.mgrid[0:rgb.shape[0], 0:1][0]
    lower = yy > cy + ry * 0.35  # lashes grow on the upper lid; below it only a thin rim belongs to the eye
    dark = (plain.mean(-1) - rgb.mean(-1) > 0.05) & odd
    eye = ball | (odd & grow(ball, 7)) | (dark & grow(ball, int(rx * 0.34)) & ~lower & ~avoid)
    avoid = avoid & ~grow(ball, 8)
    # The closed lashes: the dark arc across the middle of the same place in the other picture.
    wide = ellipse(rgb.shape, cx, cy, rx * 1.3, ry * 1.25)
    soft = cv2.medianBlur((np.clip(other, 0, 1) * 255).astype(np.uint8), 41).astype(np.float32) / 255
    for need in (lashes, 0.16, 0.11, 0.08):
        lab, n = nd.label((soft.mean(-1) - other.mean(-1) > need) & wide, np.ones((3, 3)))
        best, arc = 0, np.zeros_like(wide)
        for i in range(1, n + 1):
            ys, xs = np.where(lab == i)
            if len(ys) < 25 or xs.max() - xs.min() < rx * 0.7 or abs(ys.mean() - cy) > ry * 0.85: continue
            score = (xs.max() - xs.min()) - 1.6 * abs((xs.max() + xs.min()) / 2 - cx) - 0.8 * abs(ys.mean() - cy)
            if score > best: best, arc = score, lab == i
        if arc.any(): break
    if not arc.any(): raise SystemExit(f"no closed lashes near {cx:.0f},{cy:.0f}")
    lash = grow(arc, 4)
    line = float(np.where(arc)[0].mean())
    gx, gy = grads(other)
    # Fur and lashes come from the other picture; its nose, mouth and brows (dark strokes) never do.
    strange = grow(((soft.mean(-1) - other.mean(-1) > 0.13) | (np.abs(other - soft).max(-1) > 0.2)) & ~lash, 3)
    furx, fury = np.clip(gx, -0.09, 0.09), np.clip(gy, -0.09, 0.09)
    drop = strange | lash
    furx[drop] = 0; fury[drop] = 0
    lx, ly = np.where(lash[..., None], gx, furx), np.where(lash[..., None], gy, fury)
    reach = grow(ball, int(rx * 0.4)) & ~lower & ~avoid
    for _ in range(3):
        region = nd.binary_fill_holes(grow(eye, 4) | grow(arc, 4)) & ~avoid
        edge = calm_edge(rgb, region)
        skin = np.where(region[..., None], poisson(edge, furx, fury, region), rgb)
        # Tips of the open eye's lashes that were missed stand out now that the eye is gone. Take them too.
        around = cv2.medianBlur((np.clip(skin, 0, 1) * 255).astype(np.uint8), 13).astype(np.float32) / 255
        tips = (around.mean(-1) - skin.mean(-1) > 0.08) & (other.mean(-1) - skin.mean(-1) > 0.06) & reach & ~region
        if tips.sum() < 3: break
        eye |= tips
    shut = poisson(edge, lx, ly, region)
    back = ~region[..., None]
    return np.where(back, rgb, skin), np.where(back, rgb, shut), region, eye, line


def build(calm, joy, eyes, avoid, sure=0.0):
    """eyes: [(cx, cy, rx, ry), …] left to right. Returns the atlas (RGBA float) and the numbers the app needs:
    cell width, cell height, then x, y and closing line for each eye."""
    parts = []
    for cx, cy, rx, ry in eyes:
        skin, shut, region, eye, line = one_eye(calm, joy, cx, cy, rx, ry, avoid, sure=sure)
        blur = lambda m, s: cv2.GaussianBlur(m.astype(np.float32), (0, 0), s)
        cover = np.clip(blur(grow(region, 1), 1.0), 0, 1) * calm[..., 3]
        cut = np.clip(blur(nd.binary_fill_holes(grow(piece(eye, eye), 1)), 0.9) * 1.15, 0, 1) * calm[..., 3]
        ys, xs = np.where((cover > 0.003) | (cut > 0.003))
        parts.append((xs.min(), ys.min(), xs.max() + 1, ys.max() + 1, line, np.dstack([skin, cover]), np.dstack([calm[..., :3], cut]), np.dstack([shut, cover])))
    w, h = max(p[2] - p[0] for p in parts), max(p[3] - p[1] for p in parts)
    w, h = w + w % 2, h + h % 2
    H, W = calm.shape[:2]
    atlas = np.zeros(((h + 2 * PAD) * len(parts), (w + 2 * PAD) * 3, 4), np.float32)
    numbers = [w, h]
    for r, (x0, y0, x1, y1, line, *pics) in enumerate(parts):
        x0, y0 = int(min(max(0, (x0 + x1 - w) // 2), W - w)), int(min(max(0, (y0 + y1 - h) // 2), H - h))
        numbers += [x0, y0, int(round(line))]
        for c, p in enumerate(pics):
            atlas[r * (h + 2 * PAD) + PAD:, c * (w + 2 * PAD) + PAD:][:h, :w] = p[y0:y0 + h, x0:x0 + w]
    return atlas, [int(v) for v in numbers]


def blink(calm, atlas, numbers, lid):
    """The same drawing the app does (ui/components/Eyes.kt), to check the pieces."""
    if lid <= 0: return calm
    w, h = numbers[:2]
    out = np.dstack([calm[..., :3] * calm[..., 3:], calm[..., 3]])
    def over(pic, x, y, alpha):
        a = pic[..., 3:] * alpha
        view = out[y:y + h, x:x + w]
        view[:] = np.dstack([pic[..., :3] * a, a]) + view * (1 - a)
    for r in range((len(numbers) - 2) // 3):
        x, y, line = numbers[2 + r * 3:5 + r * 3]
        cell = lambda c: atlas[r * (h + 2 * PAD) + PAD:, c * (w + 2 * PAD) + PAD:][:h, :w]
        over(cell(0), x, y, 1)
        s = 1 - 0.86 * min(lid / 0.8, 1)
        if lid < 0.92:
            e = cell(1); p = np.dstack([e[..., :3] * e[..., 3:], e[..., 3]])
            q = cv2.warpAffine(p, np.array([[1, 0, 0], [0, s, (line - y) * (1 - s)]], np.float32), (w, h), flags=cv2.INTER_AREA)
            a = np.clip(q[..., 3:], 0, 1)
            over(np.dstack([q[..., :3] / np.maximum(a, 1e-3), a]), x, y, np.clip((0.92 - lid) / 0.17, 0, 1))
        if lid > 0.6: over(cell(2), x, y, np.clip((lid - 0.6) / 0.15, 0, 1))
    a = np.clip(out[..., 3:], 0, 1)
    return np.dstack([np.clip(out[..., :3] / np.maximum(a, 1e-3), 0, 1), a])
