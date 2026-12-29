"""Pinta las texturas de los botones y paneles: transparencias de luz y sombra que se apoyan sobre cualquier color y se repiten en espejo.
Uso: python botones.py app/src/main/assets/estilos/botones      (necesita numpy, scipy y pillow)"""
import sys, pathlib, numpy as np
from PIL import Image
from scipy.ndimage import gaussian_filter as gf
from scipy.spatial import cKDTree
W, H = 768, 384; Y, X = np.mgrid[0:H, 0:W].astype(np.float32); rs = np.random.default_rng(7)
def n(sx, sy): a = gf(rs.standard_normal((H, W)), (sy, sx), mode="wrap"); return a / a.std()
def bump(h, k): gy, gx = np.gradient(h); return -(gx + gy * 1.3) * k          # luz desde arriba a la izquierda
def cuero():
    p = rs.random((5200, 2)) * (W, H); d, _ = cKDTree(p).query(np.stack([X + 3 * n(9, 9), Y + 3 * n(9, 9)], -1), k=2); return bump(gf(np.minimum(d[..., 1] - d[..., 0], 3.2), .8), .34) + .035 * n(40, 40)
def madera():
    v = Y + 16 * n(210, 60); return .11 * np.sin(v / 5.2 + 1.8 * n(300, 16)) + .075 * n(70, 1.1) + .05 * n(160, 14)
def metal(): return .055 * n(120, .7) + .05 * n(200, 30) + .10 * np.sin((X + Y * .7) / 118)
def vidrio():
    a = .13 * n(150, 9) + .10 * n(90, 60); p = rs.random((90, 2)) * (W, H); d, _ = cKDTree(p).query(np.stack([X, Y], -1)); return a + .22 * np.exp(-(d / 2.2) ** 2)
def marmol(): t = n(90, 70) * 1.5 + n(24, 20) * .35; v = np.exp(-(np.abs(np.sin(t * 1.6 + (X + Y) / 210)) / .055) ** 2); w = np.exp(-(np.abs(np.sin(t * 2.3 - X / 160)) / .03) ** 2); return .20 * v + .10 * w + .07 * n(60, 50)
def teselas():
    g = 19.; r = np.floor(Y / g); x = X + (r % 2) * g / 2 + 1.6 * n(50, 50); c = np.floor(x / g); fx = np.abs(x / g % 1 - .5); fy = np.abs((Y + 1.2 * n(60, 60)) / g % 1 - .5); q = rs.normal(0, .085, 9999)[((r * 91 + c * 37) % 9999).astype(int)]
    return np.where(np.maximum(fx, fy) > .445, -.40, q + .05 * (fy * -np.sign(Y / g % 1 - .5) + .1))
if __name__ == "__main__":
    out = pathlib.Path(sys.argv[1]); out.mkdir(parents=True, exist_ok=True)
    for f in (cuero, madera, metal, vidrio, marmol, teselas):
        s = np.clip(f(), -.7, .7); im = np.zeros((H, W, 4), np.uint8); im[..., :3] = (s > 0)[..., None] * 255; im[..., 3] = np.abs(s) * 255; Image.fromarray(im).save(out / f"{f.__name__}.webp", quality=82, method=6, exact=True); print(f.__name__, (out / f"{f.__name__}.webp").stat().st_size // 1024, "KB")
