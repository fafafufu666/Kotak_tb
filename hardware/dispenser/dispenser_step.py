"""Upright pouch dispenser as STEP (true solids for CAD), built from the same parameters as dispenser.py.

dispenser.py builds meshes (STL) for printing. This script rebuilds every part with OpenCascade,
so holes are real cylinders and faces real planes, and writes STEP files that CAD programs
(FreeCAD, Fusion 360, Onshape, SolidWorks) open as editable solids.

Run:  pip install build123d manifold3d trimesh numpy  &&  python3 dispenser_step.py
Out:  step/assembly.step (all parts in place, named and coloured; the travel case beside the box)
      step/<part>.step   (one per part, in the assembly's coordinates, not print orientation)

The parameters and positions come from dispenser.py, so change them there. The script compares
each part's volume with the mesh from dispenser.py and repeats its overlap checks.
"""
import math
import os
import sys

from build123d import (Color, Compound, Face, Location, Plane, Polyline, RectangleRounded, Solid, Vector, Wire,
                       export_step, loft)

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import dispenser as P  # noqa: E402  (parameters, and the mesh parts for the volume check)

# --- Helpers (same meaning as in dispenser.py) --------------------------------------------------

def fuse(parts):
    parts = [p for p in parts if p is not None]
    out = parts[0]
    return out.fuse(*parts[1:]).clean() if len(parts) > 1 else out


def cut(body, cuts):
    return body.cut(*[c for c in cuts if c is not None]).clean()


def common(a, b):
    """a ∩ b as one shape (build123d may hand back a list)."""
    r = a.intersect(b)
    if r is None:
        return None
    sol = r.solids() if hasattr(r, "solids") else [x for x in r]
    return sol[0] if len(sol) == 1 else Compound(sol)


def box(x0, x1, y0, y1, z0, z1):
    return Solid.make_box(x1 - x0, y1 - y0, z1 - z0).moved(Location((x0, y0, z0)))


def cyl(r, z0, z1, x=0.0, y=0.0, r2=None):
    pl = Plane(origin=(x, y, z0))
    if r2 is None or abs(r2 - r) < 1e-9:
        return Solid.make_cylinder(r, z1 - z0, pl)
    return Solid.make_cone(r, r2, z1 - z0, pl)


def xcyl(r, x0, x1, y, z):
    return Solid.make_cylinder(r, x1 - x0, Plane(origin=(x0, y, z), x_dir=(0, 1, 0), z_dir=(1, 0, 0)))


def ycyl(r, y0, y1, x, z):
    return Solid.make_cylinder(r, y1 - y0, Plane(origin=(x, y0, z), x_dir=(1, 0, 0), z_dir=(0, 1, 0)))


def rrect_face(w, d, r, cx=0.0, cy=0.0, plane=Plane.XY):
    """Rounded rectangle face, centred at (cx, cy) in the plane's own x/y."""
    r = min(max(r, 0.01), min(w, d) / 2 - 1e-3)
    f = RectangleRounded(w, d, r).faces()[0]
    return plane * Location((cx, cy, 0)) * f


def slab(w, d, r, z0, z1, cx=0.0, cy=0.0):
    return Solid.extrude(rrect_face(w, d, r, cx, cy, Plane(origin=(0, 0, z0))), Vector(0, 0, z1 - z0))


def shell(inset, z0, z1):
    """Outer footprint moved inward by `inset`, as a solid from z0 to z1."""
    return slab(P.W - 2 * inset, P.D - 2 * inset, P.CORNER_R - inset, z0, z1)


def ring(outer_inset, inner_inset, z0, z1):
    return shell(outer_inset, z0, z1).cut(shell(inner_inset, z0 - 1, z1 + 1))


XZ_FRONT = Plane(origin=(0, 0, 0), x_dir=(1, 0, 0), z_dir=(0, -1, 0))   # local x = x, local y = z, normal -y


def front_cut(w, h, r, cx, cz, y0, y1):
    """Rounded rectangle in the xz plane at (cx, cz), cut from y0 to y1."""
    f = rrect_face(w, h, r, cx, cz, XZ_FRONT.offset(-y1))
    return Solid.extrude(f, Vector(0, -(y1 - y0), 0))


def prism_x(x0, x1, yz):
    pts = [Vector(x0, y, z) for y, z in yz]
    return Solid.extrude(Face(Wire(Polyline(*pts, close=True).edges())), Vector(x1 - x0, 0, 0))


def prism_y(y0, y1, xz):
    pts = [Vector(x, y0, z) for x, z in xz]
    return Solid.extrude(Face(Wire(Polyline(*pts, close=True).edges())), Vector(0, y1 - y0, 0))


def wedge_x(x0, x1, y_wall, depth, z_top):
    y1 = y_wall + depth
    return prism_x(x0, x1, [(y_wall, z_top), (y1, z_top), (y_wall, z_top - abs(depth))])


def wedge_y(y0, y1, x_wall, depth, z_top):
    x1 = x_wall + depth
    return prism_y(y0, y1, [(x_wall, z_top), (x1, z_top), (x_wall, z_top - abs(depth))])


def side_hole(r, depth, y, z, sx):
    x_out = sx * P.W / 2
    return xcyl(r, min(x_out, x_out - sx * depth) - (1 if sx < 0 else 0),
                max(x_out, x_out - sx * depth) + (1 if sx > 0 else 0), y, z)


W, D, WALL, CLR, JOINT_H = P.W, P.D, P.WALL, P.CLR, P.JOINT_H
XI, YI, FRONT_Y, BACK_Y = P.XI, P.YI, P.FRONT_Y, P.BACK_Y
SKIRT_IN = WALL / 2 - CLR / 2
INSET = WALL / 2 + CLR / 2

# --- Parts --------------------------------------------------------------------------------------

def base():
    z_plate = P.Z_TRAY - P.TRAY_PLATE_T
    body = fuse([ring(0, WALL, P.BOTTOM_T, P.Z_TRAY - JOINT_H),
                 shell(INSET, z_plate, P.Z_TRAY)]
                + [cyl(4.0, P.BOTTOM_T, z_plate, x, y) for x, y in P.BOSS_XY])
    cuts = [
        slab(2 * P.ALC_X - 4, P.ALC_BACK_Y - FRONT_Y - 10, 6, P.Z_TRAY - 1.5, P.Z_TRAY + 1, 0, (P.ALC_BACK_Y + FRONT_Y + 6) / 2),
        box(-5.3, 5.3, P.TRAY_SENSOR_Y - 3.1, P.TRAY_SENSOR_Y + 3.1, z_plate - 1, P.Z_TRAY + 1),
    ]
    cuts += [cyl(1.25, P.BOTTOM_T - 1, P.BOTTOM_T + 12, x, y) for x, y in P.BOSS_XY]
    cuts += [cyl(6.0, z_plate - 1, P.Z_TRAY + 1, x, y) for x, y in P.WIRE_HOLES_BASE]
    cuts += [side_hole(1.25, 10, y, P.Z_TRAY - 2, sx) for sx in (-1, 1) for y in P.JOINT_SCREWS_Y]
    return cut(body, cuts)


def motor_keepout():
    x0, x1 = P.MOTOR_FACE_X - P.MOTOR_CAN_L - 1.0, P.MOTOR_FACE_X - 0.01
    can = xcyl(P.MOTOR_CAN_R + 0.6, x0, x1, P.CAN_Y, P.CAN_Z)
    ears = [xcyl(3.8, P.MOTOR_FACE_X - 2.0, x1, y, z) for y, z in P.EARS]
    # (dispenser.py's "web" is the hull of the ears and the can centre, which lie on one line: no volume)
    t = P._t
    wires = xcyl(P.MOTOR_CAN_R + 0.6, x0, x1, P.CAN_Y + 4 * math.sin(t), P.CAN_Z - 4 * math.cos(t))
    return fuse([can, wires] + ears)


def middle():
    z0, zc = P.Z_TRAY, P.Z_SHELF - P.PLATE_T
    AX, IW = P.ALC_X, P.IN_WALL
    body = fuse([
        ring(0, WALL, z0, P.Z_SHELF - JOINT_H),
        ring(0, SKIRT_IN, z0 - JOINT_H, z0),
        shell(WALL, zc, P.Z_SHELF), shell(INSET, P.Z_SHELF - JOINT_H, P.Z_SHELF),
        box(-AX - IW, -AX, FRONT_Y + 1, 50.0, z0, zc),
        box(AX, AX + IW, FRONT_Y + 1, P.ALC_BACK_Y + IW, z0, zc),
        box(-AX - IW, AX + IW, P.ALC_BACK_Y, P.ALC_BACK_Y + IW, z0, zc),
        box(P.ROLLER_X1 + 0.5, P.ROLLER_X1 + 0.5 + IW, P.ROLLER_Y - 7, P.ROLLER_Y + 7, P.ROLLER_Z - 7, zc),
    ] + [xcyl(3.5, -AX, -AX + 4.0, y, z) for y, z in P.EARS])

    oz = z0 - JOINT_H - 1
    opening = front_cut(2 * AX, 2 * (zc - oz), P.ALC_TOP_R, 0, oz, FRONT_Y - 1, FRONT_Y + WALL + 1)
    opening = common(opening, box(-AX, AX, FRONT_Y - 1, FRONT_Y + WALL + 1, oz, zc))
    cuts = [
        opening,
        box(-P.SHAFT_X, P.SHAFT_X, P.DROP_Y0, P.ALC_BACK_Y, zc - 1, P.Z_SHELF + 1),
        box(P.ROLLER_X0 - 0.4, P.ROLLER_X1 + 0.3, P.ROLLER_Y - 11.5, P.ROLLER_Y + 11.5, zc - 1, P.Z_SHELF + 1),
        motor_keepout(),
        xcyl(5.0, P.MOTOR_FACE_X - 1, -AX + 1, P.ROLLER_Y, P.ROLLER_Z),
        xcyl(1.3, P.ROLLER_X1, P.ROLLER_X1 + 4, P.ROLLER_Y, P.ROLLER_Z),
        box(-5, 5, P.HAND_Y - 3, P.HAND_Y + 3, zc - 1, P.Z_SHELF + 1),
        box(-13, 13, P.HAND_Y - 6, P.HAND_Y + 6, P.Z_SHELF - 2.5, P.Z_SHELF + 1),
        xcyl(2.6, -AX - IW - 1, -AX + 1, P.BEAM_Y, P.BEAM_Z),
        xcyl(2.6, AX - 1, AX + IW + 1, P.BEAM_Y, P.BEAM_Z),
        xcyl(P.BUTTON_D / 2, XI - 1, W / 2 + 1, *P.BUTTON_YZ),
        xcyl(P.SWITCH_D / 2, XI - 1, W / 2 + 1, *P.SWITCH_YZ),
    ]
    cuts += [xcyl(1.25, P.MOTOR_FACE_X - 1, -AX + 4.1, y, z) for y, z in P.EARS]
    cuts += [cyl(6.0, zc - 1, P.Z_SHELF + 1, x, y) for x, y in P.WIRE_HOLES_SHELF]
    for dy in (-6, 0, 6):
        for dz in (-6, 0, 6):
            if dy * dy + dz * dz <= 40:
                cuts.append(xcyl(1.0, -W / 2 - 1, -XI + 1, -40 + dy, 60 + dz))
    for sx in (-1, 1):
        for y in P.JOINT_SCREWS_Y:
            cuts.append(side_hole(1.7, WALL, y, P.Z_TRAY - 2, sx))
            cuts.append(side_hole(1.25, 10, y, P.Z_SHELF - 2, sx))
    return cut(body, cuts)


def column():
    z0, ZT = P.Z_SHELF, P.Z_TOP
    sx0, sx1 = P.SHAFT_X, P.SHAFT_X + P.IN_WALL
    fy = P.SHAFT_Y0 - P.IN_WALL
    parts = [
        ring(0, WALL, z0, ZT),
        ring(0, SKIRT_IN, z0 - JOINT_H, z0),
        box(-sx1, -sx0, fy, YI + 0.5, z0, ZT - 0.5),
        box(sx0, sx1, fy, YI + 0.5, z0, ZT - 0.5),
        box(-sx1, sx1, fy, P.SHAFT_Y0, z0 + P.GATE_H, ZT - 0.5),
        wedge_x(-XI + 1, XI - 1, -YI, 3.0, P.Z_DECK),
        wedge_x(-sx1, sx1, fy, -3.0, P.Z_DECK),
        wedge_y(-YI + 6, fy, -XI, 3.0, P.Z_DECK),
        wedge_y(-YI + 6, fy, XI, -3.0, P.Z_DECK),
    ]
    r_in = P.DISP_BW / 2 + 0.4
    z_stop = P.DISP_Z - P.DISP_BH / 2
    for s in (-1, 1):
        def span(a, b):
            return min(s * a, s * b), max(s * a, s * b)
        parts.append(box(*span(r_in, r_in + 2.0), -YI - 0.5, -YI + P.DISP_T + 1.6, z_stop, ZT - 5))
        parts.append(box(*span(r_in - 3.0, r_in + 2.0), -YI + P.DISP_T, -YI + P.DISP_T + 1.6, z_stop, ZT - 5))
        parts.append(wedge_x(*span(r_in - 8, r_in + 2.0), -YI, P.DISP_T + 1.6, z_stop))
    cz = ZT + P.LID_T - P.LOCK_LEN
    catch = fuse([box(-14, 14, P.LOCK_CATCH_Y - 6.4, fy + 0.5, cz - 6, cz + 6),
                  wedge_x(-14, 14, fy, -(fy - (P.LOCK_CATCH_Y - 6.4)), cz - 6)])
    parts.append(catch.cut(box(-15, 15, P.LOCK_CATCH_Y - 7, P.LOCK_CATCH_Y, cz - 0.5, cz + 2.5)))
    body = fuse(parts)

    cuts = [
        front_cut(P.DISP_WIN_W, P.DISP_WIN_H, 2, P.DISP_WIN_DX, P.DISP_Z, FRONT_Y - 1, -YI + 1),
        front_cut(P.DISP_WIN_W + 14, P.DISP_WIN_H + 12, 6, P.DISP_WIN_DX, P.DISP_Z, FRONT_Y - 1, FRONT_Y + 0.8),
        ycyl(P.FP_D / 2, FRONT_Y - 1, -YI + 1, 0, P.FP_Z),
        front_cut(P.FP_D + 10, P.FP_D + 10, 8, 0, P.FP_Z, FRONT_Y - 1, FRONT_Y + 0.8),
        box(-P.LIGHT_X, P.LIGHT_X, FRONT_Y + 0.8, -YI + 1, P.LIGHT_Z0, P.LIGHT_Z1),
        front_cut(9.6, 4.0, 1.6, *P.USB_XZ, YI - 1, BACK_Y + 1),
        ycyl(1.6, YI - 1, BACK_Y + 1, P.LED_XZ[0], P.LED_XZ[1]),
    ]
    cuts += [side_hole(1.7, WALL, y, P.Z_SHELF - 2, sx) for sx in (-1, 1) for y in P.JOINT_SCREWS_Y]
    return cut(body, cuts)


def deck():
    back = P.SHAFT_Y0 - P.IN_WALL - CLR
    plate = common(shell(WALL + CLR, P.Z_DECK, P.Z_DECK + P.DECK_T),
        box(-W / 2, W / 2, -D / 2, back, P.Z_DECK - 1, P.Z_DECK + P.DECK_T + 1))
    return cut(plate, [cyl(6.0, P.Z_DECK - 1, P.Z_DECK + P.DECK_T + 1, x, y) for x, y in [(-50, -30), (50, -30), (0, -10)]])


def lid():
    ZT, LT = P.Z_TOP, P.LID_T
    s = (W - 2.4) / W
    bevel = loft([rrect_face(W, D, P.CORNER_R, plane=Plane(origin=(0, 0, ZT + LT - 1.2))),
                  rrect_face(W * s, D * s, P.CORNER_R * s, plane=Plane(origin=(0, 0, ZT + LT)))])
    lip = ring(WALL + CLR, WALL + CLR + 1.6, ZT - 4, ZT)
    lip = cut(lip, [box(sx * P.SHAFT_X - (CLR if sx > 0 else P.IN_WALL + CLR), sx * P.SHAFT_X + (P.IN_WALL + CLR if sx > 0 else CLR),
                        YI - 5, YI + 1, ZT - 5, ZT + 0.01) for sx in (-1, 1)])
    body = fuse([shell(0, ZT, ZT + LT - 1.2), bevel.solids()[0], lip])
    lock = common(cyl(P.LOCK_HOLE_D / 2, ZT - 1, ZT + LT + 1, 0, P.LOCK_Y),
        box(-P.LOCK_HOLE_D, P.LOCK_HOLE_D, P.LOCK_Y - P.LOCK_FLAT / 2, P.LOCK_Y + P.LOCK_FLAT / 2, ZT - 1, ZT + LT + 1))
    return cut(body, [lock])


def roller():
    Y, Z = P.ROLLER_Y, P.ROLLER_Z
    body = xcyl(P.ROLLER_R, P.ROLLER_X0, P.ROLLER_X1, Y, Z)
    grooves = [xcyl(P.ROLLER_R + 1, x - P.GROOVE_W / 2, x + P.GROOVE_W / 2, Y, Z)
               .cut(xcyl(P.GROOVE_R, x - P.GROOVE_W, x + P.GROOVE_W, Y, Z)) for x in (-P.ORING_X, P.ORING_X)]
    r = P.SHAFT_D / 2 + P.BORE_CLEAR
    hf = (P.SHAFT_FLAT + 2 * P.BORE_CLEAR) / 2
    x0 = P.ROLLER_X0 - 1
    bore = common(xcyl(r, x0, x0 + P.BORE_DEPTH + 1, Y, Z), box(x0 - 1, x0 + P.BORE_DEPTH + 2, Y - r - 1, Y + r + 1, Z - hf, Z + hf))
    axle = xcyl(1.75, P.ROLLER_X1 - 8, P.ROLLER_X1 + 1, Y, Z)
    return cut(body, grooves + [bore, axle])


def follower():
    z0 = P.Z_SHELF + 60
    cy = (YI + P.SHAFT_Y0) / 2
    blk = slab(2 * P.SHAFT_X - 2, (YI - P.SHAFT_Y0) - 2, 3, z0, z0 + 12, 0, cy)
    pocket = slab(2 * P.SHAFT_X - 8, (YI - P.SHAFT_Y0) - 8, 2, z0 + 2, z0 + 13, 0, cy)
    grip = box(-P.SHAFT_X + 1, P.SHAFT_X - 1, cy - 2, cy + 2, z0, z0 + 12)
    return fuse([blk.cut(pocket), grip])


def bottom():
    plate = shell(0, 0, P.BOTTOM_T)
    holes = [cyl(1.7, -1, P.BOTTOM_T + 1, x, y) for x, y in P.BOSS_XY]
    heads = [cyl(3.2, -1, 1.0, x, y, r2=1.7) for x, y in P.BOSS_XY]
    return cut(plate, holes + heads)


def travel_case():
    n = 7
    in_x = n * P.TC_SLOT_T + (n - 1) * P.TC_DIV
    in_y = P.POUCH_W + 2.0
    ox, oy, oz = in_x + 2 * P.TC_WALL, in_y + 2 * P.TC_WALL, P.TC_DEPTH + 2.0
    shell_ = slab(ox, oy, 3, 0, oz).cut(slab(in_x, in_y, 1, 2.0, oz + 1))
    divs = [box(-in_x / 2 + (i + 1) * P.TC_SLOT_T + i * P.TC_DIV, -in_x / 2 + (i + 1) * (P.TC_SLOT_T + P.TC_DIV),
                -in_y / 2, in_y / 2, 1.0, oz - 3) for i in range(n - 1)]
    dots = []
    for i in range(n):
        x = -in_x / 2 + i * (P.TC_SLOT_T + P.TC_DIV) + P.TC_SLOT_T / 2
        for k in range(i + 1):
            dots.append(ycyl(0.8, -oy / 2 - 1, -oy / 2 + 0.6, x, oz - 5 - k * 3.0))
    return cut(fuse([shell_] + divs), dots)


def travel_lid():
    n = 7
    ox = n * P.TC_SLOT_T + (n - 1) * P.TC_DIV + 2 * P.TC_WALL
    oy = P.POUCH_W + 2.0 + 2 * P.TC_WALL
    lx, ly = ox + 2 * (CLR + 1.6), oy + 2 * (CLR + 1.6)
    h = 14.0
    return slab(lx, ly, 3 + 1.9, 0, h).cut(slab(ox + 2 * CLR, oy + 2 * CLR, 3 + CLR, 2.0, h + 1)).clean()


PARTS = {"bottom": bottom, "base": base, "middle": middle, "column": column, "deck": deck, "lid": lid,
         "roller": roller, "follower": follower, "travel_case": travel_case, "travel_lid": travel_lid}

COLOURS = {"bottom": "gray70", "base": "white", "middle": "whitesmoke", "column": "white", "deck": "lightsteelblue",
           "lid": "gainsboro", "roller": "dimgray", "follower": "darkorange", "travel_case": "lightskyblue",
           "travel_lid": "steelblue"}

# The travel case sits beside the box in the assembly; its lid upside down next to it.
TC_PLACE = {"travel_case": Location((W / 2 + 60, 0, 0)), "travel_lid": Location((W / 2 + 60, 80, 14), (180, 0, 0))}


def pouch_path():
    hw = P.POUCH_W / 2
    return fuse([box(-hw, hw, P.SHAFT_Y0 - P.POUCH_D + 0.5, YI - 0.5, P.Z_SHELF + 0.8, P.Z_SHELF + P.POUCH_T + 0.75),
                 box(-hw, hw, P.DROP_Y0 + 1, P.ALC_BACK_Y - 1, P.Z_TRAY + 0.5, P.Z_SHELF + 0.5)])


def common_volume(a, b):
    v = common(a, b)
    return 0.0 if v is None else v.volume


if __name__ == "__main__":
    out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "step")
    os.makedirs(out, exist_ok=True)
    built, children = {}, []
    for name, fn in PARTS.items():
        s = fn()
        if not s.is_valid or len(s.solids()) != 1:
            sys.exit(f"{name}: not one valid solid ({len(s.solids())} solids, valid={s.is_valid()})")
        s = s.solids()[0]
        built[name] = s
        mesh_v = getattr(P, name)().volume()
        bb = s.bounding_box()
        print(f"{name:12s} {bb.size.X:6.1f} x {bb.size.Y:6.1f} x {bb.size.Z:6.1f} mm  volume {s.volume/1000:6.2f} cm3"
              f"  (mesh {mesh_v/1000:6.2f}, {100 * (s.volume - mesh_v) / mesh_v:+.2f} %)")
        s.label, s.color = name, Color(COLOURS[name])
        export_step(s, os.path.join(out, f"{name}.step"))
        placed = s.moved(TC_PLACE[name]) if name in TC_PLACE else s
        placed.label, placed.color = name, Color(COLOURS[name])
        children.append(placed)
    asm = Compound(label="kotak_obat_dispenser", children=children)
    export_step(asm, os.path.join(out, "assembly.step"))

    pairs = [("base", "middle"), ("middle", "column"), ("column", "lid"), ("column", "deck"),
             ("roller", "middle"), ("follower", "column"), ("bottom", "base")]
    for a, b in pairs:
        print(f"overlap {a}/{b}: {common_volume(built[a], built[b]):.2f} mm3")
    path = pouch_path()
    for n in ["middle", "column", "deck", "roller"]:
        print(f"pouch path / {n}: {common_volume(path, built[n]):.2f} mm3")
    keep = motor_keepout()
    for n in ["middle", "roller", "base", "column"]:
        print(f"motor / {n}: {common_volume(keep, built[n]):.2f} mm3")
