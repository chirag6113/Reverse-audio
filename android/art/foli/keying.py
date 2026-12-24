"""Green-screen keying shared by the Foli art scripts: soft fur edges, no green fringe."""
import numpy as np
from PIL import Image


def key(path):
    """RGB sheet on flat green -> float RGBA (0..1), un-mixed from the background."""
    rgb = np.asarray(Image.open(path).convert("RGB")).astype(np.float32)
    corners = np.concatenate([rgb[:12, :12].reshape(-1, 3), rgb[:12, -12:].reshape(-1, 3), rgb[-12:, :12].reshape(-1, 3)])
    bg = np.median(corners, axis=0)
    green = rgb[..., 1] - np.maximum(rgb[..., 0], rgb[..., 2])
    bg_green = bg[1] - max(bg[0], bg[2])
    alpha = np.clip((bg_green * 0.94 - green) / (bg_green * 0.94 + 6), 0, 1)
    a = np.maximum(alpha, 1e-3)[..., None]
    fg = np.clip((rgb - (1 - a) * bg) / a, 0, 255)
    # Whatever green is left over is spill from the screen, not colour of the character.
    limit = np.maximum(fg[..., 0], fg[..., 2])
    fg[..., 1] = np.minimum(fg[..., 1], limit * 0.99 + 1)
    return np.dstack([fg / 255, alpha])


def cells(img, cols=3, rows=2):
    h, w = img.shape[0] // rows, img.shape[1] // cols
    return [img[r * h:(r + 1) * h, c * w:(c + 1) * w] for r in range(rows) for c in range(cols)]


def bbox(cell, t=0.15):
    ys, xs = np.where(cell[..., 3] > t)
    return xs.min(), ys.min(), xs.max() + 1, ys.max() + 1


def save(arr, path, size=None, quality=92):
    im = Image.fromarray((np.clip(arr, 0, 1) * 255 + 0.5).astype(np.uint8), "RGBA")
    if size:
        im = im.resize((size, size), Image.LANCZOS)
    im.save(path, "WEBP", quality=quality, method=6, alpha_quality=95)
