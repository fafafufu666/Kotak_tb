// Flash (NVS): the event queue, the event counter, the dose settings, the pouch count, when
// today's pouch was taken and whether a finger is registered survive a power cut
// (PRD F2). Same rules as the app's simulated box (kotak/KotakSimulasi.kt).
#pragma once
#include <stdint.h>

#include "ble_protocol.h"

struct DoseSettings {
  uint8_t hour;          // DOSE_HOUR_UNSET until the phone writes CONFIG
  uint8_t minute;
  uint8_t alarmMinutes;
  uint8_t earlyMinutes;
};

namespace storage {
void begin();
DoseSettings& dose();
void saveDose();
// Queues an event stamped with [unixTime] (0 = clock not set); returns its seq.
uint32_t push(uint8_t type, uint8_t batteryPct, uint32_t unixTime, uint16_t value, bool duringAlarm, uint8_t pouchesLeft);
// Pouches in the cartridge (POUCHES_UNKNOWN until the first refill) and the Unix time the last
// pouch was taken (0 = never).
uint8_t pouches();
void setPouches(uint8_t n);
uint32_t lastTaken();
void setLastTaken(uint32_t unixTime);
// Whether the patient's finger is registered in the fingerprint sensor (the template itself stays in
// the sensor). A box from before protocol v4 has no key and counts as registered.
bool enrolled();
void setEnrolled(bool on);
const EventPacket* front();     // oldest waiting event, or nullptr
bool ack(uint32_t seq);         // drops the oldest if it has this seq
uint16_t queued();
}  // namespace storage
