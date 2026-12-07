# kotak_obat — pouch dispenser firmware

## Purpose

The firmware for the upright pouch dispenser (`hardware/dispenser`, PRD section 5) on an **ESP32
DevKit** (ESP32-WROOM-32 with a CP2102 USB-serial chip). After the patient's fingerprint and a hand
under the sensor it feeds one pouch onto the tray, and it records the dose when that pouch is lifted
off the tray (`DOSE_TAKEN`), with the clock the phone sets. It keeps the events in flash until the
phone has stored them, rings at the dose time until the pouch is taken, and answers the phone's
commands. BLE protocol v4, see [`PROTOCOL.md`](../../PROTOCOL.md). It replaces the firmware of the
earlier lid box (protocol v2). Protocol v4 (07-12-2026) adds fingerprint enrolment (ENROLL /
FP_DELETE), the travel-case fill (TRAVEL_FILL n, approved by the PMO in the app), the emergency knob
during a jam (`MANUAL_RELEASE`) and power events (`POWER`, with the backup battery in STATUS).

It follows the same rules as the app's simulated box (`app/src/main/java/com/fallbracelet/kotak/KotakSimulasi.kt`);
the simulator's unit tests (`KotakSimulasiTest`) describe what this firmware should do.

Status (02-12-2026): compiles for the DevKit (`arduino-cli compile`); **not yet run on the board**.
The rewrite from the lid box keeps the parts that were tested on `Kotak-D1BE` with the app
(pairing and bonding, TIME and CONFIG, event delivery and resend, events queued while the phone
was away, FIND, TEST, the reminder). What is new is the dispensing: the IR beam, tray sensor,
complaint button, USB sense and the stepper have drivers but no part has been wired yet; the
fingerprint sensor (R503, UART) and the hand sensor (VL53L0X, I2C) have no driver yet and the serial
bench commands stand in for them. The display and the WS2812 light bar aren't driven either (the
on-board LED stands in for the light bar).

## Contents

| File | What it does |
|---|---|
| `kotak_obat.ino` | Main loop: clock from TIME, CONFIG, commands, the dispensing steps (fingerprint → hand → roller until the beam counts a pouch, or JAM → tray lifted = DOSE_TAKEN), dose reminder (F4), complaint button, low battery, STATUS, serial bench commands |
| `config.h` | **Everything hardware-specific: pins, sensor polarity, battery, timings.** DevKit defaults; compiling for an ESP32-C3 picks Super Mini defaults instead. Each pin can also be set at compile time |
| `ble_protocol.h` | Protocol v4 constants and packet structs, mirrored by the app's `kotak/KotakProtokol.kt` (a unit test checks they match) |
| `ble_link.cpp/.h` | NimBLE peripheral "Kotak-XXXX": the six characteristics, bonding, event delivery and resend until ACK |
| `storage.cpp/.h` | NVS: event queue (up to 64), event counter (random start, never reused), dose settings, pouches left, when the last pouch was taken |
| `hardware.cpp/.h` | Debounced IR beam, tray sensor, complaint button and USB sense; the 28BYJ-48 half-step drive; buzzer and LED patterns (non-blocking); optional battery ADC |

## Wiring (defaults, ESP32 DevKit)

Only the buzzer and the on-board LED are on by default; every other part is `-1` (not fitted)
until it is wired. The bracketed pins are suggestions that avoid the strapping and flash pins.

| Part | Pin | `config.h` | Notes |
|---|---|---|---|
| Active buzzer 3 V | GPIO26 | `PIN_BUZZER` | + to the pin, − to GND. Through an NPN (2N2222 with 1 kΩ to the base) if it draws over ~20 mA |
| LED (stands in for the light bar) | GPIO2 | `PIN_LED` | The DevKit's on-board blue LED |
| IR receiver (pouch counter) | [GPIO27] | `PIN_BEAM` | Reads `BEAM_BROKEN_LEVEL` (HIGH) while a pouch is in the beam; the 5 mm IR LED across the alcove on 3V3 through 100 Ω |
| TCRT5000 module (tray) | [GPIO25] | `PIN_TRAY` | DO reads `TRAY_FULL_LEVEL` (LOW) while a pouch lies on the tray; set its potentiometer at assembly [CEK] |
| Complaint button | [GPIO32] | `PIN_COMPLAINT` | 12 mm push button to GND, internal pull-up |
| USB sense | [GPIO35] | `PIN_USB_SENSE` | USB 5 V through a 1:2 divider; LOW = running on the battery |
| ULN2003 IN1–IN4 (28BYJ-48 roller) | [GPIO16, 17, 18, 19] | `PIN_MOTOR1`–`4` | The board's 5 V from the boost converter, its GND to the DevKit's GND |
| Battery sense | none | `PIN_BATTERY` | GPIO34 on a 1:2 divider from the 18650; -1 = USB power (`BATTERY_NONE` in STATUS) |
| Fingerprint sensor (R503) | — | — | No driver yet: bench command `jari` / `jari lain` |
| Hand sensor (VL53L0X) | — | — | No driver yet: bench command `tangan` |

On the classic ESP32 avoid GPIO6–11 (flash), GPIO1/3 (the USB serial log), the strapping pins
GPIO0, 2, 5, 12 and 15 for inputs, and GPIO34–39 for outputs (input only, no pull-up).

## Build and upload

Board package **esp32 by Espressif 3.x**, library **NimBLE-Arduino 2.x** (tested with core
3.3.12 and NimBLE-Arduino 2.5.2). The DevKit shows up as `/dev/ttyUSB0` (CP2102).

```bash
arduino-cli compile --fqbn esp32:esp32:esp32 firmware/kotak_obat
arduino-cli upload  --fqbn esp32:esp32:esp32 -p /dev/ttyUSB0 firmware/kotak_obat
arduino-cli monitor -p /dev/ttyUSB0 -c baudrate=115200
```

Other pins without editing `config.h` (all on one line):

```bash
arduino-cli compile --fqbn esp32:esp32:esp32 --build-property "build.extra_flags=-DPIN_TRAY=25 -DPIN_BEAM=27 -DPIN_LED=-1" firmware/kotak_obat
```

The log (115200 baud) shows the pins and the pouch count at start-up, each step of a dose, each
event queued, the clock and dose time the phone sets, commands, and the reminder. Opening the serial
port resets the DevKit, and every start queues a `BOX_ON` event.

### Bench commands

Type on the serial monitor (`SERIAL_COMMANDS`, on by default). They stand in for the sensors that
aren't wired:

| Command | |
|---|---|
| `jari` | The patient's finger on the sensor: READY if today's pouch is due |
| `jari lain` | Another finger: `FP_REJECTED` |
| `tangan` | A hand under the sensor: the roller starts (or `CARTRIDGE_EMPTY`) |
| `keluar` | A pouch through the IR beam: on the tray, one pouch fewer. Without it the roller stops after 8 s with `JAM` |
| `ambil` | The pouch lifted off the tray: **`DOSE_TAKEN`** |
| `bebas` | Jam cleared: READY again |
| `isi N` | Cartridge loaded with N pouches: `REFILLED` |
| `keluhan` | Complaint button: `COMPLAINT` |
| `padam` / `listrik` | USB power lost / back (STATUS flag and a `POWER` event) |
| `kenop` | Emergency knob turned during a jam: the pouch drops onto the tray (`MANUAL_RELEASE`); then `ambil` |
| `daftar` | During ENROLL: the patient's finger enrolled on the sensor (`FP_ENROLLED`) |

A whole dose at the bench, with the clock and dose time set by the app and inside the dose window:
`isi 15`, `jari`, `tangan`, `keluar`, `ambil`.

### Pairing

The box only talks over an encrypted, bonded link, so Android asks to pair on the first
connection. If the board was paired with the phone before under other firmware (it shows up as
another name in the phone's Bluetooth settings), the app clears Android's cached service list by
itself. If the box's flash was erased (`arduino-cli upload` keeps it, a full erase doesn't), the
phone's old bond no longer matches: remove the box in the phone's Bluetooth settings and pair again.

## Behaviour (PRD 5.2)

| | |
|---|---|
| F1 | One pouch a day from the start of the dose window (`earlyMinutes` before the dose time), or any time while the reminder rings: patient's fingerprint → READY (60 s) → hand → the roller runs until a pouch has broken and cleared the beam (one fewer in the cartridge) or `JAM` after 8 s → the tray sensor sees the pouch lifted → `DOSE_TAKEN` with the clock, the seconds it waited on the tray, whether the reminder was ringing and the pouches left. A finger after today's pouch was taken does nothing |
| F2 | Events wait in NVS and go to the phone oldest first, one at a time; no ACK in 10 s → the same event again. They survive a power cut, as do the pouch count and when the last pouch was taken |
| F3 | The phone's TIME sets the clock on every connection; before that events carry time 0 and the phone uses the receive time. Without the clock no pouch is given (except during DEMO_ALARM) |
| F4 | From the dose time, for `alarmMinutes`: three beeps every 4 s and a blinking light, until the pouch is taken, the time runs out or STOP_ALARM. Not if today's pouch was already taken. Once a day, plus DEMO_ALARM |
| F5 | FIND (two long beeps), TEST (queues a TEST event, one blip), DEMO_ALARM, STOP_ALARM |
| F6 | STATUS: state (idle, alarm, find, ready, dispensing, on tray, jam), pouches left, clock-set, dose-time, low-battery and on-battery flags, queue length, battery (or none); notified on change and every 30 s |
| Enrolment | ENROLL from the app: ENROLL state for 60 s, the finger is stored on the sensor (`daftar` at the bench) → `FP_ENROLLED` (0 = enrolled). FP_DELETE removes it → `FP_ENROLLED` (1 = deleted). Not enrolled = no pouch. Kept in NVS (`fp`, missing = enrolled) |
| Travel case | TRAVEL_FILL n (1–7) from the app, only after the PMO approved: TRAVEL state for 10 min, fingerprint and hand, then n pouches one after another; lifting the case → `TRAVEL_FILLED` (n given). It does not record today's dose. An empty cartridge stops it with `CARTRIDGE_EMPTY` |
| Knob | In the jam state the mechanical knob releases the pouch: `MANUAL_RELEASE`, then the pouch is on the tray as usual |
| Other events | `FP_REJECTED`, `JAM`, `CARTRIDGE_EMPTY`, `REFILLED`, `COMPLAINT`, `LOW_BATTERY`, `POWER` (USB lost/back, battery %), `BOX_ON` (power on) |
