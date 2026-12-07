// Pouch dispenser <-> phone BLE contract, protocol version 4. See PROTOCOL.md.
// Mirrored by app/src/main/java/com/fallbracelet/kotak/KotakProtokol.kt; the app's unit test
// KotakProtokolTest reads this file and checks the numbers match, so change both together.
// All integers little-endian.
#pragma once
#include <stdint.h>

#define PROTOCOL_VERSION 4
#define DEVICE_NAME_PREFIX "Kotak"   // advertised as "Kotak-XXXX" (last two MAC bytes)

// Service and characteristics: 5b0a000X-1f3c-4d2e-8a71-6b6f74616b00
#define UUID_SERVICE   "5b0a0001-1f3c-4d2e-8a71-6b6f74616b00"
#define UUID_STATUS    "5b0a0002-1f3c-4d2e-8a71-6b6f74616b00"  // read, notify
#define UUID_EVENT     "5b0a0003-1f3c-4d2e-8a71-6b6f74616b00"  // read, indicate
#define UUID_EVENT_ACK "5b0a0004-1f3c-4d2e-8a71-6b6f74616b00"  // write
#define UUID_TIME      "5b0a0005-1f3c-4d2e-8a71-6b6f74616b00"  // write
#define UUID_CONFIG    "5b0a0006-1f3c-4d2e-8a71-6b6f74616b00"  // read, write
#define UUID_COMMAND   "5b0a0007-1f3c-4d2e-8a71-6b6f74616b00"  // write

#define STATUS_SIZE 12
#define EVENT_SIZE 16
#define EVENT_ACK_SIZE 4
#define TIME_SIZE 6
#define CONFIG_SIZE 24
#define NAME_BYTES 19

// STATUS.state
#define STATE_IDLE       0   // waiting
#define STATE_ALARM      1   // dose reminder ringing (buzzer + light bar), waiting for the fingerprint
#define STATE_FIND       2   // FIND command buzzing
#define STATE_READY      3   // fingerprint accepted, waiting for a hand under the sensor
#define STATE_DISPENSING 4   // the roller is feeding one pouch out
#define STATE_ON_TRAY    5   // one pouch on the tray, not taken yet
#define STATE_JAM        6   // the pouch never broke the IR beam; staff must clear it (or the emergency knob)
#define STATE_ENROLL     7   // ENROLL command: waiting for the patient's finger to register it (60 s)
#define STATE_TRAVEL     8   // TRAVEL_FILL approved: waiting for the patient's fingerprint to fill the travel case

#define BATTERY_NONE 0xFF   // STATUS / EVENT battery %: powered by USB, no battery fitted
#define POUCHES_UNKNOWN 0xFF // STATUS / EVENT pouches left: not counted yet (never refilled)

// STATUS.flags
#define FLAG_CLOCK_SET  0x01
#define FLAG_LOW_BATT   0x02
#define FLAG_CONFIG_SET 0x04   // a dose time has been written
#define FLAG_ON_BATTERY 0x08   // USB power lost, running on the backup battery
#define FLAG_FP_ENROLLED 0x10  // a patient fingerprint is stored in the sensor

// EVENT.type
#define EVT_DOSE_TAKEN      1   // the patient's pouch was lifted off the tray: the dose record
#define EVT_FP_REJECTED     2   // a fingerprint that isn't the patient's
#define EVT_BOX_ON          3
#define EVT_LOW_BATTERY     4
#define EVT_TEST            5
#define EVT_JAM             6   // the roller ran its time limit without a pouch through the beam
#define EVT_REFILLED        7   // the cartridge was loaded; value = pouches now in it
#define EVT_COMPLAINT       8   // the complaint button was pressed
#define EVT_CARTRIDGE_EMPTY 9   // a verified patient held out a hand and there was nothing to give
#define EVT_POWER          10   // USB power changed; value 1 = lost (on the backup battery), 0 = back
#define EVT_MANUAL_RELEASE 11   // a jammed pouch was turned out with the emergency knob (the dose follows as DOSE_TAKEN)
#define EVT_FP_ENROLLED    12   // the patient's fingerprint was registered in the sensor (value 0) or deleted (value 1)
#define EVT_TRAVEL_FILLED  13   // the travel case was filled and lifted off the tray; value = pouches given

// CONFIG: dose time not set
#define DOSE_HOUR_UNSET 0xFF
#define ALARM_MIN_MIN 1
#define ALARM_MIN_MAX 60

// COMMAND
#define CMD_FIND       0x01   // buzz so the box can be found
#define CMD_TEST       0x02   // queue a TEST event (exercises the whole path)
#define CMD_DEMO_ALARM 0x03   // start the dose reminder now, for the demo
#define CMD_STOP_ALARM 0x04   // stop the reminder without giving a dose
#define CMD_ENROLL     0x05   // register the patient's fingerprint: the next finger on the sensor (60 s)
#define CMD_TRAVEL_FILL 0x06  // 2 bytes: 0x06, days (1-7). Approved by the PMO: after the patient's
                             // fingerprint, give that many pouches into the travel case (10 min)
#define CMD_FP_DELETE  0x07   // delete the stored fingerprint (the patient left the program)
#define TRAVEL_DAYS_MAX 7

#pragma pack(push, 1)
struct StatusPacket {     // 12 bytes
  uint8_t state;          // STATE_*
  uint8_t batteryPct;     // 0-100, BATTERY_NONE without a battery
  uint16_t batteryMv;     // 0 without a battery
  uint8_t pouchesLeft;    // pouches in the cartridge, POUCHES_UNKNOWN until the first refill
  uint8_t flags;          // FLAG_*
  uint16_t pendingEvents; // events waiting in the flash queue
  uint32_t uptimeS;
};

struct EventPacket {      // 16 bytes
  uint32_t seq;           // monotonic, kept in NVS; fresh storage starts at a random number, never 1
  uint8_t type;           // EVT_*
  uint8_t batteryPct;     // BATTERY_NONE without a battery
  uint32_t unixTime;      // 0 = clock not set yet; the phone then uses the receive time
  uint16_t value;         // EVT_DOSE_TAKEN: seconds the pouch waited on the tray;
                          // EVT_REFILLED: pouches loaded; EVT_POWER: 1 lost, 0 back;
                          // EVT_FP_ENROLLED: 0 stored, 1 deleted; EVT_TRAVEL_FILLED: pouches given; else 0
  uint8_t duringAlarm;    // EVT_DOSE_TAKEN: 1 if the dose reminder was ringing
  uint8_t pouchesLeft;    // pouches in the cartridge after the event, POUCHES_UNKNOWN if not counted
  uint8_t reserved[2];
};

struct TimePacket {       // 6 bytes, written by the phone on every connection
  uint32_t unixTime;
  int16_t utcOffsetMin;
};

struct ConfigPacket {     // 24 bytes
  uint8_t doseHour;       // 0-23, DOSE_HOUR_UNSET until the phone writes one
  uint8_t doseMinute;     // 0-59
  uint8_t alarmMinutes;   // how long the reminder rings, ALARM_MIN_MIN-ALARM_MIN_MAX
  uint8_t protocolVersion;// read-only: PROTOCOL_VERSION
  uint8_t earlyMinutes;   // the dose window opens this long before the dose time (0-255): from then
                          // on the box gives that day's pouch, and once it is taken, no reminder
  char deviceName[NAME_BYTES]; // read-only: "Kotak-XXXX", zero-padded
};
#pragma pack(pop)

static_assert(sizeof(StatusPacket) == STATUS_SIZE, "STATUS size");
static_assert(sizeof(EventPacket) == EVENT_SIZE, "EVENT size");
static_assert(sizeof(TimePacket) == TIME_SIZE, "TIME size");
static_assert(sizeof(ConfigPacket) == CONFIG_SIZE, "CONFIG size");
