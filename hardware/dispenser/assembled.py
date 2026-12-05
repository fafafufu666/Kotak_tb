"""The whole dispenser, assembled: printed parts plus simplified bought parts, screws and pouches, as STEP.

dispenser_step.py makes the printed parts. This script puts them together with simple models of
the parts you buy (motor, O-rings, display, fingerprint sensor, sensors, ESP32, battery, buttons,
cam lock, screws), each where dispenser.py leaves room for it, plus a stack of pouches in the
shaft and one pouch on the tray. The bought parts are blocks and cylinders at about the real
size: they show the fit, not the detail.

Run:  pip install build123d manifold3d trimesh numpy  &&  python3 assembled.py
Out:  step/assembled.step  (tree: printed / electronics / hardware / pouches, each part named)

It also checks that no two parts overlap (screw shanks are drawn at the thread's core diameter,
so they don't count as overlapping the plastic they cut into).
"""
import math
import os
import sys

from build123d import Color, Compound, Location, Plane, Solid, export_step

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import dispenser_step as S  # noqa: E402
from dispenser_step import P, box, common, cyl, fuse, prism_x, slab, xcyl, ycyl  # noqa: E402

YI, XI, FRONT_Y = P.YI, P.XI, P.FRONT_Y
t = P._t


def xcone(r0, r1, x0, x1, y, z):
    return Solid.make_cone(r0, r1, x1 - x0, Plane(origin=(x0, y, z), x_dir=(0, 1, 0), z_dir=(1, 0, 0)))


def d_shaft(x0, x1, y, z, r=P.SHAFT_D / 2, flat=P.SHAFT_FLAT):
    return common(xcyl(r, x0, x1, y, z), box(x0 - 1, x1 + 1, y - r - 1, y + r + 1, z - flat / 2, z + flat / 2))


# --- Bought parts ------------------------------------------------------------------------------

def motor():
    """28BYJ-48: can, mounting flange with ears, wire housing, boss and D shaft into the roller."""
    face = P.MOTOR_FACE_X
    can = xcyl(P.MOTOR_CAN_R, face - 0.8 - P.MOTOR_CAN_L, face - 0.8, P.CAN_Y, P.CAN_Z)
    (y1, z1), (y2, z2) = P.EARS
    ny, nz = -math.sin(t) * 3.5, math.cos(t) * 3.5       # across the ear line
    flange = fuse([prism_x(face - 0.8, face, [(y1 + ny, z1 + nz), (y2 + ny, z2 + nz), (y2 - ny, z2 - nz), (y1 - ny, z1 - nz)])]
                  + [xcyl(3.5, face - 0.8, face, y, z) for y, z in P.EARS])
    flange = flange.cut(*[xcyl(2.1, face - 1, face + 1, y, z) for y, z in P.EARS])
    hy, hz = P.CAN_Y + 11 * math.sin(t), P.CAN_Z - 11 * math.cos(t)
    housing = xcyl(6.0, face - 0.8 - 15, face - 0.8, hy, hz)
    boss = xcyl(4.5, face, face + 1.5, P.ROLLER_Y, P.ROLLER_Z)
    shaft = d_shaft(face + 1.5, P.ROLLER_X0 - 1 + P.BORE_DEPTH + 0.9, P.ROLLER_Y, P.ROLLER_Z)
    return {"motor_28BYJ-48": (fuse([can, flange, housing, boss, shaft]), "silver")}


def orings():
    major, minor = P.GROOVE_R + 1.25, 1.25
    return {f"o-ring_{i}": (Solid.make_torus(major, minor, Plane(origin=(x, P.ROLLER_Y, P.ROLLER_Z), x_dir=(0, 1, 0), z_dir=(1, 0, 0))), "black")
            for i, x in enumerate((-P.ORING_X, P.ORING_X), 1)}


def uln2003():
    """Driver board standing against the left wall, in the space beside the alcove."""
    x = -XI + 4.0
    pcb = box(x, x + 1.6, -33, 2, 32, 64)
    chip = box(x + 1.6, x + 6.0, -24, -4, 42, 50)
    header = box(x + 1.6, x + 10.0, -20, -8, 56, 63)
    return {"ULN2003_board": (fuse([pcb, chip, header]), "darkgreen")}


def buzzer():
    return {"buzzer": (xcyl(6.0, -XI, -XI + 9.5, -40, 60), "black")}


def display():
    """2.8" ILI9341: glass module against the front wall, PCB behind it, held by the rails."""
    y0 = -YI + 0.05
    z0, z1 = P.DISP_Z - P.DISP_BH / 2, P.DISP_Z + P.DISP_BH / 2
    module = box(P.DISP_WIN_DX - 35, P.DISP_WIN_DX + 35, y0, y0 + 4.0, z0, z1)
    glass = box(P.DISP_WIN_DX - 29, P.DISP_WIN_DX + 29, y0, y0 + 0.6, P.DISP_Z - 22, P.DISP_Z + 22)
    pcb = box(-P.DISP_BW / 2, P.DISP_BW / 2, y0 + 4.0, y0 + 5.6, z0, z1)
    return {"display_ILI9341_module": (module.cut(glass), "black"), "display_glass": (glass, "midnightblue"),
            "display_pcb": (pcb, "red3")}


def fingerprint():
    """Round capacitive sensor: face in the panel hole, body behind the front wall."""
    face = ycyl(P.FP_D / 2 - 0.3, FRONT_Y + 0.8, -YI, 0, P.FP_Z)
    ring = ycyl(14.5, -YI, -YI + 2.0, 0, P.FP_Z)
    body = ycyl(11.5, -YI + 2.0, -YI + 12.0, 0, P.FP_Z)
    return {"fingerprint_sensor": (fuse([face, ring, body]), "gray25")}


def light_bar():
    strip = box(-39, 39, FRONT_Y + 1.0, -YI + 0.9, P.LIGHT_Z0 + 0.2, P.LIGHT_Z1 - 0.2)
    return {"led_strip_WS2812": (strip, "white")}


def esp32():
    z = P.Z_DECK + P.DECK_T
    pcb = box(-25.5, 25.5, -34, -6, z, z + 1.6)
    module = box(-25.5 + 2, -25.5 + 20, -32.75, -7.25, z + 1.6, z + 4.7)
    usb = box(23.0, 26.5, -24, -16, z + 1.6, z + 4.6)
    return {"ESP32_DevKit": (fuse([pcb, module, usb]), "midnightblue")}


def hand_sensor():
    z = P.Z_SHELF - 2.5
    pcb = box(-12.5, 12.5, P.HAND_Y - 5.35, P.HAND_Y + 5.35, z, z + 1.6)
    chip = box(-2.2, 2.2, P.HAND_Y - 1.2, P.HAND_Y + 1.2, z - 1.0, z)
    return {"hand_sensor_VL53L0X": (fuse([pcb, chip]), "purple")}


def ir_beam():
    out = {}
    for name, sx, col in (("ir_led", -1, "gray80"), ("ir_receiver", 1, "black")):
        xi = sx * P.ALC_X                       # inner face of the alcove wall
        xe = sx * (P.ALC_X + P.IN_WALL + 5.0)   # leads side
        body = xcyl(2.5, min(xi, xe), max(xi, xe), P.BEAM_Y, P.BEAM_Z)
        rim_x = sx * (P.ALC_X + P.IN_WALL)
        rim = xcyl(2.9, min(rim_x, rim_x + sx), max(rim_x, rim_x + sx), P.BEAM_Y, P.BEAM_Z)
        out[name] = (fuse([body, rim]), col)
    return out


def tray_sensor():
    z = P.Z_TRAY - P.TRAY_PLATE_T
    pcb = box(-16, 16, P.TRAY_SENSOR_Y - 7, P.TRAY_SENSOR_Y + 7, z - 1.6, z)
    head = box(-5.1, 5.1, P.TRAY_SENSOR_Y - 2.9, P.TRAY_SENSOR_Y + 2.9, z, P.Z_TRAY - 1.7)
    return {"tray_sensor_TCRT5000": (fuse([pcb, head]), "darkblue")}


def side_controls():
    w = P.W / 2
    (by, bz), (sy, sz) = P.BUTTON_YZ, P.SWITCH_YZ
    button = fuse([xcyl(P.BUTTON_D / 2 - 0.2, w - 10, w, by, bz), xcyl(8.0, w, w + 1.5, by, bz), xcyl(5.0, w + 1.5, w + 4.0, by, bz)])
    switch = fuse([xcyl(P.SWITCH_D / 2 - 0.2, w - 12, w, sy, sz), xcyl(10.0, w, w + 1.5, sy, sz), xcyl(6.5, w + 1.5, w + 5.0, sy, sz)])
    return {"complaint_button": (button, "red"), "battery_switch": (switch, "gray20")}


def power():
    """18650 in its holder standing in the space right of the shaft; USB-C charge board at the back."""
    hx0, hy0 = P.SHAFT_X + P.IN_WALL + 3.0, 24.0
    holder = box(hx0, hx0 + 21, hy0, hy0 + 18.5, 112, 189)
    holder = holder.cut(box(hx0 + 1.5, hx0 + 19.5, hy0 + 1.5, hy0 + 20, 114, 187))
    cell = cyl(9.0, 115, 186, hx0 + 10.5, hy0 + 10.6)
    ux, uz = P.USB_XZ
    charge_pcb = box(ux - 8.5, ux + 8.5, YI - 26, YI - 0.2, uz - 3.2, uz - 1.6)
    usb_c = box(ux - 4.45, ux + 4.45, YI - 7.3, YI + 0.8, uz - 1.6, uz + 1.6)
    boost = box(hx0, hx0 + 21, 48, 49.6, 120, 140)
    return {"18650_holder": (holder, "black"), "18650_cell": (cell, "seagreen"),
            "charge_board_USB-C": (fuse([charge_pcb, usb_c]), "blue"), "boost_5V": (boost, "darkred")}


def cam_lock():
    ZT, LT = P.Z_TOP, P.LID_T
    cz = ZT + LT - P.LOCK_LEN
    y = P.LOCK_Y
    body = common(cyl(P.LOCK_HOLE_D / 2 - 0.2, cz, ZT + LT, 0, y),
                  box(-12, 12, y - P.LOCK_FLAT / 2 + 0.2, y + P.LOCK_FLAT / 2 - 0.2, cz - 1, ZT + LT + 1))
    head = cyl(11.0, ZT + LT, ZT + LT + 2.0, 0, y)
    keyway = box(-1.0, 1.0, y - 4, y + 4, ZT + LT + 1.2, ZT + LT + 2.1)
    cam = box(-4, 4, y, P.LOCK_CATCH_Y - 0.3, cz, cz + 1.8)
    return {"cam_lock": (fuse([body, head, cam]).cut(keyway), "goldenrod")}


def screws():
    out = {}
    r_core = 1.2
    for i, (x, y) in enumerate(P.BOSS_XY, 1):         # bottom plate, countersunk M3 x 8
        head = cyl(2.45, 0, 0.9, x, y, r2=1.75)
        out[f"screw_bottom_{i}"] = (fuse([head, cyl(r_core, 0.9, 8.0, x, y)]), "gray50")
    i = 0
    for z in (P.Z_TRAY - 2, P.Z_SHELF - 2):            # joints, pan head M3 x 8 from the sides
        for sx in (-1, 1):
            for y in P.JOINT_SCREWS_Y:
                i += 1
                w = sx * P.W / 2
                head = xcyl(2.75, min(w, w + 2 * sx), max(w, w + 2 * sx), y, z)
                shank = xcyl(r_core, min(w, w - 8 * sx), max(w, w - 8 * sx), y, z)
                out[f"screw_joint_{i}"] = (fuse([head, shank]), "gray50")
    face = P.MOTOR_FACE_X
    for i, (y, z) in enumerate(P.EARS, 1):             # motor ears, M3 x 6 self-tapping
        out[f"screw_motor_{i}"] = (fuse([xcyl(2.75, face - 2.8, face - 0.8, y, z), xcyl(r_core, face - 0.8, face + 5.2, y, z)]), "gray50")
    x1 = P.ROLLER_X1 + 0.5 + P.IN_WALL                 # roller axle: M3 x 10 through the far bearing
    out["screw_roller_axle"] = (fuse([xcyl(2.75, x1, x1 + 2, P.ROLLER_Y, P.ROLLER_Z),
                                      xcyl(r_core, x1 - 10, x1, P.ROLLER_Y, P.ROLLER_Z)]), "gray50")
    return out


N_POUCHES = 10
POUCH_GAP = 0.1


def pouches():
    out = {}
    hw, d, tk = P.POUCH_W / 2, P.POUCH_D, P.POUCH_T - POUCH_GAP
    y1 = YI - 0.5
    z0 = P.Z_SHELF + 0.8
    for i in range(N_POUCHES):
        z = z0 + i * P.POUCH_T
        out[f"pouch_{i + 1}"] = (slab(2 * hw, d, 3, z, z + tk, 0, y1 - d / 2), "lightyellow")
    zt = P.Z_TRAY - 1.4                                 # one dose already out, on the tray
    out["pouch_on_tray"] = (slab(2 * hw, d, 3, zt, zt + tk, 0, -25), "lightyellow")
    return out


def stack_top():
    return P.Z_SHELF + 0.8 + N_POUCHES * P.POUCH_T - POUCH_GAP


# --- Assembly ----------------------------------------------------------------------------------

def named(group):
    kids = []
    for name, (shape, colour) in group.items():
        s = shape.solids()[0] if len(shape.solids()) == 1 else shape
        s.label, s.color = name, Color(colour)
        kids.append(s)
    return kids


if __name__ == "__main__":
    printed = {}
    for name, fn in S.PARTS.items():
        s = fn().solids()[0]
        if name == "follower":                       # resting on top of the stack
            s = s.moved(Location((0, 0, stack_top() + 0.05 - (P.Z_SHELF + 60))))
        if name in S.TC_PLACE:
            s = s.moved(S.TC_PLACE[name])
        printed[name] = (s, S.COLOURS[name])
    electronics = {}
    for fn in (motor, uln2003, buzzer, display, fingerprint, light_bar, esp32, hand_sensor, ir_beam,
               tray_sensor, side_controls, power):
        electronics.update(fn())
    hardware = {**orings(), **cam_lock(), **screws()}
    pouch = pouches()

    groups = {"printed": printed, "electronics": electronics, "hardware": hardware, "pouches": pouch}
    everything = {n: s for g in groups.values() for n, (s, _) in g.items()}
    for n, s in everything.items():
        if not s.is_valid:
            sys.exit(f"{n}: invalid solid")

    # Interference: every pair whose boxes touch.
    names = list(everything)
    boxes = {n: everything[n].bounding_box() for n in names}
    clashes = 0
    for i, a in enumerate(names):
        for b in names[i + 1:]:
            if not boxes[a].overlaps(boxes[b]):
                continue
            v = S.common_volume(everything[a], everything[b])
            if v > 0.01:
                clashes += 1
                print(f"OVERLAP {a} / {b}: {v:.2f} mm3")
    print(f"{len(names)} parts, {clashes} overlapping pairs")

    asm = Compound(label="kotak_obat_dispenser_assembled",
                   children=[Compound(label=g, children=named(items)) for g, items in groups.items()])
    out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "step", "assembled.step")
    export_step(asm, out)
    bb = asm.bounding_box()
    print(f"wrote {out}: {bb.size.X:.0f} x {bb.size.Y:.0f} x {bb.size.Z:.0f} mm")
    for g, items in groups.items():
        print(f"  {g:12s} {len(items):3d} parts")
