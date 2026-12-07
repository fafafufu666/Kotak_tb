// Pouch dispenser firmware: everything that depends on the hardware is here.
//
// Pins and options can be changed in two ways:
//   1. edit the defaults below, or
//   2. leave this file alone and pass them when compiling, e.g. (one line)
//        arduino-cli compile --fqbn esp32:esp32:esp32 --build-property
//          "build.extra_flags=-DPIN_TRAY=25 -DPIN_BUZZER=33" firmware/kotak_obat
// Any pin set to -1 is not used (e.g. no LED fitted).
//
// The box is an ESP32 DevKit (ESP32-WROOM-32, CP2102 USB-serial, 30 or 38 pins). Its defaults are
// below; compiling for an ESP32-C3 (--fqbn esp32:esp32:esp32c3) picks the Super Mini defaults
// instead. On the classic ESP32 avoid GPIO6-11 (the flash chip), GPIO1/3 (the USB serial log),
// the strapping pins GPIO0, 2, 5, 12 and 15 for inputs, and GPIO34-39 for outputs (input only,
// no internal pull-up).
#pragma once
#include <sdkconfig.h>  // CONFIG_IDF_TARGET_*

// --- Pins --------------------------------------------------------------------------------------
//
// The pouch dispenser (hardware/dispenser). Parts not listed here (fingerprint sensor on UART,
// VL53L0X hand sensor on I2C, ILI9341 display, WS2812 light bar) have no driver yet: the serial
// bench commands stand in for the fingerprint and the hand, and the LED stands in for the light bar.

#if CONFIG_IDF_TARGET_ESP32C3
// ESP32-C3 Super Mini (not used for the box any more; kept so the sketch still builds for it)
#ifndef PIN_BUZZER
#define PIN_BUZZER 4
#endif
#ifndef PIN_LED
#define PIN_LED 8            // on-board blue LED, lights on LOW
#endif
#ifndef LED_ACTIVE_LEVEL
#define LED_ACTIVE_LEVEL LOW
#endif
#else
// ESP32 DevKit
#ifndef PIN_BUZZER
#define PIN_BUZZER 26        // active 3 V buzzer (+ to the pin, - to GND; through an NPN if it draws > 20 mA)
#endif
#ifndef PIN_LED
#define PIN_LED 2            // the DevKit's on-board blue LED, lights on HIGH (stands in for the light bar)
#endif
#ifndef LED_ACTIVE_LEVEL
#define LED_ACTIVE_LEVEL HIGH
#endif
#endif
// Not fitted by default (-1): set them when the parts are wired. Suggested DevKit pins in brackets.
#ifndef PIN_BEAM
#define PIN_BEAM -1          // IR receiver across the alcove [GPIO27]: reads BEAM_BROKEN_LEVEL while a pouch is in the beam
#endif
#ifndef PIN_TRAY
#define PIN_TRAY -1          // TCRT5000 module DO under the tray [GPIO25]: reads TRAY_FULL_LEVEL while a pouch lies on it
#endif
#ifndef PIN_COMPLAINT
#define PIN_COMPLAINT -1     // 12 mm push button to GND [GPIO32], internal pull-up
#endif
#ifndef PIN_USB_SENSE
#define PIN_USB_SENSE -1     // USB 5 V through a 1:2 divider [GPIO35]: LOW = running on the battery
#endif
#ifndef PIN_MOTOR1           // ULN2003 IN1-IN4 for the 28BYJ-48 [GPIO16, 17, 18, 19]
#define PIN_MOTOR1 -1
#define PIN_MOTOR2 -1
#define PIN_MOTOR3 -1
#define PIN_MOTOR4 -1
#endif
#ifndef PIN_BATTERY
#define PIN_BATTERY -1       // ADC pin on a 1:2 divider from the cell (GPIO34 on the DevKit), -1 = USB power only
#endif

// --- Polarity ------------------------------------------------------------------------------------

#ifndef BEAM_BROKEN_LEVEL
#define BEAM_BROKEN_LEVEL HIGH   // a receiver module usually pulls LOW while it sees the IR LED
#endif
#ifndef TRAY_FULL_LEVEL
#define TRAY_FULL_LEVEL LOW      // TCRT5000 modules pull DO LOW while something reflects
#endif
#ifndef INPUT_DEBOUNCE_MS
#define INPUT_DEBOUNCE_MS 50
#endif

#ifndef BUZZER_ACTIVE_LEVEL
#define BUZZER_ACTIVE_LEVEL HIGH
#endif

// --- Battery (optional; PRD 5.1: USB power is enough for the demo) ------------------------------

#ifndef BATTERY_DIVIDER
#define BATTERY_DIVIDER 2.0f // LiPo -> 100k -> PIN_BATTERY -> 100k -> GND
#endif
#define BATTERY_EMPTY_MV 3300
#define BATTERY_FULL_MV 4150
#define BATTERY_LOW_PCT 20

// --- Behaviour ---------------------------------------------------------------------------------

#define ALARM_MINUTES_DEFAULT 10       // until the phone writes CONFIG (rules: durasi_alarm_kotak_menit)
#define EARLY_MINUTES_DEFAULT 120      // until the phone writes CONFIG (rules: jendela_awal_menit)
#define EVENT_RESEND_MS 10000          // no ACK after this long: send the same event again
#define EVENT_START_DELAY_MS 1500      // after connecting, before the first event (let the app subscribe)
#define EVENT_QUEUE_MAX 64             // events kept in flash while the phone is away
#define FIND_MS 3000                   // FIND buzzes this long
#define STATUS_EVERY_MS 30000          // STATUS is also pushed this often while connected
#define READY_MS 60000                 // an accepted fingerprint waits this long for a hand
#define MOTOR_TIMEOUT_MS 8000          // the roller runs this long at most; no pouch through the beam = JAM
#define ENROLL_MS 60000                // ENROLL waits this long for the patient's finger
#define TRAVEL_WAIT_MS 600000          // an approved TRAVEL_FILL waits this long for the fingerprint
#define MOTOR_STEP_MS 3                // 28BYJ-48 half-step interval (~10 rpm at the output)

// --- BLE ---------------------------------------------------------------------------------------

#ifndef BLE_REQUIRE_BONDING
#define BLE_REQUIRE_BONDING 1          // every characteristic needs an encrypted, bonded link
#endif
#define BLE_TX_POWER_DBM 3

// --- Serial log and bench commands (115200 baud on the DevKit's USB port) ----------------------

#ifndef LOG_SERIAL
#define LOG_SERIAL 1
#endif
// 1: bench commands on the serial port stand in for the sensors that aren't wired (type "bantuan").
#ifndef SERIAL_COMMANDS
#define SERIAL_COMMANDS 1
#endif
