"""Side-view animation of one dose being dispensed, drawn on the real x=0 section of the model.

Run:  pip install manifold3d numpy matplotlib pillow  &&  python3 animate.py
Out:  dispense.gif
"""
import math
import os

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import numpy as np
from matplotlib.animation import FuncAnimation, PillowWriter
from matplotlib.patches import Circle, PathPatch, Polygon, Rectangle
from matplotlib.path import Path

import dispenser as d

FPS, SECONDS = 15, 11.0
T_PCH = 5.0                     # pouch thickness as drawn
STACK_N = 8
PITCH = d.POUCH_T + 0.2
Z0 = d.Z_SHELF + 0.8            # bottom of the lowest pouch
Y_BACK0 = d.SHAFT_Y0 + 1 + d.POUCH_D   # back edge of a pouch in the stack
PIVOT = (d.ALC_BACK_Y, d.Z_SHELF)      # edge of the drop hole the pouch tips over
TRAY_Z = d.Z_TRAY - 1.5 + 0.3          # dish floor
LAND_YC = -20.0

# --- static section -------------------------------------------------------------------------

def section(m):
    """(y, z) polygons of the part where x = 0."""
    return [np.c_[q[:, 1], q[:, 0]] for q in map(np.asarray, m.rotate([0, 90, 0]).slice(0.0).to_polygons())]


def path_patch(polys, **kw):
    verts, codes = [], []
    for q in polys:
        q = [tuple(p) for p in q]
        verts += q + [q[0]]
        codes += [Path.MOVETO] + [Path.LINETO] * (len(q) - 1) + [Path.CLOSEPOLY]
    return PathPatch(Path(verts, codes), **kw)


COLORS = {"bottom": "#8a8f96", "base": "#dfe4ea", "middle": "#dfe4ea", "column": "#eef1f4",
          "deck": "#9fb3c8", "lid": "#cfd6dd"}

# --- motion helpers -------------------------------------------------------------------------

def ease(t):
    t = min(max(t, 0.0), 1.0)
    return t * t * (3 - 2 * t)


def phase(t, t0, t1):
    return min(max((t - t0) / (t1 - t0), 0.0), 1.0)


def rect(cy, cz, w, h, ang):
    c, s = math.cos(ang), math.sin(ang)
    pts = [(-w / 2, -h / 2), (w / 2, -h / 2), (w / 2, h / 2), (-w / 2, h / 2)]
    return [(cy + x * c - z * s, cz + x * s + z * c) for x, z in pts]


SLIDE = (3.2, 5.2)   # roller drags the pouch out
TIP = (5.2, 5.8)     # tips over the edge
FALL = (5.8, 6.3)    # falls to the tray
SETTLE = (5.4, 6.4)  # stack drops one place
GRAB = (7.4, 8.2)    # hand moves to the pouch
LEAVE = (8.4, 9.6)   # hand leaves with it

SLIDE_DIST = Y_BACK0 - 21.0     # back edge ends at y=21: centre well past the edge, so it tips
TIP_ANGLE = math.radians(55)


def moving_pouch(t):
    """Corners of the dispensed pouch, and whether it is in free fall."""
    w = d.POUCH_D
    s = ease(phase(t, *SLIDE)) * SLIDE_DIST
    cy0, cz0 = Y_BACK0 - w / 2 - s, Z0 + T_PCH / 2
    if t < TIP[0]:
        return rect(cy0, cz0, w, T_PCH, 0.0)
    # tip: rotate about the edge, sliding forward a little more
    a = ease(phase(t, *TIP)) * TIP_ANGLE
    slip = ease(phase(t, *TIP)) * 8.0
    px, pz = PIVOT
    vx, vz = cy0 - slip - px, cz0 - pz
    c, s_ = math.cos(a), math.sin(a)
    cy1, cz1 = px + vx * c - vz * s_, pz + vx * s_ + vz * c
    if t < FALL[0]:
        return rect(cy1, cz1, w, T_PCH, a)
    # fall: gravity in z, straighten out on the way down
    f = phase(t, *FALL)
    cy2 = cy1 + (LAND_YC - cy1) * ease(f)
    cz2 = cz1 + (TRAY_Z + T_PCH / 2 - cz1) * f * f
    a2 = TIP_ANGLE * (1 - ease(f)) if a else 0.0
    if t < GRAB[1] + 0.2:
        return rect(cy2, cz2, w, T_PCH, a2)
    # carried away on the palm
    hy, hz = hand_pos(t)
    return rect(hy - 20, hz + 6 + T_PCH / 2, w, T_PCH, 0.0)


def hand_pos(t):
    """Fingertip (y, z) of the hand; None when it is out of view."""
    if t < 2.0:
        return None
    rest = (-48.0, 48.0)
    reach = (-8.0, TRAY_Z + 1.0)
    if t < 2.9:
        f = ease(phase(t, 2.0, 2.9))
        return (-140 + (rest[0] + 140) * f, rest[1])
    if t < GRAB[0]:
        return rest
    if t < GRAB[1]:
        f = ease(phase(t, *GRAB))
        return (rest[0] + (reach[0] - rest[0]) * f, rest[1] + (reach[1] - rest[1]) * f)
    if t < LEAVE[0]:
        f = ease(phase(t, GRAB[1], LEAVE[0]))
        return (reach[0], reach[1] + 10 * f)
    f = ease(phase(t, *LEAVE))
    return (reach[0] - 150 * f, reach[1] + 10)


def hand_shape(tip):
    """Open hand, palm up, seen from the side: forearm, palm, fingers."""
    y, z = tip
    pts = [(y - 160, z - 4), (y - 70, z - 6), (y - 40, z - 7), (y - 8, z - 5), (y, z - 2), (y + 1, z + 1),
           (y - 6, z + 3), (y - 36, z + 4), (y - 44, z + 10), (y - 52, z + 9), (y - 58, z + 6),
           (y - 70, z + 9), (y - 160, z + 9)]
    return pts

# --- figure ---------------------------------------------------------------------------------

def main():
    parts = {n: d.PARTS[n]() for n in ["bottom", "base", "middle", "column", "deck", "lid"]}
    fig, ax = plt.subplots(figsize=(7.2, 7.6))
    fig.subplots_adjust(0.02, 0.02, 0.98, 0.9)

    def frame(i):
        t = i / FPS
        ax.clear()
        ax.set_xlim(-140, 78)
        ax.set_ylim(-4, 224)
        ax.set_aspect("equal")
        ax.axis("off")
        for n, m in parts.items():
            ax.add_patch(path_patch(section(m), fc=COLORS[n], ec="#4a525a", lw=0.6))

        # roller, turning while it feeds
        rot = ease(phase(t, *SLIDE)) * SLIDE_DIST / (d.ROLLER_R + 0.75)
        ax.add_patch(Circle((d.ROLLER_Y, d.ROLLER_Z), d.ROLLER_R + 0.75, fc="#f2a541", ec="#7a4c0c", lw=0.8))
        for k in range(3):
            a = rot + k * 2 * math.pi / 3
            ax.plot([d.ROLLER_Y, d.ROLLER_Y + 9 * math.cos(a)], [d.ROLLER_Z, d.ROLLER_Z + 9 * math.sin(a)], color="#7a4c0c", lw=1.2)

        # stack: one place lower once the bottom pouch has gone
        drop = ease(phase(t, *SETTLE)) * PITCH
        for k in range(1, STACK_N):
            z = Z0 + k * PITCH - drop
            ax.add_patch(Rectangle((Y_BACK0 - d.POUCH_D, z), d.POUCH_D, T_PCH, fc="white", ec="#777", lw=0.6))
        top = Z0 + STACK_N * PITCH - drop
        ax.add_patch(Rectangle((d.SHAFT_Y0 + 2, top), d.POUCH_D, 12, fc="#6aa6d8", ec="#2f5f8a", lw=0.6))

        # the dispensed pouch (with tablets drawn inside)
        corners = moving_pouch(t)
        ax.add_patch(Polygon(corners, closed=True, fc="white", ec="#333", lw=0.9, zorder=5))

        # hand
        tip = hand_pos(t)
        if tip is not None:
            ax.add_patch(Polygon(hand_shape(tip), closed=True, fc="#e3b48b", ec="#8a5a35", lw=0.9, zorder=6))

        # indicators
        alarm = t < 3.0 and (int(t * 4) % 2 == 0)
        lit = t < 3.0 or t > 9.6
        ax.add_patch(Rectangle((d.FRONT_Y - 2.5, d.LIGHT_Z0), 3, d.LIGHT_Z1 - d.LIGHT_Z0,
                               fc="#33cc55" if (alarm or (lit and t > 9.6)) else "#c8d0c8", ec="none", zorder=7))
        fp_ok = 1.0 <= t < 2.6
        ax.add_patch(Rectangle((d.FRONT_Y - 2.5, d.FP_Z - d.FP_D / 2), 3, d.FP_D, fc="#33cc55" if fp_ok else "#555", ec="none", zorder=7))
        if 1.0 <= t < 2.6:
            ax.text(d.FRONT_Y - 6, d.FP_Z, "✓", color="#1f9a3c", fontsize=16, ha="right", va="center", zorder=8)
        hand_seen = tip is not None and 2.8 <= t < LEAVE[0] + 0.3
        if hand_seen:
            hz = d.Z_SHELF - d.PLATE_T
            ax.add_patch(Polygon([(d.HAND_Y - 2, hz), (d.HAND_Y + 2, hz), (d.HAND_Y + 9, tip[1] + 9), (d.HAND_Y - 9, tip[1] + 9)],
                                 fc="#33cc55", alpha=0.25, ec="none", zorder=4))
        ys = [p[0] for p in corners]
        zs = [p[1] for p in corners]
        beam_cut = min(ys) - 2 < d.BEAM_Y < max(ys) + 2 and min(zs) - 2 < d.BEAM_Z < max(zs) + 2
        ax.add_patch(Circle((d.BEAM_Y, d.BEAM_Z), 2.6, fc="#ff2a2a" if beam_cut else "#f3b0b0", ec="#a00", lw=0.6, zorder=7))
        on_tray = FALL[1] <= t < GRAB[1] + 0.3
        ax.add_patch(Rectangle((d.TRAY_SENSOR_Y - 5, d.Z_TRAY - 4), 10, 2.5, fc="#33cc55" if on_tray else "#555", ec="none", zorder=7))

        # screen, as the patient sees it
        dose = 59 if t > LEAVE[0] else 58
        ax.text(-138, 214, f"Dosis {dose}\ndari 168", fontsize=10, va="top", family="DejaVu Sans",
                bbox=dict(boxstyle="round,pad=0.4", fc="#f4fff4", ec="#1f9a3c", lw=1.5))

        if t < 1.0:
            cap = "1  Reminder: light bar and buzzer at dose time"
        elif t < 2.0:
            cap = "2  Fingerprint: only the registered patient"
        elif t < SLIDE[0]:
            cap = "3  Hold out a hand: the hand sensor sees it"
        elif t < TIP[0]:
            cap = "3  Roller drags the bottom pouch out under the gate"
        elif t < FALL[1]:
            cap = "3  It tips into the alcove and breaks the IR beam (counted)"
        elif t < GRAB[1]:
            cap = "3  One pouch on the tray; the stack drops one place"
        elif t < LEAVE[1]:
            cap = "4  Taken: the tray sensor sees it go, the app logs the dose"
        else:
            cap = "4  Done; the box is ready for tomorrow"
        fig.suptitle(cap, fontsize=12, x=0.02, ha="left", y=0.965)
        return []

    anim = FuncAnimation(fig, frame, frames=int(FPS * SECONDS), blit=False)
    out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "dispense.gif")
    anim.save(out, writer=PillowWriter(fps=FPS), dpi=80)
    print(out)


if __name__ == "__main__":
    main()
