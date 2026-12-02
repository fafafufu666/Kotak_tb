#include "hardware.h"

#include <Arduino.h>

#include "ble_protocol.h"
#include "config.h"

namespace {
struct Input {
  int8_t pin;
  int level;              // the level that means "active"
  bool stable = false;
  bool raw = false;
  uint32_t changedAt = 0;

  void begin(bool pullup) {
    if (pin < 0) return;
    pinMode(pin, pullup ? INPUT_PULLUP : INPUT);
    stable = raw = digitalRead(pin) == level;
  }
  void update(uint32_t now) {
    if (pin < 0) return;
    bool r = digitalRead(pin) == level;
    if (r != raw) {
      raw = r;
      changedAt = now;
    } else if (r != stable && now - changedAt >= INPUT_DEBOUNCE_MS) {
      stable = r;
    }
  }
};

Input beam{PIN_BEAM, BEAM_BROKEN_LEVEL};
Input tray{PIN_TRAY, TRAY_FULL_LEVEL};
Input complaint{PIN_COMPLAINT, LOW};
Input usb{PIN_USB_SENSE, HIGH};
bool complaintWas = false;
bool complaintEdge = false;

const int8_t motorPins[4] = {PIN_MOTOR1, PIN_MOTOR2, PIN_MOTOR3, PIN_MOTOR4};
// 28BYJ-48 half-step sequence
const uint8_t halfStep[8] = {0b1000, 0b1100, 0b0100, 0b0110, 0b0010, 0b0011, 0b0001, 0b1001};
bool motorOn = false;
uint8_t stepIndex = 0;
uint32_t stepAt = 0;

Pattern pattern = Pattern::Off;
uint32_t patternStart = 0;

void buzzer(bool on) {
  if (PIN_BUZZER >= 0) digitalWrite(PIN_BUZZER, on ? BUZZER_ACTIVE_LEVEL : !BUZZER_ACTIVE_LEVEL);
}
void led(bool on) {
  if (PIN_LED >= 0) digitalWrite(PIN_LED, on ? LED_ACTIVE_LEVEL : !LED_ACTIVE_LEVEL);
}
void coils(uint8_t bits) {
  for (int i = 0; i < 4; i++)
    if (motorPins[i] >= 0) digitalWrite(motorPins[i], (bits >> (3 - i)) & 1);
}

void updatePattern(uint32_t now) {
  uint32_t t = now - patternStart;
  switch (pattern) {
    case Pattern::Off:
      return;
    case Pattern::Find:  // two long beeps
      buzzer(t < 600 || (t >= 900 && t < 1500));
      led(t < 1500);
      if (t >= FIND_MS) hw::play(Pattern::Off);
      return;
    case Pattern::Alarm: {  // three short beeps every 4 s, light blinking (PRD F4)
      uint32_t c = t % 4000;
      buzzer(c < 200 || (c >= 400 && c < 600) || (c >= 800 && c < 1000));
      led((t / 250) % 2 == 0);
      return;
    }
    case Pattern::Ack:  // one short blip (TEST, fingerprint accepted)
      buzzer(t < 80);
      led(t < 200);
      if (t >= 200) hw::play(Pattern::Off);
      return;
    case Pattern::Ready:  // light on while the box waits for a hand or the pouch is on the tray
      buzzer(false);
      led(true);
      return;
    case Pattern::Fault:  // jam or empty cartridge: slow blink, one low beep every 10 s
      buzzer(t % 10000 < 300);
      led((t / 1000) % 2 == 0);
      return;
  }
}
}  // namespace

namespace hw {

void begin() {
  beam.begin(false);
  tray.begin(false);
  complaint.begin(true);
  usb.begin(false);
  for (int8_t p : motorPins)
    if (p >= 0) pinMode(p, OUTPUT);
  coils(0);
  if (PIN_BUZZER >= 0) pinMode(PIN_BUZZER, OUTPUT);
  if (PIN_LED >= 0) pinMode(PIN_LED, OUTPUT);
  buzzer(false);
  led(false);
}

void update(uint32_t now) {
  beam.update(now);
  tray.update(now);
  usb.update(now);
  complaint.update(now);
  if (complaint.stable && !complaintWas) complaintEdge = true;
  complaintWas = complaint.stable;
  if (motorOn && motorFitted() && now - stepAt >= MOTOR_STEP_MS) {
    stepAt = now;
    stepIndex = (stepIndex + 1) % 8;
    coils(halfStep[stepIndex]);
  }
  updatePattern(now);
}

bool beamBroken() { return beam.stable; }
bool trayFull() { return tray.stable; }
bool complaintPressed() {
  bool e = complaintEdge;
  complaintEdge = false;
  return e;
}
bool onBattery() { return PIN_USB_SENSE >= 0 && !usb.stable; }

void motor(bool on) {
  motorOn = on;
  if (!on) coils(0);  // no holding current: the 28BYJ-48 gets hot otherwise
}
bool motorFitted() { return PIN_MOTOR1 >= 0; }

void play(Pattern p) {
  pattern = p;
  patternStart = millis();
  if (p == Pattern::Off) {
    buzzer(false);
    led(false);
  }
}

uint8_t batteryPct(uint16_t* mv) {
  if (PIN_BATTERY < 0) {
    if (mv) *mv = 0;
    return BATTERY_NONE;
  }
  uint32_t v = analogReadMilliVolts(PIN_BATTERY) * BATTERY_DIVIDER;
  if (mv) *mv = v;
  if (v <= BATTERY_EMPTY_MV) return 0;
  if (v >= BATTERY_FULL_MV) return 100;
  return (v - BATTERY_EMPTY_MV) * 100 / (BATTERY_FULL_MV - BATTERY_EMPTY_MV);
}

}  // namespace hw
