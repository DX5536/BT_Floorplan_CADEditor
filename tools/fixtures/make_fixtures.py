"""Generate synthetic DXF test fixtures (DXF_SPEC.md section 6). Dev-only, needs `pip install ezdxf`.

Usage:  python tools/fixtures/make_fixtures.py core/dxf/src/test/resources
Mirrors the structure of the real (client, not committed) Lageplan files: UTM coordinates,
exploded dimensions (2-point LWPOLYLINE + centred TEXT 0.04 m above, decimal comma) on BEMASSUNG.
"""
import math
import sys
from pathlib import Path

import ezdxf

OX, OY = 547900.0, 5809800.0  # ETRS89 / UTM 32N, like the sample


def P(x, y):
    return (OX + x, OY + y)


def exploded_dim(msp, a, b, label, layer="BEMASSUNG", offset=0.0):
    """Dimension line offset perpendicular by `offset`, text 0.04 m above its midpoint (as in the sample)."""
    ax, ay = a
    bx, by = b
    ang = math.atan2(by - ay, bx - ax)
    nx, ny = -math.sin(ang), math.cos(ang)
    a2 = (ax + nx * offset, ay + ny * offset)
    b2 = (bx + nx * offset, by + ny * offset)
    msp.add_lwpolyline([a2, b2], dxfattribs={"layer": layer})
    mx, my = (a2[0] + b2[0]) / 2 + nx * 0.04, (a2[1] + b2[1]) / 2 + ny * 0.04
    rot = math.degrees(ang)
    if rot > 90 or rot <= -90:
        rot += 180  # keep text readable
    t = msp.add_text(label, height=0.2, dxfattribs={"layer": layer, "rotation": rot})
    t.set_placement((mx, my), align=ezdxf.enums.TextEntityAlignment.BOTTOM_CENTER)
    if offset:  # extension lines, like the 131 extra polylines in the sample
        msp.add_lwpolyline([a, a2], dxfattribs={"layer": layer})
        msp.add_lwpolyline([b, b2], dxfattribs={"layer": layer})


def fmt(v):
    return f"{v:.3f}".replace(".", ",")


def exploded_dims_utm(out: Path):
    doc = ezdxf.new("R2010", setup=True)
    doc.header["$INSUNITS"] = 6
    for name, color in [("GEBAEUDE", 7), ("GRENZE", 1), ("BEMASSUNG", 4), ("TEXT", 7), ("BAEUME", 3), ("TUEREN", 5)]:
        doc.layers.add(name, color=color)
    msp = doc.modelspace()
    house = [P(5, 10), P(15.584, 10), P(15.584, 18.22), P(5, 18.22)]
    msp.add_lwpolyline(house, close=True, dxfattribs={"layer": "GEBAEUDE"})
    msp.add_lwpolyline([P(0, 0), P(0, 40), P(19, 40)], dxfattribs={"layer": "GRENZE"})
    msp.add_circle(P(12, 30), 1.5, dxfattribs={"layer": "BAEUME"})
    msp.add_text("Wohnhaus 19D", height=0.35, dxfattribs={"layer": "TEXT"}).set_placement(P(8, 14))
    msp.add_text("Tür 1,70 (0,855 + 0,845)", height=0.2, dxfattribs={"layer": "TEXT"}).set_placement(P(6, 9.5))
    msp.add_lwpolyline([P(6, 10), P(7.7, 10)], dxfattribs={"layer": "TUEREN"})
    # 1-4: house sides, offset dims with extension lines
    exploded_dim(msp, P(5, 10), P(15.584, 10), "10,584", offset=-1.0)
    exploded_dim(msp, P(15.584, 10), P(15.584, 18.22), "8,220", offset=-1.0)
    exploded_dim(msp, P(15.584, 18.22), P(5, 18.22), fmt(10.584), offset=-1.0)
    exploded_dim(msp, P(5, 18.22), P(5, 10), "8,220", offset=-1.0)
    # 5: annotation differs from drawing, with (Plan …) note
    exploded_dim(msp, P(0, 0), P(5, 10), "11,250 (Plan 11,180)")
    # 6-10: boundary to house, short ones
    exploded_dim(msp, P(0, 12), P(5, 12), "5,000")
    exploded_dim(msp, P(0, 14), P(5, 14), "5,010")
    exploded_dim(msp, P(15.584, 30), P(19, 30), "3,416")
    exploded_dim(msp, P(5, 21), P(6.575, 21), "1,575")
    exploded_dim(msp, P(5, 22), P(6.567, 22), "1.567")  # dot decimal also accepted
    # distractor: a number text far from any line
    msp.add_text("2026", height=0.2, dxfattribs={"layer": "BEMASSUNG"}).set_placement(P(18, 2))
    doc.saveas(out / "exploded_dims_utm.dxf")


def corner_dims(out: Path):
    """Two perpendicular dimensions sharing a corner: neither may be taken for the other's extension line."""
    doc = ezdxf.new("R2010", setup=True)
    doc.layers.add("BEMASSUNG", color=4)
    msp = doc.modelspace()
    exploded_dim(msp, P(0, 0), P(3, 0), "3,000")
    exploded_dim(msp, P(0, 0), P(0, 2), "2,000")
    exploded_dim(msp, P(3, 0), P(3, 2), "2,000")
    doc.saveas(out / "corner_dims.dxf")


def native_dims(out: Path):
    doc = ezdxf.new("R2010", setup=True)
    doc.header["$INSUNITS"] = 6
    msp = doc.modelspace()
    msp.add_line((0, 0), (4.25, 0))
    d = msp.add_linear_dim(base=(0, -1), p1=(0, 0), p2=(4.25, 0))
    d.render()
    d2 = msp.add_aligned_dim(p1=(0, 0), p2=(3, 4), distance=0.5, override={"dimpost": ""})
    d2.render()
    doc.saveas(out / "native_dims.dxf")


def umlauts(out: Path):
    for ver, name in [("R2000", "umlauts_cp1252.dxf"), ("R2010", "umlauts_utf8.dxf")]:
        doc = ezdxf.new(ver)
        doc.modelspace().add_text("Tür Mülltonnetor Gebäude 6,5 × 6,5 cm", height=0.2).set_placement((0, 0))
        doc.saveas(out / name)


def blocks_nested(out: Path):
    doc = ezdxf.new("R2010")
    inner = doc.blocks.new("POST")
    inner.add_lwpolyline([(0, 0), (0.065, 0), (0.065, 0.065), (0, 0.065)], close=True)
    outer = doc.blocks.new("FENCE")
    outer.add_line((0, 0), (2, 0))
    outer.add_blockref("POST", (2, 0))
    msp = doc.modelspace()
    msp.add_blockref("FENCE", (10, 5), dxfattribs={"rotation": 90, "xscale": 2, "yscale": 2})
    doc.saveas(out / "blocks_nested.dxf")


def bulge_polyline(out: Path):
    doc = ezdxf.new("R2010")
    # half circle of radius 1 from (0,0) to (2,0) via bulge 1, then straight back
    doc.modelspace().add_lwpolyline([(0, 0, 0, 0, 1), (2, 0, 0, 0, 0)], format="xyseb", close=True)
    doc.saveas(out / "bulge_polyline.dxf")


if __name__ == "__main__":
    out = Path(sys.argv[1] if len(sys.argv) > 1 else "core/dxf/src/test/resources")
    out.mkdir(parents=True, exist_ok=True)
    for f in (exploded_dims_utm, corner_dims, native_dims, umlauts, blocks_nested, bulge_polyline):
        f(out)
    print("fixtures written to", out)
