"""Adds true DXF DIMENSION entities to the text-to-cad house plan, so BT Floorplan finds them as slots.

text-to-cad writes text as outlines (cut files need geometry), which our dimension detector can't read.
Usage:  python cad/add_dimensions.py cad/DXF/house_plan.dxf cad/DXF/house_plan_bt.dxf
Needs ezdxf. Imports the room table from house_plan.py, so both stay in step.
"""

import ast
import pathlib
import sys

import ezdxf

SRC, OUT = sys.argv[1], sys.argv[2]

# read the constants from house_plan.py without importing build123d
tree = ast.parse(pathlib.Path(__file__).with_name("house_plan.py").read_text(encoding="utf-8"))
consts = {}
for node in tree.body:
    if isinstance(node, ast.Assign) and isinstance(node.targets[0], (ast.Name, ast.Tuple)):
        try:
            value = eval(compile(ast.Expression(node.value), "house_plan", "eval"), {}, consts)
        except Exception:
            continue
        target = node.targets[0]
        if isinstance(target, ast.Tuple):
            for t, v in zip(target.elts, value):
                consts[t.id] = v
        else:
            consts[target.id] = value
EXT, W, H, ROOMS = consts["EXT"], consts["W"], consts["H"], consts["ROOMS"]

doc = ezdxf.readfile(SRC)
doc.header["$INSUNITS"] = 4  # mm
msp = doc.modelspace()
if "MASSE" not in doc.layers:
    doc.layers.add("MASSE", color=1)
style = doc.dimstyles.get("EZDXF") if "EZDXF" in doc.dimstyles else doc.dimstyles.new("EZDXF")
style.dxf.dimtxt = 180
style.dxf.dimasz = 120
style.dxf.dimtsz = 90  # architectural ticks instead of arrows
style.dxf.dimdec = 0
style.dxf.dimexo = 60
style.dxf.dimexe = 100
style.dxf.dimgap = 50


def dim(p1, p2, base, angle=0):
    d = msp.add_linear_dim(base=base, p1=p1, p2=p2, angle=angle, dimstyle="EZDXF", dxfattribs={"layer": "MASSE"})
    d.render()


# outside: overall width and depth, above and right of the house (the left/bottom carry the drawn chains)
dim((0, H), (W, H), (0, H + 900))
dim((W, 0), (W, H), (W + 900, 0), angle=90)
# each room: clear width and clear depth, inside the room near its walls
for x0, y0, x1, y1 in ROOMS.values():
    dim((x0, y1), (x1, y1), (0, y1 - 450))
    dim((x0, y0), (x0, y1), (x0 + 450, 0), angle=90)

doc.saveas(OUT)
print(f"wrote {OUT}: {2 + 2 * len(ROOMS)} dimensions on layer MASSE")
