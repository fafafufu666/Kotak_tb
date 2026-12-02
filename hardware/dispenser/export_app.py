"""Exports the x=0 side section of the dispenser for the app's "Simulasi" page (demo mode).

Run:  pip install manifold3d numpy  &&  python3 export_app.py
Out:  app/src/main/assets/dispenser_samping.json
      parts: name -> list of polygons [[y, z], ...] (mm; y: front is negative, z: up)
      ukuran: the sizes the animation needs (same names as in dispenser.py)
"""
import json
import os

import numpy as np

import dispenser as d

PARTS = ["bottom", "base", "middle", "column", "deck", "lid"]


def section(m):
    return [np.c_[q[:, 1], q[:, 0]] for q in map(np.asarray, m.rotate([0, 90, 0]).slice(0.0).to_polygons())]


def main():
    out = {
        "parts": {n: [[[round(float(y), 2), round(float(z), 2)] for y, z in q] for q in section(d.PARTS[n]())] for n in PARTS},
        "ukuran": {k: float(getattr(d, k)) for k in [
            "POUCH_D", "POUCH_T", "SHAFT_Y0", "Z_SHELF", "PLATE_T", "Z_TRAY", "ALC_BACK_Y", "ROLLER_Y", "ROLLER_Z",
            "ROLLER_R", "HAND_Y", "BEAM_Y", "BEAM_Z", "TRAY_SENSOR_Y", "FRONT_Y", "BACK_Y", "LIGHT_Z0", "LIGHT_Z1",
            "FP_Z", "FP_D", "DISP_Z", "DISP_WIN_H", "Z_TOP", "LID_T"]},
    }
    path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "app", "src", "main", "assets", "dispenser_samping.json")
    with open(path, "w") as f:
        json.dump(out, f, separators=(",", ":"))
    n = sum(len(v) for v in out["parts"].values())
    print(f"{os.path.normpath(path)}: {n} polygons, {os.path.getsize(path)} bytes")


if __name__ == "__main__":
    main()
