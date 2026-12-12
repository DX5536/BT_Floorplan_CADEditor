"""Synthetic single-storey house plan, drawn with text-to-cad (build123d), in millimetres.

A test plan for BT Floorplan: walls, openings, door swings, window symbols, dimension chains and
room labels on separate layers. Run:  cad run cad/house_plan.py  then export the printed id to DXF.
"""

import math

import build123d as bd
from cad import model

EXT = 300  # outer wall
INT = 115  # inner wall
W, H = 10_000, 8_000  # outside size

# clear room rectangles (x0, y0, x1, y1) and names
ROOMS = {
    "LIVING / KITCHEN": (EXT, 3_415, 5_943, H - EXT),
    "BEDROOM 1": (EXT, EXT, 3_443, 3_300),
    "BATH": (3_558, EXT, 5_943, 3_300),
    "HALL": (6_058, EXT, W - EXT, 4_300),
    "BEDROOM 2": (6_058, 4_415, W - EXT, H - EXT),
}

# door openings: (x0, y0, x1, y1) through a wall, hinge corner and swing direction
DOORS = [
    # (opening rectangle, hinge point, leaf direction, closed direction)
    ((7_400, 0, 8_400, EXT), (7_400, EXT), (0, 1), (1, 0)),  # entrance
    ((5_943, 3_450, 6_058, 4_250), (6_058, 4_250), (1, 0), (0, -1)),  # hall -> living
    ((7_000, 4_300, 7_800, 4_415), (7_000, 4_415), (0, 1), (1, 0)),  # hall -> bedroom 2
    ((1_200, 3_300, 2_000, 3_415), (1_200, 3_300), (0, -1), (1, 0)),  # living -> bedroom 1
    ((4_300, 3_300, 5_100, 3_415), (4_300, 3_300), (0, -1), (1, 0)),  # living -> bath
]

# window openings in the outer wall: (x0, y0, x1, y1)
WINDOWS = [
    (1_500, H - EXT, 3_500, H),
    (0, 4_500, EXT, 6_500),
    (1_000, 0, 2_500, EXT),
    (4_300, 0, 5_200, EXT),
    (7_000, H - EXT, 9_000, H),
    (W - EXT, 5_200, W, 6_800),
    (W - EXT, 1_500, W, 2_700),
]


def rect(x0, y0, x1, y1, mode=bd.Mode.ADD):
    with bd.Locations(((x0 + x1) / 2, (y0 + y1) / 2)):
        return bd.Rectangle(x1 - x0, y1 - y0, mode=mode)


def walls():
    with bd.BuildSketch() as s:
        rect(0, 0, W, H)
        for r in ROOMS.values():
            rect(*r, mode=bd.Mode.SUBTRACT)
        for (o, *_rest) in DOORS:
            rect(*o, mode=bd.Mode.SUBTRACT)
        for o in WINDOWS:
            rect(*o, mode=bd.Mode.SUBTRACT)
    return s.sketch


def door_swings():
    edges = []
    for o, hinge, leaf, closed in DOORS:
        width = max(o[2] - o[0], o[3] - o[1])
        hx, hy = hinge
        tip = (hx + leaf[0] * width, hy + leaf[1] * width)
        edges.append(bd.Line((hx, hy), tip))  # open leaf
        a0 = math.degrees(math.atan2(closed[1], closed[0]))
        a1 = math.degrees(math.atan2(leaf[1], leaf[0]))
        sweep = (a1 - a0 + 180) % 360 - 180
        edges.append(bd.CenterArc((hx, hy), width, a0, sweep))  # swing
    return edges


def window_symbols():
    edges = []
    for x0, y0, x1, y1 in WINDOWS:
        if x1 - x0 > y1 - y0:  # horizontal wall: three lines along the wall
            for y in (y0, (y0 + y1) / 2, y1):
                edges.append(bd.Line((x0, y), (x1, y)))
        else:
            for x in (x0, (x0 + x1) / 2, x1):
                edges.append(bd.Line((x, y0), (x, y1)))
    return edges


def dim_chain(points, y_line, y_ref, horizontal=True, size=180):
    """A dimension chain: extension lines, the dim line, 45° ticks and each value as outline text."""
    edges, texts = [], []
    def xy(a, b):
        return (a, b) if horizontal else (b, a)
    for p in points:
        edges.append(bd.Line(xy(p, y_ref), xy(p, y_line + (-150 if y_line < y_ref else 150))))
        t = 90
        edges.append(bd.Line(xy(p - t, y_line - t), xy(p + t, y_line + t)))
    edges.append(bd.Line(xy(points[0], y_line), xy(points[-1], y_line)))
    for a, b in zip(points, points[1:]):
        mid = (a + b) / 2
        off = 60 + size / 2
        tx, ty = xy(mid, y_line + (off if horizontal else -off))
        txt = bd.Text(str(round(b - a)), font_size=size, rotation=0 if horizontal else 90)
        texts.append(bd.Pos(tx, ty) * txt)
    return edges, texts


def dimensions():
    edges, texts = [], []
    xs = [0, EXT, 3_443, 3_558, 5_943, 6_058, W - EXT, W]
    for chain, line in ((xs, -700), ([0, W], -1_300)):
        e, t = dim_chain(chain, line, 0)
        edges += e
        texts += t
    ys = [0, EXT, 3_300, 3_415, H - EXT, H]
    for chain, line in ((ys, -700), ([0, H], -1_300)):
        e, t = dim_chain(chain, line, 0, horizontal=False)
        edges += e
        texts += t
    return edges, texts


def labels():
    out = []
    for name, (x0, y0, x1, y1) in ROOMS.items():
        cx, cy = (x0 + x1) / 2, (y0 + y1) / 2
        area = (x1 - x0) * (y1 - y0) / 1e6
        out.append(bd.Pos(cx, cy + 180) * bd.Text(name, font_size=260))
        out.append(bd.Pos(cx, cy - 200) * bd.Text(f"{area:.2f} m²".replace(".", ","), font_size=200))
    return out


@model
def house_plan():
    wall = walls()
    wall.label = "WALLS"
    doors = bd.Compound(door_swings(), label="DOOR REF")
    windows = bd.Compound(window_symbols(), label="WINDOW REF")
    dim_edges, dim_texts = dimensions()
    dims = bd.Compound(dim_edges, label="DIM")
    dim_text = bd.Compound(dim_texts, label="DIM TEXT NOTE")
    names = bd.Compound(labels(), label="ROOM NOTE")
    return bd.Compound(children=[wall, doors, windows, dims, dim_text, names], label="house_plan")


if __name__ == "__main__":
    house_plan()
