# Upright pouch dispenser (3D model)

A printable version of the concept image (`device.jpeg`, not in the repo): "cukup ulurkan tangan,
dosis hari ini keluar" (just hold out your hand and today's dose comes out). It replaces the
earlier carousel box. Each dose is **one flat pouch** (the blister stays sealed in a sachet). The
box holds a stack of pouches and releases one at a time into an open alcove at the front.

![Render and sections](render.png)

The picture in `device.jpeg` is a cut-away, so the model has no side window onto the stack. The
remaining count is shown on the display and in the app.

## How it works

1. **Loading (staff or PMO).** Unlock the lid (19 mm cam lock) and lift it off. Drop pouches flat
   into the shaft at the back, up to ~15 of them (6 mm each). Put the follower weight on top and lock
   the lid again.
2. **Dose time.** The light bar and buzzer start (step 1 in the picture). The patient touches the
   fingerprint sensor under the display (step 2).
3. **Hold out a hand.** The hand sensor in the alcove ceiling sees the hand. The 28BYJ-48 turns the
   feed roller under the stack, and its two O-rings drag the bottom pouch forward. The gap under the
   shaft's front wall (the gate) is one pouch high, so the next pouch stays behind. Once the pouch is
   out from under the gate, it tips over the edge of the drop hole and falls through the IR beam
   (counted) onto the tray (step 3).
4. **Taken.** The tray sensor sees the pouch lift off the tray, and the box sends the event to the
   app (step 4).

Side view of one dose (the real x = 0 section of the model, with the moving parts drawn on top):

![Dispensing, side view](dispense.gif)

To redraw it after changing the model: `pip install matplotlib pillow`, then `python3 animate.py`.

The app shows the same mechanism on its "Simulasi" tab while demo mode is on, where it can be driven step by step (fingerprint, hand, take, skip, jam, refill, power cut) and is linked to the demo's dose records. After changing the
model, run `python3 export_app.py`: it writes the side section to
`app/src/main/assets/dispenser_samping.json`.

## Parts (`stl/`)

| File | Print orientation | Size (mm) | Notes |
|---|---|---|---|
| `bottom.stl` | as is | 130 × 130 × 2 | 4 × M3 × 8 into the base corners |
| `base.stl` | upside down (tray floor on the bed) | 130 × 130 × 28 | tray floor with a shallow dish, slot for the tray sensor |
| `middle.stl` | upside down (shelf on the bed) | 130 × 130 × 70 | alcove, shelf with the drop hole and roller slot, motor mount, roller bearing, buttons |
| `column.stl` | as is | 130 × 130 × 116 | front face (light bar, display, fingerprint), stack shaft with the gate, deck ledges, lock catch |
| `deck.stl` | as is | 124 × 67 × 2 | floor of the electronics space behind the front face; sits on ledges |
| `lid.stl` | upside down | 130 × 130 × 8 | hole for the cam lock |
| `roller.stl` | standing, D-bore down | Ø20 × 64 | two O-ring grooves |
| `follower.stl` | as is | 62 × 52 × 12 | weight on top of the stack; fill the pocket with washers |
| `travel_case.stl`, `travel_lid.stl` | as is / upside down | 70 × 66 × 47 | 7-day travel case ("kotak bepergian"): 1 to 7 dots on the front = Monday to Sunday |
| `assembly.stl` | — | 130 × 130 × 212 | box parts in place, for viewing only |

## CAD files (`step/`)

`step/assembled.step` is the whole device, assembled: the printed parts, simple models of the bought
parts (motor, O-rings, display, fingerprint sensor, hand sensor, IR LED and receiver, tray sensor,
ESP32, ULN2003, buzzer, light bar, 18650 and holder, charge and boost boards, button, switch, cam
lock), every screw, and 10 pouches in the shaft with the follower on top and one pouch on the tray.
Its tree has four groups: `printed`, `electronics`, `hardware`, `pouches`. The bought parts are
blocks and cylinders at about the real size: they show where things go, not what they look like.

Only `assembled.step` is in the repo; each printed part in it is a named solid you can pull out on
its own. `python3 dispenser_step.py` also writes `step/assembly.step` (only the printed parts, in
place, named and coloured, with the travel case and its lid beside the box) and one file per part
(`step/<part>.step`, in the assembly's coordinates rather than print orientation). Those are left
out of git (see "Changing the model"). Unlike the STLs, these open in FreeCAD,
Fusion 360, Onshape or SolidWorks as editable solids: holes are true cylinders and faces true
planes, so you can measure, change and add features.

PLA (white, so the light bar's 0.8 mm skin glows), 0.2 mm layers, 3 walls, 15–20 % infill, no
supports. The parts stack with 4 mm skirts. The column is the tallest part at 116 mm, so a
220 × 220 bed is enough. Each joint is held by 4 × M3 × 8 screws through the left and right walls.

## Other parts

| Part | Where it goes |
|---|---|
| 28BYJ-48 5 V stepper + ULN2003 board | motor on the outside of the alcove's left wall (it runs back as the bracket), 2 × M3 × 6 self-tapping into the bosses; ULN2003 in the left space |
| 2 × O-ring 16 × 2.5 mm (or rubber bands) | roller grooves |
| M3 × 10 screw | the roller's axle, through the bearing on the right |
| ESP32 DevKit | on the deck (double-sided tape) |
| 2.8" ILI9341 SPI display (86 × 50 board) | slides down the rails behind the front wall from the top |
| Round capacitive fingerprint sensor, R503 class | Ø25 hole under the display |
| VL53L0X board (GY-530) | hand sensor: pocket on top of the shelf, looking down through the window |
| 5 mm IR LED + 5 mm IR receiver/phototransistor | holes across the alcove, just under the ceiling (counts the pouch) |
| TCRT5000 module | under the slot in the tray floor (sees the pouch on the tray) |
| WS2812 / LED strip, 10 mm, ~8 LEDs | light-bar pocket behind the front wall's top edge |
| 12 mm red momentary button | complaint button, right side |
| 16 mm latching switch | battery switch, right side |
| 18650 cell + holder, USB-C charge board, 5 V boost | the space to the right of the shaft; USB-C slot and charge LED in the back |
| Buzzer | behind the grille on the left side |
| 19 mm cam lock, 20 mm body | lid; the cam turns into the slot in the catch on the shaft's front wall |

## Before printing

These sizes come from common parts but are not checked against real ones. Measure yours and change
the parameters at the top of `dispenser.py`:

- **The pouch** (`POUCH_W`, `POUCH_D`, `POUCH_T`): the shaft and the gate height are sized from it.
  If the gate is too high, two pouches come out. If it is too low, the pouch jams.
- **Display board** (`DISP_BW`, `DISP_BH`, `DISP_T`, and `DISP_WIN_DX` if the glass is off-centre on
  the board).
- **Fingerprint sensor hole** (`FP_D`) and **cam lock** (`LOCK_HOLE_D`, `LOCK_FLAT`, `LOCK_LEN`).
- **28BYJ-48 shaft length**: the roller expects ~9.5 mm from the mounting face, with 6 mm in the bore.

Print the roller and a short test piece of the gate first. Feeding by friction depends on the
pouch material.

## Firmware

`firmware/kotak_obat` is this box's firmware (BLE protocol v3, see `PROTOCOL.md`). The dose record is
**DOSE_TAKEN**: the patient's fingerprint was accepted, one pouch went through the IR beam, and the
tray sensor saw it lifted. The app counts a dose from the box only from that event.

Done (compiles, not yet run on wired parts): the stepper on 4 GPIOs to the ULN2003, run until the
IR beam has been broken and cleared, with a time limit for a jam; IR beam, tray sensor, complaint
button, USB sense; pouch count and one pouch a day. Still to do: drivers for the fingerprint sensor
(UART) and the hand sensor (I²C), for which serial bench commands stand in; the display (SPI) and
the light bar (the on-board LED stands in); a switch on the cam lock to report a refill (the bench
command `isi N` stands in).

## Changing the model

All sizes are parameters at the top of `dispenser.py`. To rebuild the STLs:

```sh
pip install manifold3d trimesh numpy
python3 dispenser.py
```

The script prints each part's size and volume. It also checks that the parts don't overlap, that
the pouch's way from the stack to the tray is clear, and that nothing is in the motor's space.

To rebuild the STEP files from the same parameters (OpenCascade, via build123d):

```sh
pip install build123d manifold3d trimesh numpy
python3 dispenser_step.py
```

`dispenser_step.py` reads all sizes from `dispenser.py`. Its parts must match: if you add or change
a feature in one script, make the same change in the other. Each time it runs, it compares every
part's volume with the mesh from `dispenser.py` (they agree within 0.1 %) and repeats the same
overlap and clearance checks.

Then, for the assembled device: `python3 assembled.py` (same packages). It places the bought parts
from the same parameters and checks every pair of parts for overlap. Screw shanks are drawn at
the thread's core diameter, so a screw doesn't count as overlapping the plastic it threads into.
