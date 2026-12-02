"""Upright pouch dispenser ("cukup ulurkan tangan"): printable parts as STL.

The shape follows the concept image (device.jpeg). Each dose is one flat pouch (blister in a sachet). The
pouches lie in a stack in a shaft at the back of the box, loaded from the top under a lid with a
cam lock. Under the stack a rubber-ringed roller (28BYJ-48 stepper) drags the bottom pouch forward
under a gate that lets only one pouch through. The pouch tips off the shelf into the open alcove at
the front, where the patient holds out a hand. Front: light bar, display, fingerprint reader.
Alcove: hand sensor in the ceiling, IR beam that counts the falling pouch, sensor under the tray.
Right side: complaint button and battery switch. Back: USB-C.

Run:  pip install manifold3d trimesh numpy  &&  python3 dispenser.py
Out:  stl/*.stl (one per part, in print orientation) and stl/assembly.stl

All sizes in mm. Origin: centre of the footprint on the table; front is -y, up is +z.
"""
import math
import os
import sys

import numpy as np
from manifold3d import CrossSection, JoinType, Manifold

SEG = 96  # circle segments

# --- Parameters -------------------------------------------------------------------------------
# Dose pouch (lies flat in the shaft). Measure yours: the shaft and gate are sized from these.
POUCH_W, POUCH_D, POUCH_T = 60.0, 50.0, 6.0   # across (x), front-to-back (y), thickest point

W, D = 130.0, 130.0                  # footprint
CORNER_R = 14.0                      # vertical edges
WALL = 2.8                           # outer walls
IN_WALL = 2.4                        # inner walls
CLR = 0.3                            # fit clearance between printed parts
JOINT_H = 4.0                        # height of the skirt joints between the stacked parts

BOTTOM_T = 2.0                       # bottom plate
Z_TRAY = 30.0                        # alcove floor (top of the base part)
TRAY_PLATE_T = 4.0
Z_SHELF = 96.0                       # top of the shelf plate (= alcove ceiling + PLATE_T)
PLATE_T = 6.0
Z_DECK = 110.0                       # floor of the electronics compartment behind the front face
DECK_T = 2.0
Z_TOP = 208.0                        # top of the walls; the lid sits on it
LID_T = 4.0

# Alcove (where the pouch drops). Open at the front.
ALC_X = 34.0                         # inner half-width
ALC_BACK_Y = 6.0                     # inner back face; the drop hole ends here
DROP_Y0 = -46.0                      # front edge of the drop hole in the shelf
ALC_TOP_R = 6.0                      # rounded top corners of the opening

# Stack shaft (behind the front compartment, up to the back wall).
SHAFT_X = POUCH_W / 2 + 2.0          # inner half-width
SHAFT_Y0 = 8.0                       # inner front face
GATE_H = POUCH_T + 1.5               # gap under the shaft's front wall: one pouch, not two

# Feed roller: core with two O-rings (16 mm ID x 2.5 mm, or rubber bands) standing 0.75 above the shelf.
ROLLER_Y = 25.0
ROLLER_R = 10.0
ROLLER_Z = Z_SHELF - ROLLER_R
ORING_X = 16.0                       # O-ring grooves at +-this
GROOVE_R, GROOVE_W = 8.25, 2.7
ROLLER_X0, ROLLER_X1 = -33.5, 30.6

# 28BYJ-48: can D28 x 19, shaft 8 mm off the can centre, ears 35 mm apart, shaft (D5, flats 3.0)
# + boss stick out ~9.5 mm from the mounting face. The can hangs 15 deg back from straight down.
MOTOR_FACE_X = -ALC_X - IN_WALL      # mounting face against the alcove's left wall, which runs back as the bracket
MOTOR_TILT = 15.0
MOTOR_CAN_R, MOTOR_CAN_L = 14.0, 19.0
MOTOR_SHAFT_OFF = 8.0
MOTOR_EAR_HALF = 17.5
SHAFT_D, SHAFT_FLAT = 5.0, 3.0
BORE_CLEAR = 0.15
BORE_DEPTH = 6.0

# Front face
DISP_BW, DISP_BH = 86.0, 50.0        # 2.8" ILI9341 SPI board; it slides down into rails from the top
DISP_T = 6.0                         # room between the front wall and the rail lips (glass + PCB)
DISP_Z = 170.0                       # centre height of the board
DISP_WIN_W, DISP_WIN_H = 60.0, 46.0  # window in the front wall
DISP_WIN_DX = 0.0                    # glass offset on the board, if yours is off-centre
FP_D = 25.0                          # round capacitive fingerprint sensor (R503 class): panel hole
FP_Z = 128.0
LIGHT_Z0, LIGHT_Z1 = 199.0, 204.0    # light bar: pocket behind a 0.8 mm skin for a 10 mm LED strip
LIGHT_X = 40.0

# Sensors in the alcove
HAND_Y = -55.0                       # VL53L0X (GY-530 board 25 x 11) looks down through the ceiling
BEAM_Y, BEAM_Z = -20.0, 84.0         # 5 mm IR LED / receiver across the alcove: counts the falling pouch
TRAY_SENSOR_Y = -25.0                # TCRT5000 under a slot in the tray floor

# Right side and back
BUTTON_D, BUTTON_YZ = 12.2, (-40.0, 72.0)     # red complaint button (12 mm momentary)
SWITCH_D, SWITCH_YZ = 16.2, (-40.0, 48.0)     # battery switch (16 mm latching)
USB_XZ = (47.0, 196.0)                        # USB-C charge board, back wall
LED_XZ = (56.0, 196.0)

# Lid lock: 19 mm cam lock, cam 20 mm below the lid top, cam reaches 16 mm from its axis.
LOCK_HOLE_D, LOCK_FLAT = 19.2, 17.6
LOCK_LEN, LOCK_REACH = 20.0, 16.0
LOCK_CATCH_Y = 4.0                   # how far back the slot in the catch goes
LOCK_Y = LOCK_CATCH_Y - LOCK_REACH

# Travel case (7 days, pouches stand on edge)
TC_SLOT_T, TC_DIV, TC_WALL = 8.0, 1.6, 2.0
TC_DEPTH = 45.0

# --- Helpers ----------------------------------------------------------------------------------

def box(x0, x1, y0, y1, z0, z1):
    return Manifold.cube([x1 - x0, y1 - y0, z1 - z0]).translate([x0, y0, z0])


def cyl(r, z0, z1, x=0.0, y=0.0, r2=None, seg=SEG):
    return Manifold.cylinder(z1 - z0, r, r if r2 is None else r2, seg).translate([x, y, z0])


def xcyl(r, x0, x1, y, z, seg=SEG):
    """Cylinder along x."""
    return Manifold.cylinder(x1 - x0, r, r, seg).rotate([0, 90, 0]).translate([x0, y, z])


def ycyl(r, y0, y1, x, z, seg=SEG):
    """Cylinder along y."""
    return Manifold.cylinder(y1 - y0, r, r, seg).rotate([-90, 0, 0]).translate([x, y0, z])


def hull(pts):
    return Manifold.hull_points(np.asarray(pts, dtype=float))


def rrect(w, d, r, cx=0.0, cy=0.0):
    r = max(r, 0.01)
    return CrossSection.square([w - 2 * r, d - 2 * r], center=True).offset(r, JoinType.Round, 2, SEG).translate([cx, cy])


def slab(cs, z0, z1):
    return Manifold.extrude(cs, z1 - z0).translate([0, 0, z0])


def union(parts):
    parts = [p for p in parts if p is not None]
    out = parts[0]
    for p in parts[1:]:
        out = out + p
    return out


def shell_cs(inset):
    """Outer footprint moved inward by `inset`."""
    return rrect(W - 2 * inset, D - 2 * inset, CORNER_R - inset)


def wedge_x(x0, x1, y_wall, depth, z_top):
    """45-degree shelf along x on a wall at y_wall, sticking out `depth` toward -y if depth < 0.
    Flat on top, sloped underneath, so it prints without support."""
    y1 = y_wall + depth
    return hull([(x, y, z) for x in (x0, x1) for (y, z) in
                 [(y_wall, z_top), (y1, z_top), (y_wall, z_top - abs(depth))]])


def wedge_y(y0, y1, x_wall, depth, z_top):
    x1 = x_wall + depth
    return hull([(x, y, z) for y in (y0, y1) for (x, z) in
                 [(x_wall, z_top), (x1, z_top), (x_wall, z_top - abs(depth))]])


def side_hole(r, depth, y, z, sx):
    """Hole along x from the left (sx=-1) or right (sx=1) outer face, `depth` deep (+1 outside)."""
    x_out = sx * W / 2
    return xcyl(r, min(x_out, x_out - sx * depth) - (1 if sx < 0 else 0), max(x_out, x_out - sx * depth) + (1 if sx > 0 else 0), y, z, 24)


XI, YI = W / 2 - WALL, D / 2 - WALL   # inner faces of the outer walls
OUTER = shell_cs(0)
INNER = shell_cs(WALL)
SKIRT_IN = shell_cs(WALL / 2 - CLR / 2)   # skirt: outer half of the wall, hangs over the part below
INSET = shell_cs(WALL / 2 + CLR / 2)      # the part below steps in to this under a skirt
FRONT_Y, BACK_Y = -D / 2, D / 2

# Motor geometry (y, z in the bracket plane)
_t = math.radians(MOTOR_TILT)
CAN_Y = ROLLER_Y + MOTOR_SHAFT_OFF * math.sin(_t)
CAN_Z = ROLLER_Z - MOTOR_SHAFT_OFF * math.cos(_t)
EARS = [(CAN_Y + s * MOTOR_EAR_HALF * math.cos(_t), CAN_Z + s * MOTOR_EAR_HALF * math.sin(_t)) for s in (-1, 1)]

JOINT_SCREWS_Y = (-40.0, 40.0)        # M3 screws through the skirts, left and right walls

# --- Base: tray floor, tray sensor, bottom plate screws ----------------------------------------

def base():
    z_plate = Z_TRAY - TRAY_PLATE_T
    walls = slab(OUTER - INNER, BOTTOM_T, Z_TRAY - JOINT_H)
    top = slab(INSET, z_plate, Z_TRAY)
    bosses = union([cyl(4.0, BOTTOM_T, z_plate, x, y) for x, y in BOSS_XY])
    body = walls + top + bosses
    cuts = [
        # shallow dish so the pouch stays on the tray
        slab(rrect(2 * ALC_X - 4, ALC_BACK_Y - FRONT_Y - 10, 6, 0, (ALC_BACK_Y + FRONT_Y + 6) / 2), Z_TRAY - 1.5, Z_TRAY + 1),
        # TCRT5000 head pokes up into this slot from below
        box(-5.3, 5.3, TRAY_SENSOR_Y - 3.1, TRAY_SENSOR_Y + 3.1, z_plate - 1, Z_TRAY + 1),
    ]
    cuts += [cyl(1.25, BOTTOM_T - 1, BOTTOM_T + 12, x, y) for x, y in BOSS_XY]
    cuts += [cyl(6.0, z_plate - 1, Z_TRAY + 1, x, y) for x, y in WIRE_HOLES_BASE]
    cuts += [side_hole(1.25, 10, y, Z_TRAY - 2, sx) for sx in (-1, 1) for y in JOINT_SCREWS_Y]
    return body - union(cuts)


BOSS_XY = [(sx * (W / 2 - 7.5), sy * (D / 2 - 7.5)) for sx in (-1, 1) for sy in (-1, 1)]
WIRE_HOLES_BASE = [(-50.0, -30.0), (50.0, -30.0)]
WIRE_HOLES_SHELF = [(-50.0, -30.0), (50.0, -30.0), (-50.0, 55.0), (50.0, 55.0)]

# --- Middle: alcove, shelf with drop hole, feed roller and motor mount -------------------------

def middle():
    z0, zc = Z_TRAY, Z_SHELF - PLATE_T
    walls = slab(OUTER - INNER, z0, Z_SHELF - JOINT_H)
    skirt = slab(OUTER - SKIRT_IN, z0 - JOINT_H, z0)
    plate = slab(INNER, zc, Z_SHELF) + slab(INSET, Z_SHELF - JOINT_H, Z_SHELF)
    alc_l = box(-ALC_X - IN_WALL, -ALC_X, FRONT_Y + 1, 50.0, z0, zc)          # left wall, runs back as the motor bracket
    alc_r = box(ALC_X, ALC_X + IN_WALL, FRONT_Y + 1, ALC_BACK_Y + IN_WALL, z0, zc)
    alc_b = box(-ALC_X - IN_WALL, ALC_X + IN_WALL, ALC_BACK_Y, ALC_BACK_Y + IN_WALL, z0, zc)
    # bosses for the two motor ears (self-tapping M3 from the motor side)
    ear_bosses = union([xcyl(3.5, -ALC_X, -ALC_X + 4.0, y, z) for y, z in EARS])
    # far bearing for the roller: an M3 x 10 screw is the axle
    far = box(ROLLER_X1 + 0.5, ROLLER_X1 + 0.5 + IN_WALL, ROLLER_Y - 7, ROLLER_Y + 7, ROLLER_Z - 7, zc)
    body = walls + skirt + plate + alc_l + alc_r + alc_b + ear_bosses + far

    # alcove opening in the front wall, rounded at the top (cuts the skirt too, so the tray is flush)
    open_cs = rrect(2 * ALC_X, 2 * (zc - (z0 - JOINT_H - 1)), ALC_TOP_R, 0, z0 - JOINT_H - 1)
    opening = Manifold.extrude(open_cs, WALL + 2).rotate([90, 0, 0]).translate([0, FRONT_Y + WALL + 1, 0])
    opening = opening ^ box(-ALC_X, ALC_X, FRONT_Y - 1, FRONT_Y + WALL + 1, z0 - JOINT_H - 1, zc)
    cuts = [
        opening,
        box(-SHAFT_X, SHAFT_X, DROP_Y0, ALC_BACK_Y, zc - 1, Z_SHELF + 1),                        # drop hole
        box(ROLLER_X0 - 0.4, ROLLER_X1 + 0.3, ROLLER_Y - 11.5, ROLLER_Y + 11.5, zc - 1, Z_SHELF + 1),  # roller slot
        motor_keepout(),
        xcyl(5.0, MOTOR_FACE_X - 1, -ALC_X + 1, ROLLER_Y, ROLLER_Z),                              # shaft + boss
        xcyl(1.3, ROLLER_X1, ROLLER_X1 + 4, ROLLER_Y, ROLLER_Z, 24),                              # axle screw pilot
        # hand sensor: window through the ceiling, board pocket on top
        box(-5, 5, HAND_Y - 3, HAND_Y + 3, zc - 1, Z_SHELF + 1),
        box(-13, 13, HAND_Y - 6, HAND_Y + 6, Z_SHELF - 2.5, Z_SHELF + 1),
        # IR beam across the alcove
        xcyl(2.6, -ALC_X - IN_WALL - 1, -ALC_X + 1, BEAM_Y, BEAM_Z, 32),
        xcyl(2.6, ALC_X - 1, ALC_X + IN_WALL + 1, BEAM_Y, BEAM_Z, 32),
        # right side: complaint button, battery switch
        xcyl(BUTTON_D / 2, XI - 1, W / 2 + 1, *BUTTON_YZ, 48),
        xcyl(SWITCH_D / 2, XI - 1, W / 2 + 1, *SWITCH_YZ, 48),
    ]
    cuts += [xcyl(1.25, MOTOR_FACE_X - 1, -ALC_X + 4.1, y, z, 24) for y, z in EARS]   # M3 self-tapping pilots
    cuts += [cyl(6.0, zc - 1, Z_SHELF + 1, x, y) for x, y in WIRE_HOLES_SHELF]
    # buzzer grille, left side
    for dy in (-6, 0, 6):
        for dz in (-6, 0, 6):
            if dy * dy + dz * dz <= 40:
                cuts.append(xcyl(1.0, -W / 2 - 1, -XI + 1, -40 + dy, 60 + dz, 16))
    # screw holes in the skirt (to the base) and pilots in the shelf edge (for the column's skirt)
    for sx in (-1, 1):
        for y in JOINT_SCREWS_Y:
            cuts.append(side_hole(1.7, WALL, y, Z_TRAY - 2, sx))      # through the skirt into the base
            cuts.append(side_hole(1.25, 10, y, Z_SHELF - 2, sx))      # pilot for the column's skirt
    return body - union(cuts)


def motor_keepout():
    """Space for the 28BYJ-48 can, ears and wire housing (cut from the shelf and everything else)."""
    x0, x1 = MOTOR_FACE_X - MOTOR_CAN_L - 1.0, MOTOR_FACE_X - 0.01
    can = xcyl(MOTOR_CAN_R + 0.6, x0, x1, CAN_Y, CAN_Z)
    ears = union([xcyl(3.8, MOTOR_FACE_X - 2.0, x1, y, z) for y, z in EARS])
    web = hull([(x, y, z) for x in (MOTOR_FACE_X - 2.0, x1) for y, z in EARS + [(CAN_Y, CAN_Z)]])
    # wire housing on the side away from the shaft
    wy, wz = CAN_Y + 4 * math.sin(_t), CAN_Z - 4 * math.cos(_t)
    wires = xcyl(MOTOR_CAN_R + 0.6, x0, x1, wy, wz)
    return can + ears + web + wires

# --- Column: front compartment, display, fingerprint, stack shaft, lock catch -------------------

def column():
    z0 = Z_SHELF
    walls = slab(OUTER - INNER, z0, Z_TOP)
    skirt = slab(OUTER - SKIRT_IN, z0 - JOINT_H, z0)
    sx0, sx1 = SHAFT_X, SHAFT_X + IN_WALL
    shaft = union([
        box(-sx1, -sx0, SHAFT_Y0 - IN_WALL, YI + 0.5, z0, Z_TOP - 0.5),
        box(sx0, sx1, SHAFT_Y0 - IN_WALL, YI + 0.5, z0, Z_TOP - 0.5),
        box(-sx1, sx1, SHAFT_Y0 - IN_WALL, SHAFT_Y0, z0 + GATE_H, Z_TOP - 0.5),   # front wall = the gate
    ])
    fy = SHAFT_Y0 - IN_WALL                     # back face of the front compartment
    ledge_top = Z_DECK
    ledges = union([
        wedge_x(-XI + 1, XI - 1, -YI, 3.0, ledge_top),
        wedge_x(-sx1, sx1, fy, -3.0, ledge_top),
        wedge_y(-YI + 6, fy, -XI, 3.0, ledge_top),
        wedge_y(-YI + 6, fy, XI, -3.0, ledge_top),
    ])
    # display rails: L-shaped, the board slides down from the top until it sits on two stops
    rails = []
    r_in = DISP_BW / 2 + 0.4
    z_stop = DISP_Z - DISP_BH / 2
    for s in (-1, 1):
        post = box(min(s * r_in, s * (r_in + 2.0)), max(s * r_in, s * (r_in + 2.0)), -YI - 0.5, -YI + DISP_T + 1.6, z_stop, Z_TOP - 5)
        lip = box(min(s * (r_in - 3.0), s * (r_in + 2.0)), max(s * (r_in - 3.0), s * (r_in + 2.0)), -YI + DISP_T, -YI + DISP_T + 1.6, z_stop, Z_TOP - 5)
        stop = wedge_x(min(s * (r_in - 8), s * (r_in + 2.0)), max(s * (r_in - 8), s * (r_in + 2.0)), -YI, DISP_T + 1.6, z_stop)
        rails += [post, lip, stop]
    # cam lock catch on the front of the shaft wall: block with a slot the cam turns into
    cz = Z_TOP + LID_T - LOCK_LEN               # cam bottom
    catch = box(-14, 14, LOCK_CATCH_Y - 6.4, fy + 0.5, cz - 6, cz + 6) + wedge_x(-14, 14, fy, -(fy - (LOCK_CATCH_Y - 6.4)), cz - 6)
    catch_slot = box(-15, 15, LOCK_CATCH_Y - 7, LOCK_CATCH_Y, cz - 0.5, cz + 2.5)
    body = walls + skirt + shaft + ledges + union(rails) + (catch - catch_slot)

    # front face: display window + bezel recess, fingerprint hole + recess, light bar pocket
    def front_cut(cs_xz, y0, y1):
        return Manifold.extrude(cs_xz, y1 - y0).rotate([90, 0, 0]).translate([0, y1, 0])
    cuts = [
        front_cut(rrect(DISP_WIN_W, DISP_WIN_H, 2, DISP_WIN_DX, DISP_Z), FRONT_Y - 1, -YI + 1),
        front_cut(rrect(DISP_WIN_W + 14, DISP_WIN_H + 12, 6, DISP_WIN_DX, DISP_Z), FRONT_Y - 1, FRONT_Y + 0.8),
        ycyl(FP_D / 2, FRONT_Y - 1, -YI + 1, 0, FP_Z),
        front_cut(rrect(FP_D + 10, FP_D + 10, 8, 0, FP_Z), FRONT_Y - 1, FRONT_Y + 0.8),
        box(-LIGHT_X, LIGHT_X, FRONT_Y + 0.8, -YI + 1, LIGHT_Z0, LIGHT_Z1),
        # back: USB-C, charge LED
        front_cut(rrect(9.6, 4.0, 1.6, *USB_XZ), YI - 1, BACK_Y + 1),
        ycyl(1.6, YI - 1, BACK_Y + 1, LED_XZ[0], LED_XZ[1], 24),
    ]
    cuts += [side_hole(1.7, WALL, y, Z_SHELF - 2, sx) for sx in (-1, 1) for y in JOINT_SCREWS_Y]
    return body - union(cuts)

# --- Small parts ------------------------------------------------------------------------------

def deck():
    back = SHAFT_Y0 - IN_WALL - CLR
    cs = shell_cs(WALL + CLR) ^ CrossSection.square([W, back + D / 2]).translate([-W / 2, -D / 2])
    plate = slab(cs, Z_DECK, Z_DECK + DECK_T)
    holes = union([cyl(6.0, Z_DECK - 1, Z_DECK + DECK_T + 1, x, y) for x, y in [(-50, -30), (50, -30), (0, -10)]])
    return plate - holes


def lid():
    plate = slab(OUTER, Z_TOP, Z_TOP + LID_T - 1.2)
    plate += Manifold.extrude(OUTER, 1.2, scale_top=((W - 2.4) / W, (D - 2.4) / D)).translate([0, 0, Z_TOP + LID_T - 1.2])
    lip = slab(shell_cs(WALL + CLR) - shell_cs(WALL + CLR + 1.6), Z_TOP - 4, Z_TOP)
    # notches where the shaft's side walls meet the back wall
    lip -= union([box(sx * SHAFT_X - (CLR if sx > 0 else IN_WALL + CLR), sx * SHAFT_X + (IN_WALL + CLR if sx > 0 else CLR),
                      YI - 5, YI + 1, Z_TOP - 5, Z_TOP + 0.01) for sx in (-1, 1)])
    lock = cyl(LOCK_HOLE_D / 2, Z_TOP - 1, Z_TOP + LID_T + 1, 0, LOCK_Y) ^ box(-LOCK_HOLE_D, LOCK_HOLE_D, LOCK_Y - LOCK_FLAT / 2, LOCK_Y + LOCK_FLAT / 2, Z_TOP - 1, Z_TOP + LID_T + 1)
    return plate + lip - lock


def roller():
    body = xcyl(ROLLER_R, ROLLER_X0, ROLLER_X1, ROLLER_Y, ROLLER_Z)
    grooves = union([xcyl(ROLLER_R + 1, x - GROOVE_W / 2, x + GROOVE_W / 2, ROLLER_Y, ROLLER_Z)
                     - xcyl(GROOVE_R, x - GROOVE_W, x + GROOVE_W, ROLLER_Y, ROLLER_Z) for x in (-ORING_X, ORING_X)])
    r = SHAFT_D / 2 + BORE_CLEAR
    d_cs = CrossSection.circle(r, SEG) ^ CrossSection.square([2 * r + 1, SHAFT_FLAT + 2 * BORE_CLEAR], center=True)
    bore = Manifold.extrude(d_cs, BORE_DEPTH + 1).rotate([0, 90, 0]).translate([ROLLER_X0 - 1, ROLLER_Y, ROLLER_Z])
    axle = xcyl(1.75, ROLLER_X1 - 8, ROLLER_X1 + 1, ROLLER_Y, ROLLER_Z, 32)
    return body - grooves - bore - axle


def follower():
    """Weight that rides on top of the stack; put washers or coins in the pocket."""
    z0 = Z_SHELF + 60
    blk = slab(rrect(2 * SHAFT_X - 2, (YI - SHAFT_Y0) - 2, 3, 0, (YI + SHAFT_Y0) / 2), z0, z0 + 12)
    pocket = slab(rrect(2 * SHAFT_X - 8, (YI - SHAFT_Y0) - 8, 2, 0, (YI + SHAFT_Y0) / 2), z0 + 2, z0 + 13)
    grip = box(-SHAFT_X + 1, SHAFT_X - 1, (YI + SHAFT_Y0) / 2 - 2, (YI + SHAFT_Y0) / 2 + 2, z0, z0 + 12)
    return blk - pocket + grip


def bottom():
    plate = slab(OUTER, 0, BOTTOM_T)
    holes = union([cyl(1.7, -1, BOTTOM_T + 1, x, y) for x, y in BOSS_XY])
    heads = union([cyl(3.2, -1, 1.0, x, y, r2=1.7) for x, y in BOSS_XY])
    return plate - holes - heads


def travel_case():
    n = 7
    in_x = n * TC_SLOT_T + (n - 1) * TC_DIV
    in_y = POUCH_W + 2.0
    ox, oy, oz = in_x + 2 * TC_WALL, in_y + 2 * TC_WALL, TC_DEPTH + 2.0
    outer = slab(rrect(ox, oy, 3), 0, oz)
    inner = slab(rrect(in_x, in_y, 1), 2.0, oz + 1)
    divs = union([box(-in_x / 2 + (i + 1) * TC_SLOT_T + i * TC_DIV, -in_x / 2 + (i + 1) * (TC_SLOT_T + TC_DIV), -in_y / 2, in_y / 2, 1.0, oz - 3)
                  for i in range(n - 1)])
    # day marks on the front: 1 dot = Monday ... 7 dots = Sunday
    dots = []
    for i in range(n):
        x = -in_x / 2 + i * (TC_SLOT_T + TC_DIV) + TC_SLOT_T / 2
        for k in range(i + 1):
            dots.append(ycyl(0.8, -oy / 2 - 1, -oy / 2 + 0.6, x, oz - 5 - k * 3.0, 16))
    return outer - inner + divs - union(dots)


def travel_lid():
    n = 7
    ox = n * TC_SLOT_T + (n - 1) * TC_DIV + 2 * TC_WALL
    oy = POUCH_W + 2.0 + 2 * TC_WALL
    lx, ly = ox + 2 * (CLR + 1.6), oy + 2 * (CLR + 1.6)
    h = 14.0
    outer = slab(rrect(lx, ly, 3 + 1.9), 0, h)
    inner = slab(rrect(ox + 2 * CLR, oy + 2 * CLR, 3 + CLR), 2.0, h + 1)
    return outer - inner

# --- Export -----------------------------------------------------------------------------------

def to_trimesh(m):
    import trimesh
    mesh = m.to_mesh()
    return trimesh.Trimesh(vertices=np.asarray(mesh.vert_properties)[:, :3], faces=np.asarray(mesh.tri_verts))


PRINT_FLIP = {"base", "middle", "lid", "travel_lid"}   # printed upside down


def flat_for_print(name, m):
    if name in PRINT_FLIP:
        m = m.rotate([180, 0, 0])
    elif name == "roller":                   # standing on its motor end
        m = m.rotate([0, 90, 0])
    lo = m.bounding_box()[:3]
    return m.translate([-lo[0], -lo[1], -lo[2]])


PARTS = {"base": base, "middle": middle, "column": column, "deck": deck, "lid": lid,
         "roller": roller, "follower": follower, "bottom": bottom,
         "travel_case": travel_case, "travel_lid": travel_lid}
IN_ASSEMBLY = ["bottom", "base", "middle", "column", "deck", "lid", "roller", "follower"]


def pouch_path():
    """Where the pouch goes: out from under the stack, over the drop hole, down to the tray."""
    hw = POUCH_W / 2
    slide = box(-hw, hw, SHAFT_Y0 - POUCH_D + 0.5, YI - 0.5, Z_SHELF + 0.8, Z_SHELF + POUCH_T + 0.75)
    fall = box(-hw, hw, DROP_Y0 + 1, ALC_BACK_Y - 1, Z_TRAY + 0.5, Z_SHELF + 0.5)
    return slide + fall


if __name__ == "__main__":
    out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "stl")
    os.makedirs(out, exist_ok=True)
    built = {}
    for name, fn in PARTS.items():
        m = fn()
        if m.status().name != "NoError" or m.is_empty():
            sys.exit(f"{name}: {m.status()}")
        built[name] = m
        to_trimesh(flat_for_print(name, m)).export(os.path.join(out, f"{name}.stl"))
        lo, hi = np.array(m.bounding_box()[:3]), np.array(m.bounding_box()[3:])
        print(f"{name:12s} {hi[0]-lo[0]:6.1f} x {hi[1]-lo[1]:6.1f} x {hi[2]-lo[2]:6.1f} mm  volume {m.volume()/1000:6.1f} cm3")
    to_trimesh(union([built[n] for n in IN_ASSEMBLY])).export(os.path.join(out, "assembly.stl"))
    # Parts that must not overlap, and the pouch's way out must be clear.
    pairs = [("base", "middle"), ("middle", "column"), ("column", "lid"), ("column", "deck"),
             ("roller", "middle"), ("follower", "column"), ("bottom", "base")]
    for a, b in pairs:
        print(f"overlap {a}/{b}: {(built[a] ^ built[b]).volume():.2f} mm3")
    path = pouch_path()
    for n in ["middle", "column", "deck", "roller"]:
        print(f"pouch path / {n}: {(path ^ built[n]).volume():.2f} mm3")
    keep = motor_keepout()
    for n in ["middle", "roller", "base", "column"]:
        print(f"motor / {n}: {(keep ^ built[n]).volume():.2f} mm3")
