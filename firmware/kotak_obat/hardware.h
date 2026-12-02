// Dispenser inputs and outputs on the pins in config.h (-1 = not fitted): IR beam, tray sensor,
// complaint button, USB power sense, the roller's stepper, buzzer, LED and battery.
#pragma once
#include <stdint.h>

enum class Pattern : uint8_t { Off, Find, Alarm, Ack, Ready, Fault };

namespace hw {
void begin();
// Call every loop: debounces the inputs and steps the motor.
void update(uint32_t now);

// Debounced inputs. Without the part fitted they read false (the bench commands stand in).
bool beamBroken();
bool trayFull();
bool complaintPressed();   // true once per press
bool onBattery();          // USB power lost (false without PIN_USB_SENSE)

// The roller: runs until stopped.
void motor(bool on);
bool motorFitted();

// Buzzer + LED pattern, non-blocking.
void play(Pattern p);
// Battery %, BATTERY_NONE without a battery; millivolts in [mv].
uint8_t batteryPct(uint16_t* mv);
}  // namespace hw
