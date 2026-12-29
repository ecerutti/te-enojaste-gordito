"""Pinta los estilos de mapa: un fondo (mar) y una capa con transparencia que va encima del color de cada dueño.

Uso: [R=2 SAVE=1] python temas.py mapa.json carpeta_salida vitral ... Los estilos son vitral, mosaico, cuero_negro y madera_ebano.
Las sierras son inventadas. La capa lleva luces en blanco y sombras en
negro con transparencia, así el mismo dibujo sirve para cualquier color de jugador.
"""
import json, sys, os
import numpy as np
from PIL import Image, ImageDraw
from scipy.ndimage import distance_transform_edt as edt, gaussian_filter as blur, map_coordinates, zoom, maximum_filter
from scipy.spatial import cKDTree
Image.MAX_IMAGE_PIXELS = None
src, out = sys.argv[1:3]; M = json.load(open(src)); W, H = M['w'], M['h']; R = int(os.environ.get('R', 1)); SIDE = 230; TOP = 300   # R: puntos por unidad al pintar; SIDE y TOP: mar de más a los lados y arriba y abajo
T = M['territories']; IDS = list(T); GW, GH = (W + 2 * SIDE) * R, (H + 2 * TOP) * R
CONT_OF = [c for c, n in enumerate((9, 6, 8, 6, 10, 4)) for _ in range(n)]
src_kt = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), '../engine/src/main/kotlin/conquista/engine/WorldMap.kt')).read()
import re; IDK = [a for a, _ in re.findall(r'([A-Z]+):([^ "]+)', src_kt)]; CONT = {t: CONT_OF[i] for i, t in enumerate(IDK)}
HUE = np.array([(226, 234, 244), (255, 138, 72), (84, 158, 255), (112, 222, 128), (255, 204, 74), (255, 128, 208)], np.float32) / 255   # plata, naranja, azul, verde, dorado, rosa: los contiguos contrastan
rng = np.random.default_rng(7)

def poly_mask(polys, val, img):
    d = ImageDraw.Draw(img)
    for p in polys: d.polygon([((x + SIDE) * R, (y + TOP) * R) for x, y in zip(p[::2], p[1::2])], fill=val, outline=val)
lab = Image.new('I;16' if False else 'I', (GW, GH)); [poly_mask(T[t]['p'], i + 1, lab) for i, t in enumerate(IDS)]; lab = np.array(lab).astype(np.int16)
_edt = edt
def edt(a, **k): q = _edt(a, **k); return q if k else q.astype(np.float32)   # en simple precisión: a doble escala no entra en memoria
d0, ni = edt(lab == 0, return_indices=True); near = lab[ni[0], ni[1]]             # país más cercano
gap = d0 < 3.4 * R / 2; land = blur((d0 < 2.2).astype(np.float32), .7) > .5
full = np.where(land | (gap & (blur((lab > 0).astype(np.float32), 3) > .62)), near, 0); land = full > 0
def edges(a): e = np.zeros(a.shape, bool); e[:, 1:] |= a[:, 1:] != a[:, :-1]; e[1:] |= a[1:] != a[:-1]; return e
E_all = edges(full); d_edge = edt(~E_all) / R; d_out = edt(~land) / R; d_in = edt(land) / R   # en unidades del mapa
del ni; cont = np.array([0] + [CONT[t] + 1 for t in IDS], np.int16)[near]
_f = np.zeros(land.shape, bool); _f[:, 1:] |= cont[:, 1:] != cont[:, :-1]; _f[1:] |= cont[1:] != cont[:-1]; _f &= d0 < 5 * R
d_fr = edt(~_f) / R   # distancia al límite entre dos continentes pegados (Europa y Asia)
YY, XX = np.mgrid[0:GH, 0:GW].astype(np.float32); U, V = XX / R - SIDE, YY / R - TOP

def noise(sx, sy=None, seed=0):
    """Ruido suave, media 0, amplitud cerca de 1; sx y sy: tamaño de la mancha en unidades del mapa."""
    sy = sy or sx; r = np.random.default_rng(seed); g = r.standard_normal((max(3, int((H + 2 * TOP) / sy) + 3), max(3, int((W + 2 * SIDE) / sx) + 3))).astype(np.float32)
    return np.asarray(Image.fromarray(g).resize((GW, GH), Image.BICUBIC))
def fractal(s, seed, n=4): return sum(noise(s / 2 ** i, seed=seed + i) / 2 ** i for i in range(n)) / 1.6
def step(x, a, b): t = np.clip((x - a) / (b - a), 0, 1); return t * t * (3 - 2 * t)

def light(shade, a0=0):
    """Convierte un factor de luz (1 = igual) en una capa RGBA de negro o blanco."""
    a = np.where(shade < 1, 1 - shade, np.clip((shade - 1) * .75, 0, .8)); rgb = np.where(shade[..., None] < 1, 0., 1.); return rgb * np.ones(3), a
def over(rgb, a, c, b):
    """Pinta el color c con opacidad b encima de (rgb, a)."""
    c = np.asarray(c, np.float32); n = b + a * (1 - b); return (c * b[..., None] + rgb * (a * (1 - b))[..., None]) / np.maximum(n, 1e-4)[..., None], n
def save(name, bg, rgb, a):
    B = Image.fromarray((np.clip(bg, 0, 1) * 255).astype(np.uint8)).resize((W + 2 * SIDE, H + 2 * TOP), Image.LANCZOS); B.save(f'{out}/{name}_fondo.webp', quality=86, method=6)
    s = SIDE * R; z = TOP * R; L = np.dstack([np.clip(rgb[z:GH - z, s:GW - s], 0, 1), np.clip(a[z:GH - z, s:GW - s], 0, 1)]).astype(np.float32); L[..., :3] *= L[..., 3:]                       # premultiplicado para reducir sin halos
    q = 1.25; ch = [np.asarray(Image.fromarray(L[..., k].astype(np.float32)).resize((int(W * q), int(H * q)), Image.LANCZOS)) for k in range(4)]; A = np.clip(ch[3], 0, 1)
    C = np.dstack([np.clip(ch[k] / np.maximum(A, 1e-3), 0, 1) for k in range(3)] + [A]); Image.fromarray((C * 255 + .5).astype(np.uint8), 'RGBA').save(f'{out}/{name}_capa.webp', quality=84, alpha_quality=92, method=6)
    print(name, os.path.getsize(f'{out}/{name}_fondo.webp') // 1024, 'KB +', os.path.getsize(f'{out}/{name}_capa.webp') // 1024, 'KB')

def came(d, w, L=(-.6, -.75)):
    """Tira de plomo de ancho w sobre la línea de distancia d: color y opacidad, con brillo de media caña."""
    h = np.sqrt(np.clip(1 - (d / (w / 2)) ** 2, 0, 1)) * w; h = blur(h, .8); gy, gx = np.gradient(h); n = 1 / np.sqrt(1 + (gx * 1.1) ** 2 + (gy * 1.1) ** 2)
    lam = np.clip((-gx * L[0] - gy * L[1]) * 1.1 * n + .45 * n, 0, 1.4); g = .07 + .30 * lam + .55 * np.clip(lam - .78, 0, 1) ** 1.5 * 2; grain = 1 + .10 * noise(3, seed=91)
    return np.dstack([g * .96, g, g * 1.06]) * grain[..., None], step(w / 2 + .55 - d, 0, 1.1)

def vitral():
    # Mar: rosetón de pétalos y anillos, como la ventana de una catedral.
    cx, cy = 1210., 600.; dx, dy = U - cx, (V - cy) * 1.02; rad = np.hypot(dx, dy); th = np.arctan2(dy, dx) + np.pi
    radii = [70, 185, 330, 500, 700, 925, 1180, 1460, 1800]; count = [1, 12, 12, 24, 24, 48, 48, 48, 48]; pane = np.zeros(rad.shape, np.int32); ring = np.zeros(rad.shape, np.int16); prev = np.zeros(rad.shape, np.float32)
    done = np.zeros(rad.shape, bool)
    for k, (r_, n) in enumerate(zip(radii, count)):
        ph = (th * n / (2 * np.pi)) % 1; arch = r_ * (1 + (.0 if k == 0 else .10 if k < 4 else .05) * (np.sqrt(np.clip(1 - (2 * ph - 1) ** 2, 0, 1)) - .6)); m = ~done & (rad < arch); sec = (th * n / (2 * np.pi)).astype(int)
        half = ((rad > (radii[k - 1] + r_) / 2) & (k > 4)).astype(int) if k else 0; pane[m] = (k * 1000 + sec * 2 + half + 1)[m]; ring[m] = k; done |= m
    lead_sea = edt(~edges(pane)) / R
    blues = np.array([(150, 24, 40), (18, 26, 92), (14, 44, 112), (26, 26, 88), (12, 52, 104), (20, 30, 98), (12, 46, 100), (24, 26, 84), (12, 36, 90)], np.float32) / 255
    r1 = np.random.default_rng(3); tone = r1.uniform(.78, 1.25, 20000).astype(np.float32); hue = r1.uniform(-.018, .022, (20000, 3)).astype(np.float32)
    base = blues[ring % 9] + hue[pane % 20000]; alt = (pane // 2) % 2 == 0; base = base * np.where(alt[..., None], np.float32((.9, 1.08, 1.04)), np.float32((1.15, .9, .98))); gl = tone[pane % 20000]
    # Vidrio soplado: vetas, burbujas y ondas.
    q_ = 60 * fractal(420, 13, 3); streak = map_coordinates(noise(170, 7, 11), [YY + q_ * R, XX + q_ * R * .6], order=1, mode='reflect'); wavy = fractal(90, 21, 3); fine = noise(2.2, seed=31)
    bub = np.zeros(rad.shape, np.float32); n = 2600; bub[r1.integers(0, GH, n), r1.integers(0, GW, n)] = r1.uniform(.5, 1, n); bub = blur(bub, 1.3) * 11 - blur(bub, 2.6) * 26
    glass = 1 + .10 * streak + .12 * wavy + .025 * fine + np.clip(bub, -.5, .6) * .5; sun = 1.25 - .5 * np.clip(rad / 1500, 0, 1) ** 1.3 + .10 * np.sin(th * 7 + .8) * np.sin(th * 11)
    # Banda de vidrio de color que rodea cada continente.
    # La banda va en piezas cortas, como la guarda de una vidriera.
    BW = 14; band = (~land) & (d_out < BW); bandlead = np.abs(d_out - BW); bp = []
    from shapely.geometry import Polygon
    for c_ in M['continents']:
        for p in c_['p']:
            l = Polygon(list(zip(p[::2], p[1::2]))).buffer(BW / 2 - 3).exterior; n = max(6, int(l.length / 27)); bp += [l.interpolate(k / n, normalized=True).coords[0] for k in range(n)]
    bp = np.array(bp); by, bx = np.nonzero((~land) & (d_out < BW + 3)); bi = cKDTree(bp).query(np.stack([bx / R - SIDE, by / R - TOP], 1))[1]; bid = np.zeros(full.shape, np.int32); bid[by, bx] = bi + 1
    tb = np.random.default_rng(5).uniform(.72, 1.2, len(bp) + 1).astype(np.float32); piece = tb[bid]; bcut = edt(~(edges(bid) & (d_out < BW))) / R
    col = np.where(band[..., None], HUE[cont - 1] * .95, base)
    gl = np.where(band, piece, gl); dl = np.where(band, np.minimum(np.minimum(d_out, bandlead), bcut), np.minimum(lead_sea, bandlead))
    bg = col * (gl * glass * sun * (1 - .42 * np.exp(-dl / 6)))[..., None]
    glow = blur(np.clip(bg - .3, 0, 1), (12 * R, 12 * R, 0)); lit = blur(land.astype(np.float32), 34 * R) * (~land); bg = bg + glow * .5 + (lit * .16)[..., None] * np.float32((.55, .62, 1.)); del glow, lit, base, gl, dl, pane, ring, alt
    c, a = came(np.where(band, 99, lead_sea), 4.2); bg = bg * (1 - a[..., None]) + c * a[..., None]
    c, a = came(np.where(band, bcut, 99), 2.4); a = a * band; bg = bg * (1 - a[..., None]) + c * a[..., None]
    c, a = came(np.where(d_out > 0, bandlead, 99), 3.6); bg = bg * (1 - a[..., None]) + c * a[..., None]
    # Países: cada uno en varios paños.
    r2 = np.random.default_rng(12); pts = []
    ys, xs = np.nonzero(land[::6, ::6]); lf = full[::6, ::6][ys, xs]
    for i in range(1, len(IDS) + 1):
        q = np.stack([xs, ys], 1)[lf == i].astype(np.float32); k = int(np.clip(len(q) * 9 / R / R * 4 / 9500, 1, 7)); c0 = q[r2.choice(len(q), k, replace=False)]
        for _ in range(9): own = cKDTree(c0).query(q)[1]; c0 = np.array([q[own == j].mean(0) if (own == j).any() else c0[j] for j in range(k)])
        pts += [(x * 6, y * 6, i) for x, y in c0]
    pts = np.array(pts); sub = np.zeros(full.shape, np.int32)
    for i in range(1, len(IDS) + 1):
        yy, xx = np.nonzero(full == i); p = pts[pts[:, 2] == i]; sub[yy, xx] = i * 50 + cKDTree(p[:, :2]).query(np.stack([xx + 0 * wavy[yy, xx], yy], 1))[1]
    d_sub = edt(~(edges(sub))) / R; ptone = np.random.default_rng(8).uniform(.86, 1.16, 4000).astype(np.float32)[sub % 4000]; dd = np.minimum(d_edge, d_sub); shade = ptone * (1 + .10 * streak + .13 * wavy + .022 * fine + np.clip(bub, -.5, .6) * .5) * (1.10 - .55 * np.exp(-dd / 7)) * (.98 + .34 * step(dd, 6, 46)) * (1.10 - .12 * np.clip(rad / 1300, 0, 1))
    rgb, al = light(shade); al = np.where(land, al, 0); warm = np.array((1., .97, .86)); rgb = np.where(shade[..., None] > 1, warm, rgb)
    c, a = came(np.where(land, d_sub, 99), 3.0); a *= land; rgb, al = over(rgb, al, c, a * .92)
    # Entre Europa y Asia la guarda sigue por tierra, una de cada lado.
    FW = 11; fy, fx = np.nonzero(_f); pts_ = []
    for x, y in zip(fx / R, fy / R):
        if all((x - p) ** 2 + (y - q) ** 2 > 25 ** 2 for p, q in pts_[-60:]): pts_.append((x, y))
    zone = land & (d_fr < FW + 3); zy, zx = np.nonzero(zone); zid = np.zeros(full.shape, np.int32); zid[zy, zx] = cKDTree(np.array(pts_)).query(np.stack([zx / R, zy / R], 1))[1] + 1; zid = np.where(zone, zid * 7 + cont, 0)
    zcut = edt(~(edges(zid) & zone & (d_fr > 1.5))) / R; tone_ = np.random.default_rng(6).uniform(.74, 1.18, 2000).astype(np.float32)[zid % 2000]; dz = np.minimum(np.minimum(d_fr, np.abs(d_fr - FW)), zcut)
    zc = HUE[cont - 1] * .95 * (tone_ * glass * (1 - .42 * np.exp(-dz / 4)))[..., None]; rgb, al = over(rgb, al, zc, (land & (d_fr < FW)).astype(np.float32))
    c, a = came(np.where(zone & (d_fr < FW), zcut, 99), 2.4); rgb, al = over(rgb, al, c, a * land * (d_fr < FW)); c, a = came(np.where(land, np.abs(d_fr - FW), 99), 3.6); rgb, al = over(rgb, al, c, a * land)
    c, a = came(d_edge, 6.8); rgb, al = over(rgb, al, c, a)
    return bg, rgb, al


def grain(sx, sy, seed, warp=0., ws=300):
    """Ruido estirado (vetas), con ondulación opcional."""
    n = noise(sx, sy, seed)
    if not warp: return n
    q = warp * fractal(ws, seed + 7, 3) * R; return map_coordinates(n, [YY + q, XX + q * .3], order=1, mode='reflect')
def lines(land_only, width, d): return step(width - d, 0, .9)
def bevel(depth=5., soft=.9, L=(.55, .83)):
    """Luz de un relieve tallado hacia adentro del borde de cada país."""
    h = blur(np.sin(np.clip(d_edge, 0, depth) / depth * np.pi / 2) * depth * R, soft * R); gy, gx = np.gradient(h); return np.clip(-(gx * L[0] + gy * L[1]), -1, 1)
def drop(bg, specs):
    """Sombra de las piezas sobre el fondo."""
    m = land.astype(np.float32); sh = np.zeros(U.shape, np.float32)
    for dx, dy, s, k in specs: sh = 1 - (1 - sh) * (1 - k * blur(np.roll(m, (int(dy * R), int(dx * R)), (0, 1)), s * R))
    return bg * (1 - sh)[..., None]
def limite(rgb, al, w, k, tone=1., line=None):
    """Límite por tierra entre Europa y Asia: una banda de cada lado con el color de su continente, separada del país por una línea."""
    w += 3; rgb, al = over(rgb, al, HUE[cont - 1] * tone, k * step(w - d_fr, 0, 1) * land); rgb, al = over(rgb, al, np.float32((.07, .06, .07)), .9 * lines(0, 2.0, np.abs(d_fr - w)) * land)
    if line is not None: rgb, al = over(rgb, al, line, lines(0, .8, np.abs(d_fr - w)) * land)
    return over(rgb, al, np.float32((.07, .06, .07)), lines(0, 2.6, d_fr) * land)
C3 = lambda *c: np.array(c, np.float32) / 255
def ink_on(bg, a, c): a = np.clip(a, 0, 1)[..., None]; return bg * (1 - a) + np.asarray(c, np.float32) * a




def mosaico():
    """Mosaico romano: teselas que siguen la costa, mar en olas."""
    r = np.random.default_rng(41); S_ = 9.0
    def tess(dist, along, seed):
        a = np.floor(dist / S_); sh = np.random.default_rng(seed).uniform(0, 1, 4000).astype(np.float32)[(a.astype(np.int32)) % 4000] * S_; b = np.floor((along + sh) / S_); fd = np.minimum(dist % S_, S_ - dist % S_); fb = np.minimum((along + sh) % S_, S_ - (along + sh) % S_); return a, b, np.minimum(fd, fb)
    dy, dx = np.gradient(blur(np.where(land, d_in, d_out), 3 * R)); ln = np.hypot(dx, dy) + 1e-6
    # Fondo del mar: abanicos (opus vermiculatum) lejos de la costa y tres hileras que la acompañan.
    cxs, cys, rf = 108., 26., 58.; row = np.floor(V / cys).astype(np.int32); done = np.zeros(U.shape, bool); idr = np.zeros(U.shape, np.int32); fanr = np.zeros(U.shape, np.float32); fant = np.zeros(U.shape, np.float32)
    for k in (3, 2, 1):   # el abanico de más abajo tapa a los de arriba
        rw = row + k; ox = (rw % 2) * cxs / 2; cl = np.floor((U - ox) / cxs + .5); X = cl * cxs + ox; Y = rw * cys; q = np.hypot(U - X, V - Y); m = (q < rf) & ~done; done |= m
        fanr = np.where(m, q, fanr); fant = np.where(m, np.arctan2(V - Y, U - X), fant); idr = np.where(m, rw * 97 + cl.astype(np.int32) * 13, idr)
    a1 = np.floor(fanr / S_); arc = fant * (a1 + .5) * S_; b1 = np.floor(arc / S_); f1 = np.minimum(np.minimum(fanr % S_, S_ - fanr % S_), np.minimum(arc % S_, S_ - arc % S_)); key1 = (a1.astype(np.int32) * 131 + b1.astype(np.int32) * 17 + idr * 7)
    ang = U * .7071 + V * .7071; al2 = np.where(np.abs(dx) > np.abs(dy), V, U); a2, b2, f2 = tess(d_out, al2, 5); near_ = d_out < 3 * S_
    key = np.where(near_, a2.astype(np.int32) * 911 + b2.astype(np.int32) * 53 + 7, key1); f = np.where(near_, f2, f1); rnd = r.uniform(0, 1, 9973).astype(np.float32); t1 = rnd[key % 9973]; t2 = rnd[(key * 31 + 11) % 9973]
    blue = np.stack([C3(28, 84, 116), C3(44, 116, 140), C3(20, 62, 96), C3(78, 148, 160)]); wave = blue[np.clip((a1.astype(np.int32) % 4), 0, 3)]; base = np.where(near_[..., None], np.where((a2 == 1)[..., None], HUE[cont - 1] * .92, np.where((a2 == 0)[..., None], C3(232, 222, 198), C3(30, 78, 108))), wave)
    grout = C3(150, 138, 118) * .62; lit = 1 + .10 * step(f, .6, 3); bg = base * ((.80 + .36 * t1) * lit)[..., None] + (t2 - .5)[..., None] * C3(26, 18, 8); g0 = step(1.25 - f, 0, .7); bg = bg * (1 - g0)[..., None] + grout * g0[..., None]; vg = 1.05 - .35 * np.clip(np.hypot((U - W / 2) / 1650, (V - H / 2) / 900), 0, 1.2) ** 1.7; bg = bg * (vg * (1 + .05 * fractal(260, 351, 3)))[..., None]
    del base, wave, key, key1, idr, fanr, fant, a1, b1, f1, a2, b2, f2, f, t1, t2, g0, arc, done, near_
    a3, b3, f3 = tess(np.maximum(d_edge - 3.2, 0), al2, 9); k3 = a3.astype(np.int32) * 577 + b3.astype(np.int32) * 29 + full * 101; t = rnd[k3 % 9973]; g3 = np.maximum(step(1.15 - f3, 0, .7), step(3.4 - d_edge, 0, .8)); shade = .84 + .34 * t + .08 * step(f3, .6, 3) + .10 * (a3 == 0); rgb, al = light(shade); al = al * land
    rgb, al = over(rgb, al, HUE[cont - 1] * (.8 + .3 * t)[..., None], (a3 == 0) * (d_fr < 13) * land * .97); rgb, al = over(rgb, al, grout, g3 * land * .94); rgb, al = over(rgb, al, C3(40, 34, 30), lines(0, 1.4, np.abs(d_fr - 13)) * land); rgb, al = over(rgb, al, C3(40, 34, 30), .85 * step(2.6 - d_edge, 0, 1)); return bg, rgb, al


# --- cuero y ébano -------------------------------------------------------------------------------
def vine(k=.42): return 1.06 - k * np.clip(np.hypot((U - W / 2) / 1650, (V - H / 2) / 900), 0, 1.2) ** 1.7
def guarda(bg, w, tone, line, k=.92, lw=1.4):
    """Banda del color del continente alrededor de la costa, cerrada por un filete."""
    c = HUE[cont - 1] * np.asarray(tone, np.float32); bg = ink_on(bg, k * step(w - d_out, 0, 1) * ~land, c); return ink_on(bg, lines(0, lw, np.abs(d_out - w - .6)) * ~land, line)
def chapas(k=1., seed=17):
    """Veta propia de cada país: factor de luz."""
    r = np.random.default_rng(seed); ang = r.uniform(-1.1, 1.1, len(IDS) + 1).astype(np.float32); a_ = ang[full]; u = U * np.cos(a_) + V * np.sin(a_); v = -U * np.sin(a_) + V * np.cos(a_); o_ = r.uniform(0, 4000, len(IDS) + 1).astype(np.float32)[full]
    big = noise(150, 150, 271); g = np.sin((v + o_ + 26 * big) / 5.2 + 2.2 * noise(260, 60, 281)); fib = np.sin((v + o_) * 2.1 + 3 * noise(90, 8, 291) + u * .02) * .5 + .5 * noise(8, 1.6, 296)
    return 1 + k * (.15 * g * (.6 + .4 * big.clip(-1, 1)) + .06 * fib + .10 * big)
def tabla(a, b, seed=241, plank=238, freq=9):
    """Mar de tablas: color entre a y b según la veta."""
    ring = grain(520, 26, seed, 46, 380); fine = grain(120, 2.4, seed + 10, 30, 300); pore = np.clip(grain(46, 1.5, seed + 15, 30, 300) - 1.0, 0, 1); wv = (.5 + .5 * np.sin(ring * freq + fine * .8))[..., None]
    bg = (np.asarray(a) * (1 - wv) + np.asarray(b) * wv) * (1 + .06 * fine - .3 * pore)[..., None]
    if plank: q = np.abs(((V + 40) % plank) - plank / 2) - plank / 2 + 1; bg = bg * (1 - .5 * step(q, -.8, .6))[..., None]; bg = bg * (1 + .05 * np.float32((1, -1, .4, -.5))[(np.floor((V + 40) / plank).astype(np.int32)) % 4])[..., None]
    return bg.astype(np.float32), fine
def latón(seed=261, c=(214, 170, 92)): return C3(*c) * (1 + .22 * noise(30, 6, seed))[..., None]
def cerrar(rgb, al, metal, w=2.3):
    """Filete de metal alrededor de cada país, menos sobre la división Europa–Asia, que tiene sus propios colores."""
    q = d_fr > d_edge + 4; rgb, al = over(rgb, al, metal, step(w - d_edge, 0, .8) * q); return over(rgb, al, C3(20, 12, 8), .7 * lines(0, .7, np.abs(d_edge - w - .3)) * land * q)

def madera_ebano():
    """Ébano laqueado con incrustaciones de bronce."""
    bg, fine = tabla(C3(24, 18, 17), C3(50, 37, 31), 641, 0, 7); bg = bg * vine(.35)[..., None]; br = latón(); far = step(d_out, 34, 60) * ~land
    rad = np.hypot(U - 330, V - 830); th = np.arctan2(V - 830, U - 330); ray = np.abs(th * 16 / (2 * np.pi) - np.round(th * 16 / (2 * np.pi))) * 2 * np.pi / 16 * rad; bg = ink_on(bg, .5 * lines(0, .9, ray) * (rad > 60) * far, br)
    for q in (400, 800, 1200, 1600, 2000, 2400): bg = ink_on(bg, .38 * lines(0, .9, np.abs(rad - q)) * far, br)
    bg = drop(bg, ((3, 5, 4, .5),)); bg = guarda(bg, 10, (.95, .88, .78), br, .96, 2.2)
    sh = chapas(.85) * (1 + .20 * bevel(4, .6)) - .16 * np.exp(-d_edge / 5) + .16 * np.clip(1 - np.abs((U * .35 + V) % 900 - 330) / 260, 0, 1) ** 2; rgb, al = light(sh); rgb = np.where(sh[..., None] < 1, C3(30, 10, 6), C3(255, 242, 220)); al = al * land; rgb, al = limite(rgb, al, 11, 1., 1., br); rgb, al = cerrar(rgb, al, br, 3.0); return bg, rgb, al





SEAT = np.array([(207, 74, 62), (62, 120, 204), (221, 165, 45), (76, 154, 87), (138, 91, 190), (63, 177, 196)], np.float32) / 255
SER, SAN = '/usr/share/fonts/truetype/dejavu/DejaVuSerif-Bold.ttf', '/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf'
# Para las vistas previas: letra, color del texto, tinta del borde, rutas y tono de los colores de cada jugador.
LOOK = dict(vitral=(SAN, (255, 252, 240), (14, 12, 18), (255, 214, 110), lambda c: np.clip(c * 1.10, 0, 1)), mosaico=(SAN, (255, 255, 250), (24, 20, 18), (240, 214, 150), lambda c: c * .95),
            cuero_negro=(SAN, (255, 250, 238), (14, 10, 10), (232, 220, 196), lambda c: c * .86))
LOOK['madera_ebano'] = (SER, (255, 246, 224), (14, 10, 10), (228, 184, 108), lambda c: c * .95 + .02)
def preview(name, bg, rgb, a):
    from PIL import ImageFont
    font, fg, ink, way, tone = LOOK[name]; own = dict(zip(IDS, np.random.default_rng(4).permutation(np.arange(len(IDS)) % 6))); pal = np.array([(0, 0, 0)] + [tone(SEAT[own[t]]) for t in IDS], np.float32)
    m = blur(land.astype(np.float32), .5)[..., None]; im = bg * (1 - m) + pal[full] * m; im = (im * (1 - a[..., None]) + rgb * a[..., None])[TOP * R:GH - TOP * R]; q = 1.6
    I_ = Image.fromarray((np.clip(im, 0, 1) * 255).astype(np.uint8)).resize((int((W + 2 * SIDE) * q), int(H * q)), Image.LANCZOS); d = ImageDraw.Draw(I_); names = dict(re.findall(r'([A-Z]+):([^ "]+)', src_kt)); fn = lambda z: ImageFont.truetype(font, int(z * q)); P_ = lambda x, y: ((x + SIDE) * q, y * q)
    for r_ in M['routes']:
        p = np.array(r_['p']).reshape(-1, 2); seg = np.hypot(*np.diff(p, axis=0).T); L_ = seg.sum(); s0 = np.r_[0, np.cumsum(seg)]; gap_ = 12 if name == 'vitral' else 17
        for z in np.arange(3, L_ - 2, gap_):
            f = lambda v: (np.interp(v, s0, p[:, 0]), np.interp(v, s0, p[:, 1])); x, y = P_(*f(z))
            if name == 'vitral': d.ellipse([x - 5, y - 5, x + 5, y + 5], fill=(20, 16, 14)); d.ellipse([x - 3.4, y - 3.4, x + 3.4, y + 3.4], fill=way)
            else: x1, y1 = P_(*f(min(z + 9, L_))); d.line([x, y, x1, y1], fill=way, width=5)
    word = [(('AMÉRICA', 'DEL NORTE'), 5), (('AMÉRICA', 'DEL SUR'), 4), (('EUROPA',), 5), (('ÁFRICA',), 4), (('ASIA',), 6), (('OCEANÍA',), 2)]
    for k, (rows, b) in enumerate(word):
        x, y = M['continents'][k]['c']; col = tuple(int(v * 255) for v in HUE[k])
        for n, row in enumerate(rows + (f'+{b} fichas',)): d.text(P_(x, y + 27 * (n - len(rows) / 2)), row, col, fn(24 if n < len(rows) else 20), 'mm', stroke_width=5, stroke_fill=ink)
    for t in IDS:
        x, y = T[t]['c']; d.text(P_(x, y + 9), str(1 + sum(map(ord, t)) % 5), fg, fn(52), 'mm', stroke_width=6, stroke_fill=ink)
    c = int(110 * q); I_ = I_.crop((c, 0, I_.width - c, I_.height)); I_.resize((I_.width * 5 // 8, I_.height * 5 // 8), Image.LANCZOS).save(f'{out}/{name}.png')
for t in (sys.argv[3:] or ['vitral', 'mosaico', 'cuero_negro', 'madera_ebano']):
    z = globals()[t](); preview(t, *z); 
    if os.environ.get('SAVE'): save(t, *z)
