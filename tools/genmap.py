"""Genera map.json: el tablero del juego, dibujado a mano para esta app.

Uso: python genmap.py salida.json      (hace falta shapely)

Cada masa de tierra es una costa (anillo en sentido horario) más las fronteras que la cortan. Las fronteras van de nudo a
nudo: un punto de la costa o la punta de otra frontera. "x,y" es un punto de curva y "x,y!" una punta. El programa arma
los países, los compara con el tablero del motor y avisa si falta o sobra algún límite.
"""
import json, re, sys, pathlib
from shapely.geometry import Polygon, LineString, Point, box
from shapely.ops import linemerge, polygonize, unary_union

W, H, DEPTH = 2420, 1190, 14             # DEPTH: alto del relieve, que cae hacia abajo
GAP, ROUND = 3.0, 1.6                    # media separación entre países y radio mínimo de las puntas

# país: centro de la ficha y, si no va justo debajo, lugar del nombre
C = dict(
    ALASKA=(174, 352), YUKON=(312, 276), CANADA=(470, 138), LABRADOR=(690, 270), GROENLANDIA=(920, 84), NEWYORK=(550, 342), OREGON=(312, 440), CALIFORNIA=(484, 462), MEXICO=(642, 570),
    COLOMBIA=(790, 680), PERU=(774, 804), BRASIL=(980, 772), CHILE=(758, 948), ARGENTINA=(860, 938), URUGUAY=(1000, 930),
    ISLANDIA=(1108, 324), GRANBRETANA=(1296, 398), SUECIA=(1440, 188), RUSIA=(1640, 262), ALEMANIA=(1568, 444), FRANCIA=(1406, 500), ESPANA=(1262, 602), ITALIA=(1522, 588),
    SAHARA=(1424, 840), EGIPTO=(1718, 800), ETIOPIA=(1690, 898), ZAIRE=(1552, 936), SUDAFRICA=(1680, 1026), MADAGASCAR=(1940, 968),
    ARAL=(1746, 104), SIBERIA=(1882, 130), KAMCHATKA=(2022, 70), MONGOLIA=(1862, 264), GOBI=(1894, 380), TURQUIA=(1800, 466), ISRAEL=(1806, 588), CHINA=(2092, 372), INDIA=(2112, 502), JAPON=(2236, 176),
    SUMATRA=(1998, 760), BORNEO=(2134, 688), JAVA=(2288, 664), AUSTRALIA=(2226, 896))
NAME = {}

LANDS = {
    "norteamérica": ("""231,302! 238,264 262,240 256,204 282,186! 292,160 330,150 356,122 386,92 388,54 424,26 476,22! 512,34 540,28! 558,66 606,90! 580,122 592,152! 562,176 568,206! 545,228
        556,262 600,274 642,262! 634,232 660,206 676,176! 702,164 724,196 752,214! 748,252 778,284! 750,304 738,340 729,367 716,398 722,430 738,462! 714,470 700,440 664,428 620,439 616,462 606,487
        622,508 648,520 678,510! 708,526 704,556 720,582 738,598 744,624! 724,644 700,650! 672,638 636,626 598,612 570,586 554,548! 552,576 568,608! 540,596 516,564 500,533
        470,556 430,562 392,554 342,548 318,556 290,540 262,548! 246,514 216,508 196,486! 170,466 148,440 118,416 76,438! 102,392 108,346 144,304 150,264 168,236! 190,244 208,262! 196,284""",
        ["231,302 246,336 246,360 274,378", "274,378 236,404 214,434 170,466", "330,150 360,176 356,226 388,286 423,338", "274,378 320,362 372,356 423,338", "423,338 460,340",
         "460,340 474,292 496,270 520,256", "520,256 545,228", "520,256 556,292 600,332 660,358 729,367", "460,340 480,368 494,400", "494,400 550,416 620,439", "494,400 438,424 404,444 384,500 342,548",
         "606,487 566,490 530,516 500,533"]),
    "groenlandia": ("790,60! 824,62 860,34 916,16 962,24 990,56 1038,80! 1010,104 998,140 996,176 972,208 956,248! 934,246 926,212 892,186 884,148 858,120 818,124 790,104 808,82!", []),
    "sudamérica": ("""768,622! 800,612 838,624 875,636 900,634 930,664 974,690 1020,704 1066,736 1124,790! 1096,830 1062,856 1052,900 1072,926 1062,966 1030,992 984,992 944,976 918,946
        922,984 938,1012! 914,1034 884,1040 888,1060! 864,1070 868,1090! 846,1098 842,1114 824,1126! 806,1122 786,1130 762,1118! 750,1080 736,1040 724,996 712,944 716,898 706,856 698,812 688,782 690,754 676,730 668,702! 716,674 748,650""",
        ["875,636 866,690 846,752", "690,754 760,762 846,752", "846,752 876,792 880,830 868,868", "716,898 742,874 790,866", "790,866 826,856 868,868", "868,868 902,864 928,882 958,892",
         "958,892 1010,894 1052,900", "958,892 934,914 918,946", "790,866 802,930 796,1010 806,1070 806,1122"]),
    "islandia": ("1040,300! 1064,270 1092,280! 1110,258 1148,262 1152,290! 1182,312 1170,346 1180,372! 1146,392 1108,406 1070,398 1042,372 1052,344! 1022,330", []),
    "gran bretaña": ("1318,286! 1338,300 1328,330 1348,346! 1334,378 1356,410 1352,444! 1318,452 1286,472 1252,462 1212,448! 1244,424 1238,398! 1262,380 1268,350 1290,330 1294,302", []),
    "eurasia": ("""1530,130 1548,98 1582,92! 1604,70 1640,58 1668,68! 1660,96 1690,72 1698,42! 1730,32 1766,24 1790,14! 1812,42 1822,62 1836,32! 1858,32 1870,54! 1894,48 1912,68 1938,64! 1962,76
        1966,48 1996,32 2018,16! 2040,36 2082,44 2114,64! 2088,84 2072,108 2044,130 2070,150 2088,182 2092,222 2112,250 2148,250 2168,278 2178,318! 2156,316 2140,296 2124,312! 2142,342 2184,346 2222,334! 2216,366 2248,384 2240,414 2226,436
        2242,464 2236,500 2250,534! 2226,552 2216,592! 2192,556 2150,548 2112,560 2090,592 2076,628 2062,668! 2040,656 2020,634! 2038,594 2044,562 2030,540 2004,534 1972,524 1948,542!
        1930,524 1912,506 1904,536! 1896,552 1910,576 1896,602! 1910,628 1886,648 1872,684! 1840,668 1812,662 1788,640 1762,648! 1740,622 1712,608 1702,588 1706,566 1690,548! 1660,528
        1636,540 1618,562 1600,594! 1584,566 1566,548 1576,576 1562,596! 1580,630 1600,660 1632,684! 1604,700 1600,734! 1568,708 1528,680 1494,642 1476,600 1462,562 1436,572 1400,576 1376,592 1352,606
        1338,630 1312,650 1290,674 1258,670 1220,686! 1204,664 1208,634 1184,612! 1204,588 1200,558! 1236,560 1262,544 1312,552 1316,534 1340,518 1322,494! 1356,482 1372,458 1404,452 1442,426
        1452,404 1474,398 1476,368! 1498,376 1520,362 1544,364 1540,338 1556,310! 1536,284 1530,250 1512,226 1490,250 1462,254! 1440,282 1404,292 1382,270! 1392,238 1364,222 1370,186! 1392,164 1412,136 1446,132 1478,110! 1506,110""",
        ["1530,130 1524,176 1512,226", "1660,96 1646,136 1682,158 1692,204 1736,230", "1822,62 1812,108 1800,150 1774,164 1778,222", "1736,230 1778,222", "1778,222 1830,226 1890,222 1978,192",
         "1962,76 1956,104 1976,126 1998,146", "1998,146 2044,130", "1998,146 1996,172 1978,192", "1978,192 1982,250 1998,300", "1776,342 1840,330 1900,322 1998,300", "1736,230 1748,284 1776,342",
         "1776,342 1796,386 1818,424", "1998,300 2012,350 2002,400 1984,450", "1744,440 1780,422 1818,424", "1818,424 1860,466 1912,506", "1544,364 1590,374 1640,390 1684,426 1744,440", "1744,440 1712,464 1660,528",
         "1442,426 1466,470 1478,526", "1478,526 1462,562", "1478,526 1520,532 1566,548", "1312,552 1340,574 1352,606", "1896,552 1850,530 1800,526 1748,542 1706,566", "2226,436 2170,466 2120,456 2050,472 1984,450", "1984,450 1970,486 1972,524"]),
    "japón": ("2248,84! 2286,98 2292,130! 2270,146 2276,186 2252,220 2216,234 2192,264! 2160,250 2160,212! 2190,196 2200,164 2214,138 2216,106", []),
    "áfrica": ("""1540,782 1580,780 1624,776 1672,782 1694,756! 1724,744 1746,764 1776,780 1802,804! 1836,804 1860,818! 1826,848 1804,872 1784,896 1824,914! 1800,944 1764,970 1756,1000 1734,1028! 1746,1066 1730,1098 1700,1120 1678,1150!
        1650,1124 1620,1104 1612,1072 1592,1048 1578,1030 1546,1010 1532,988! 1494,990 1456,978 1428,976 1398,956 1372,920 1334,884 1310,850! 1334,812 1344,772! 1374,762 1404,742 1446,746 1496,756""",
        ["1540,782 1546,812 1580,832", "1580,832 1548,860 1532,892", "1532,892 1480,920 1428,976", "1580,832 1640,836 1700,850 1748,882 1784,896", "1532,892 1580,896 1602,930 1644,950", "1764,970 1710,966 1644,950", "1644,950 1626,990 1578,1030"]),
    "madagascar": ("1894,904! 1930,914 1966,888 1998,888! 1990,930 2006,964 1988,1000 1986,1038! 1952,1052 1920,1094 1886,1102! 1884,1060 1900,1024 1880,990 1888,950", []),
    "sumatra": ("1990,698! 2014,712 2030,740 2060,752 2070,794 2100,842! 2054,830 2020,814 1978,806 1936,784 1946,742! 1976,728", []),
    "borneo": ("2144,620! 2178,634 2174,672 2192,706 2178,750! 2146,740 2112,748 2092,720 2072,690! 2106,668 2124,646", []),
    "java": ("2268,590! 2306,584 2334,618 2326,664 2338,706 2314,750! 2276,774 2246,744 2250,706 2220,672! 2242,638", []),
    "australia": ("2074,908! 2100,872 2130,864 2150,830 2180,820 2208,804! 2216,838 2240,852! 2262,826 2278,792! 2296,830 2318,862 2344,900 2336,944 2304,976 2276,1010! 2240,984 2206,960 2160,964 2116,988! 2092,960 2100,930", []),
}
ISLETS = dict(ARGENTINA=["820,1138! 840,1134 858,1142 886,1150! 850,1156 826,1154", "932,1096! 950,1088 960,1098! 942,1110", "964,1102! 984,1090 994,1100! 972,1114"])

# Rutas marítimas: se escriben de país a país y se recortan en la costa. "→" sale por el borde del mapa.
R = """
ALASKA→KAMCHATKA 172,280 172,196 146,170 0,170
KAMCHATKA→ALASKA 2090,64 2118,40 2420,40
CHILE→AUSTRALIA 770,1060 0,1060
AUSTRALIA→CHILE 2300,930 2352,1016 2378,1030 2420,1030
LABRADOR-GROENLANDIA 676,220 676,122 720,80 840,80
NEWYORK-GROENLANDIA 700,400 862,400 944,318 944,200
GROENLANDIA-ISLANDIA 980,150 1050,150 1108,208 1108,300
ISLANDIA-SUECIA 1140,296 1232,296 1318,210 1400,210
ISLANDIA-GRANBRETANA 1140,372 1178,410 1270,410
GRANBRETANA-ALEMANIA 1310,350 1420,350 1490,420
GRANBRETANA-ESPANA 1272,440 1272,580
ESPANA-SAHARA 1300,610 1392,702 1392,790
BRASIL-SAHARA 1080,796 1200,796 1254,850 1340,850
MEXICO-COLOMBIA 700,626 780,650
ALEMANIA-EGIPTO 1640,510 1640,800
TURQUIA-EGIPTO 1676,500 1676,800
ISRAEL-EGIPTO 1770,620 1770,800
KAMCHATKA-JAPON 2060,96 2180,96 2240,140
CHINA-JAPON 2070,228 2200,228
INDIA-SUMATRA 2052,630 2006,684 2006,750
INDIA-BORNEO 2148,520 2148,680
SUMATRA-AUSTRALIA 2040,780 2100,780 2136,816 2136,900
BORNEO-AUSTRALIA 2166,700 2166,880
JAVA-AUSTRALIA 2278,740 2278,840
EGIPTO-MADAGASCAR 1820,820 1896,820 1936,860 1936,950
ZAIRE-MADAGASCAR 1500,950 1500,1112 1554,1166 1850,1166 1906,1110 1906,1060
"""
SIGN = [(900, 500), (622, 936), (1236, 110), (1206, 926), (2318, 326), (2054, 1090)]
CONT = ["ALASKA YUKON CANADA LABRADOR GROENLANDIA NEWYORK OREGON CALIFORNIA MEXICO", "COLOMBIA PERU BRASIL ARGENTINA CHILE URUGUAY", "ISLANDIA GRANBRETANA SUECIA ESPANA FRANCIA ALEMANIA ITALIA RUSIA",
        "SAHARA EGIPTO ETIOPIA ZAIRE SUDAFRICA MADAGASCAR", "ARAL SIBERIA KAMCHATKA MONGOLIA GOBI TURQUIA ISRAEL CHINA INDIA JAPON", "SUMATRA BORNEO JAVA AUSTRALIA"]


def read(s): return [(float(x), float(y.rstrip("!")), y.endswith("!")) for x, y in (p.split(",") for p in s.split())]


def spline(p):
    """Curva que pasa por todos los puntos (Catmull-Rom centrípeta) y se quiebra en las puntas."""
    out, i = [p[0][:2]], 0
    while i < len(p) - 1:
        j = i + 1
        while j < len(p) - 1 and not p[j][2]: j += 1
        q = [a[:2] for a in p[i:j + 1]]
        if len(q) == 2:
            # tramo entre dos puntas: apenas combado, para que no parezca hecho con regla
            (x0, y0), (x1, y1) = q; n = 6; k = .05
            out += [(x0 + (x1 - x0) * t - (y1 - y0) * k * 4 * t * (1 - t), y0 + (y1 - y0) * t + (x1 - x0) * k * 4 * t * (1 - t)) for t in (a / n for a in range(1, n + 1))]
        else:
            q = [(2 * q[0][0] - q[1][0], 2 * q[0][1] - q[1][1])] + q + [(2 * q[-1][0] - q[-2][0], 2 * q[-1][1] - q[-2][1])]
            for a, b, c, d in zip(q, q[1:], q[2:], q[3:]):
                t = [0.]
                for u, v in ((a, b), (b, c), (c, d)): t.append(t[-1] + max(1e-3, ((u[0] - v[0]) ** 2 + (u[1] - v[1]) ** 2) ** .25))
                n = max(3, int(LineString([b, c]).length / 5))
                for m in range(1, n + 1):
                    s = t[1] + (t[2] - t[1]) * m / n; mix = lambda P, Q, s0, s1: tuple(((s1 - s) * g + (s - s0) * h) / (s1 - s0) for g, h in zip(P, Q))
                    A1, A2, A3 = mix(a, b, t[0], t[1]), mix(b, c, t[1], t[2]), mix(c, d, t[2], t[3]); out.append(mix(mix(A1, A2, t[0], t[2]), mix(A2, A3, t[1], t[3]), t[1], t[2]))
        out[-1] = p[j][:2]; i = j  # la punta exacta, para que las líneas cierren
    return out


cells, bad = {}, []
for land, (coast, borders) in LANDS.items():
    coast = read(coast); borders = [read(b) for b in borders]; at = {p[:2]: i for i, p in enumerate(coast)}; ends = [e[:2] for b in borders for e in (b[0], b[-1])]
    lost = [e for e in set(ends) if e not in at and ends.count(e) < 3]
    if lost: sys.exit(f"{land}: nudos sueltos {lost}")
    knots = sorted(at[e] for e in set(ends) if e in at)
    if not knots: k = next(i for i, p in enumerate(coast) if p[2]); coast = coast[k:] + coast[:k + 1]; faces = [Polygon(spline(coast))]
    else:
        lines = [LineString(spline(b)) for b in borders]
        for a, b in zip(knots, knots[1:] + knots[:1]): lines.append(LineString(spline(coast[a:b + 1] if b > a else coast[a:] + coast[:b + 1])))
        faces = list(polygonize(unary_union(lines)))
    for f in faces:
        own = [k for k, c in C.items() if f.contains(Point(c[:2]))]
        if len(own) != 1: bad.append((land, [round(v) for v in f.bounds], own)); continue
        cells[own[0]] = f.buffer(0)
if bad or len(cells) < 43: sys.exit(f"piezas mal armadas {bad}; sin dibujar {sorted(set(C) - set(cells))}")

src = (pathlib.Path(__file__).parent.parent / "engine/src/main/kotlin/conquista/engine/WorldMap.kt").read_text()
board = {frozenset(e.split("-")) for e in re.search(r'edges = """(.*?)"""', src, re.S).group(1).split()}; shown = dict(re.findall(r'([A-Z]+):([^ "]+)', src))
ids = list(cells); touch = {}
for i, a in enumerate(ids):
    for b in ids[i + 1:]:
        l = cells[a].intersection(cells[b]).length
        if l > 0: touch[frozenset((a, b))] = l
routes = []
for row in R.strip().splitlines(): name, *pts = row.split(); a, b = re.split("[-→]", name); routes.append((a, b, "→" in name, [p[:2] for p in read(" ".join(pts))]))
drawn = set(touch) | {frozenset(r[:2]) for r in routes}
print("FALTAN", [sorted(x) for x in board - drawn], "SOBRAN", [sorted(x) for x in drawn - board], "CORTAS", [(sorted(k), round(v)) for k, v in touch.items() if v < 34])

shape = {k: [c.buffer(-GAP - ROUND).buffer(ROUND, quad_segs=4).simplify(.3)] for k, c in cells.items()}
for k, s in shape.items(): shape[k] = sorted((p for g in s for p in getattr(g, "geoms", [g]) if p.area > 300), key=lambda p: -p.area)
for k, l in ISLETS.items(): shape[k] += [Polygon(spline(read(s) + read(s)[:1])).buffer(0).simplify(.3) for s in l]
out = []
for a, b, edge, p in routes:
    l = LineString(p).difference(unary_union([Polygon(q.exterior) for k in ((a,) if edge else (a, b)) for q in shape[k]])); l = max(getattr(l, "geoms", [l]), key=lambda g: g.length)
    for k, c in cells.items():
        if k not in (a, b) and l.distance(c) < 6: print("PISA", a, b, "→", k, round(l.distance(c)))
    if l.length < 24: print("RUTA CORTA", a, b, round(l.length))
    out.append(dict(a=a, b=b, edge=int(edge), p=[round(v, 1) for q in l.coords for v in q]))
name = {}
for k, c in C.items():
    x, y = c[:2]; nx, ny = name[k] = NAME.get(k, (x, y + 36)); h = 6.1 * len(shown[k]) + 4; body = unary_union(shape[k]); r = body.exterior.distance(Point(x, y)) if body.geom_type == "Polygon" else shape[k][0].exterior.distance(Point(x, y))
    t = box(nx - h, ny - 11, nx + h, ny + 11); alien = sum(t.intersection(cells[o]).area for o in cells if o != k) / t.area
    if r < 27 or alien > .06: print("JUSTO", k, "radio", round(r), "nombre sobre otro país", round(alien * 100), "%")
    b = body.bounds; assert b[0] > 8 and b[1] > 2 and b[2] < W - 8 and b[3] < H - DEPTH, (k, b)
flat = lambda g: [round(v, 1) for q in g.exterior.coords[:-1] for v in q]
cut = []   # límite entre continentes pegados
mass = [unary_union([cells[k] for k in m.split()]) for m in CONT]
for i in range(6):
    for j in range(i):
        l = unary_union([g for g in getattr(mass[i].intersection(mass[j]), "geoms", [mass[i].intersection(mass[j])]) if "Line" in g.geom_type])
        if l.length > 20: l = linemerge(l) if l.geom_type != "LineString" else l; cut += [g for g in getattr(l, "geoms", [l]) if g.length > 5]
print("frontera", [round(g.length) for g in cut])
json.dump(dict(w=W, h=H, depth=DEPTH, territories={k: dict(c=list(C[k][:2]), n=list(name[k]), p=[flat(p) for p in shape[k]]) for k in C},
               continents=[dict(c=SIGN[i], p=[flat(q) for g in [unary_union([p.buffer(GAP + 3) for k in m.split() for p in shape[k]]).buffer(-2.4).simplify(.4)] for q in getattr(g, "geoms", [g])]) for i, m in enumerate(CONT)], routes=out, frontier=[[round(v, 1) for q in g.simplify(.4).coords for v in q] for g in cut]),
          open(sys.argv[1], "w"), separators=(",", ":"))
