"""Makes MB Round, the font of the MaterialBox apps: Outfit (https://github.com/Outfitio/Outfit-Fonts) with its
corners and stroke ends rounded. Both are under the SIL Open Font License; see app/src/main/assets/licenses/MB_Round_OFL.txt.

    pip install fonttools brotli shapely
    python3 scripts/make-font.py "Outfit[wght].ttf" OUT_FOLDER

It writes mb_round_<weight>.ttf for the apps and .woff2 for the web pages.
"""
import math
import sys
from multiprocessing import Pool

from fontTools.pens.basePen import BasePen
from fontTools.pens.ttGlyphPen import TTGlyphPen
from fontTools.ttLib import TTFont
from fontTools.varLib.instancer import instantiateVariableFont
from shapely.geometry import MultiPolygon, Polygon
from shapely.ops import unary_union

NAME = "MB Round"
# How wide a stroke is at each weight, in thousandths of the font's size. Its ends are rounded by almost half of it.
WEIGHTS = {400: ("Regular", 72), 500: ("Medium", 88), 600: ("SemiBold", 108), 700: ("Bold", 128)}
ROUND = 0.47
INNER = 18


class Flat(BasePen):
    """The outline as many short lines."""

    def __init__(self, glyphs):
        super().__init__(glyphs)
        self.rings = []

    def _moveTo(self, p): self.rings.append([p])
    def _lineTo(self, p): self.rings[-1].append(p)

    def _curveToOne(self, a, b, c):
        p = self.rings[-1][-1]
        for i in range(1, 25):
            t = i / 24; u = 1 - t
            self.rings[-1].append(tuple(u**3 * p[k] + 3 * u * u * t * a[k] + 3 * u * t * t * b[k] + t**3 * c[k] for k in (0, 1)))

    def _qCurveToOne(self, a, c):
        p = self.rings[-1][-1]
        for i in range(1, 17):
            t = i / 16; u = 1 - t
            self.rings[-1].append(tuple(u * u * p[k] + 2 * u * t * a[k] + t * t * c[k] for k in (0, 1)))


def area(ring): return sum(a[0] * b[1] - b[0] * a[1] for a, b in zip(ring, ring[1:] + ring[:1])) / 2


def shape(rings):
    """The filled shape. Largest first, so the letter inside the ring of a © survives the ring's hole."""
    whole = Polygon()
    for r in sorted((r for r in rings if len(r) > 2), key=lambda r: -abs(area(r))):
        piece = Polygon(r).buffer(0)
        whole = whole.union(piece) if area(r) < 0 else whole.difference(piece)
    return whole


def soften(part, radius, inner):
    """Rounds the outer corners of one piece by [radius], or by less where that would lose something thin."""
    # The holes are set aside, or the thin places beside them (the waist of a B) would be nibbled away.
    holes = [Polygon(h) for h in part.interiors]
    part = Polygon(part.exterior)
    r = radius
    while r > 4:
        out = part.buffer(-r).buffer(r, quad_segs=24)
        if out.area > 0 and out.geom_type == part.geom_type and part.difference(out.buffer(r * 0.55)).area < 0.004 * part.area: break
        r *= 0.85
    else: out = part
    out = out.difference(unary_union(holes)) if holes else out
    return out.buffer(inner, quad_segs=12).buffer(-inner, quad_segs=12)


def curves(ring, pen, clockwise):
    """Draws a ring of short lines as smooth curves: points inside a bend become its control points."""
    pts = [(x, y) for x, y in ring[:-1]]
    if (area(pts) < 0) != clockwise: pts.reverse()
    n = len(pts)
    if n < 3: return
    def bend(i):
        a, b, c = pts[i - 1], pts[i], pts[(i + 1) % n]
        one, two = math.dist(a, b), math.dist(b, c)
        turn = abs((math.atan2(c[1] - b[1], c[0] - b[0]) - math.atan2(b[1] - a[1], b[0] - a[0]) + math.pi) % (2 * math.pi) - math.pi)
        return max(one, two) < 90 and turn < math.radians(40)
    smooth = [bend(i) for i in range(n)]
    whole = lambda p: (round(p[0]), round(p[1]))
    middle = lambda a, b: ((a[0] + b[0]) / 2, (a[1] + b[1]) / 2)
    start = next((i for i in range(n) if not smooth[i]), None)
    if start is None:
        pen.moveTo(whole(middle(pts[-1], pts[0])))
        for i in range(n): pen.qCurveTo(whole(pts[i]), whole(middle(pts[i], pts[(i + 1) % n])))
        pen.closePath(); return
    order = [(start + k) % n for k in range(n)]
    pen.moveTo(whole(pts[start]))
    held = []
    for i in order[1:] + [start]:
        if smooth[i]: held.append(whole(pts[i]))
        elif held: pen.qCurveTo(*held, whole(pts[i])); held = []
        elif i != start: pen.lineTo(whole(pts[i]))
    pen.closePath()


def make(source, out, weight):
    style, stem = WEIGHTS[weight]
    font = instantiateVariableFont(TTFont(source), {"wght": weight})
    k = font["head"].unitsPerEm / 1000
    glyphs = font.getGlyphSet()
    drawn = {}
    for name in font.getGlyphOrder():
        pen = Flat(glyphs); glyphs[name].draw(pen)
        if not pen.rings: continue
        whole = shape(pen.rings)
        parts = whole.geoms if isinstance(whole, MultiPolygon) else [whole]
        drawn[name] = unary_union([soften(p, stem * ROUND * k, INNER * k) for p in parts if not p.is_empty]).simplify(0.3 * k)
    for name, s in drawn.items():
        pen = TTGlyphPen(None)
        for p in s.geoms if hasattr(s, "geoms") else [s]:
            curves(list(p.exterior.coords), pen, True)
            for hole in p.interiors: curves(list(hole.coords), pen, False)
        font["glyf"][name] = pen.glyph()
        font["glyf"][name].recalcBounds(font["glyf"])
        font["hmtx"][name] = (font["hmtx"][name][0], font["glyf"][name].xMin if font["glyf"][name].numberOfContours else 0)
    for table in ("fpgm", "prep", "cvt ", "gasp", "STAT", "HVAR", "MVAR", "avar", "DSIG"):
        if table in font: del font[table]
    names = font["name"]
    kept = {n.nameID: n.toUnicode() for n in names.names if n.nameID in (0, 13, 14)}
    names.names = []
    kept[0] = kept.get(0, "") + " Rounded for the MaterialBox apps."
    regular = weight in (400, 700)
    kept |= {1: NAME if regular else f"{NAME} {style}", 2: style if regular else "Regular", 3: f"{NAME} {style} 1.0", 4: f"{NAME} {style}",
             5: "Version 1.000", 6: f"MBRound-{style}", 16: NAME, 17: style}
    for i, text in sorted(kept.items()): names.setName(text, i, 3, 1, 0x409)
    font["OS/2"].usWeightClass = weight
    font["OS/2"].fsSelection = font["OS/2"].fsSelection & ~0x61 | {400: 0x40, 700: 0x20}.get(weight, 0)
    font["head"].macStyle = 1 if weight == 700 else 0
    font["maxp"].recalc(font)
    font.save(f"{out}/mb_round_{style.lower()}.ttf")
    font.flavor = "woff2"; font.save(f"{out}/mb_round_{style.lower()}.woff2")
    return f"{style}: {len(drawn)} letters"


if __name__ == "__main__":
    with Pool(4) as pool:
        for line in pool.starmap(make, [(sys.argv[1], sys.argv[2], w) for w in WEIGHTS]): print(line)
