// Pouch dispenser firmware (PRD section 5, hardware/dispenser): ESP32 DevKit.
//
// Gives one pouch a day after the patient's fingerprint (READY), a hand under the sensor
// (DISPENSING: the roller runs until one pouch has broken and cleared the IR beam, or JAM after
// MOTOR_TIMEOUT_MS), and records the dose when the pouch is lifted off the tray (DOSE_TAKEN), with
// the clock the phone sets (PRD F1, F3). Keeps events in flash until the phone ACKs them (F2), rings
// at the dose time until the pouch is taken (F4), answers FIND, TEST, DEMO_ALARM and STOP_ALARM
// (F5) and reports its state, pouches left and power in STATUS (F6). BLE protocol v3, see
// PROTOCOL.md. The app's simulated box (kotak/KotakSimulasi.kt) follows the same rules and its unit
// tests (KotakSimulasiTest) describe what this sketch should do.
//
// The fingerprint sensor and the hand sensor have no driver yet: the serial bench commands stand
// in for them ("jari", "tangan"; "bantuan" lists them all). Pins and options: config.h.

#include <sys/time.h>
#include <time.h>

#include "ble_link.h"
#include "ble_protocol.h"
#include "config.h"
#include "hardware.h"
#include "storage.h"

#if LOG_SERIAL
#define LOG(...) Serial.printf(__VA_ARGS__)
#else
#define LOG(...)
#endif

namespace {
bool clockSet = false;
int16_t utcOffsetMin = 0;

enum class Stage : uint8_t { Idle, Ready, Dispensing, OnTray, Jam };
Stage stage = Stage::Idle;
uint32_t stageAtMs = 0;
bool beamSeen = false;           // DISPENSING: the pouch has broken the beam
bool trayHad = false;            // ON_TRAY: the tray sensor has seen the pouch
uint32_t onTrayUnix = 0;
bool benchPouchOut = false;      // bench "keluar": the beam as if a pouch went through
bool benchTaken = false;         // bench "ambil": the tray as if the pouch was lifted

bool alarmOn = false;
uint32_t alarmUntilMs = 0;
int32_t alarmDoneDay = -1;       // local day number the reminder already ran (or wasn't needed)
uint32_t findUntilMs = 0;

bool lowBatteryReported = false;
bool benchOnBattery = false;
StatusPacket lastStatus{};
uint32_t statusAt = 0;

uint32_t unixNow() { return clockSet ? (uint32_t)time(nullptr) : 0; }
int32_t localDay(uint32_t unix) { return (int32_t)((int64_t)unix + utcOffsetMin * 60) / 86400; }
bool onBattery() { return benchOnBattery || hw::onBattery(); }

uint32_t queueEvent(uint8_t type, uint16_t value = 0, bool duringAlarm = false) {
  uint8_t pct = hw::batteryPct(nullptr);
  uint32_t seq = storage::push(type, pct, unixNow(), value, duringAlarm, storage::pouches());
  LOG("event %lu type %u time %lu (%u waiting)\n", (unsigned long)seq, type, (unsigned long)unixNow(), storage::queued());
  return seq;
}

void showStage();

void startAlarm(uint32_t now, uint32_t forMs) {
  alarmOn = true;
  alarmUntilMs = now + forMs;
  showStage();
  LOG("reminder ringing for %lu s\n", (unsigned long)(forMs / 1000));
}

/** Unix time of today's dose (not the early window), or -1 before the clock and the dose time are set. */
int64_t doseTimeToday() {
  DoseSettings& d = storage::dose();
  if (!clockSet || d.hour == DOSE_HOUR_UNSET) return -1;
  int32_t day = localDay(unixNow());
  return (int64_t)day * 86400 + d.hour * 3600 + d.minute * 60 - utcOffsetMin * 60;
}

void stopAlarm() {
  if (!alarmOn) return;
  alarmOn = false;
  // Today's reminder counts as done only if the ringing reached the dose time. A demo alarm
  // (DEMO_ALARM) that ends earlier in the day must not silence the dose reminder later on.
  int64_t dose = doseTimeToday();
  if (dose >= 0 && (int64_t)unixNow() >= dose) alarmDoneDay = localDay(unixNow());
  showStage();
  LOG("reminder stopped\n");
}

/** Light and buzzer follow the stage (the reminder wins while nothing is happening). */
void showStage() {
  switch (stage) {
    case Stage::Ready:
    case Stage::Dispensing:
    case Stage::OnTray:
      hw::play(Pattern::Ready);
      break;
    case Stage::Jam:
      hw::play(Pattern::Fault);
      break;
    case Stage::Idle:
      hw::play(alarmOn ? Pattern::Alarm : Pattern::Off);
      break;
  }
}

void goTo(Stage s, uint32_t now) {
  stage = s;
  stageAtMs = now;
  hw::motor(s == Stage::Dispensing);
  showStage();
}

/** Start of today's dose window (Unix), or -1 before the clock and the dose time are set. */
int64_t windowStart() {
  DoseSettings& d = storage::dose();
  if (!clockSet || d.hour == DOSE_HOUR_UNSET) return -1;
  int32_t day = localDay(unixNow());
  return (int64_t)day * 86400 + d.hour * 3600 + d.minute * 60 - utcOffsetMin * 60 - d.earlyMinutes * 60;
}

/** Today's pouch is due: the reminder is ringing, or the window is open and nothing was taken in it. */
bool doseDue() {
  if (alarmOn) return true;
  int64_t start = windowStart();
  return start >= 0 && (int64_t)unixNow() >= start && (int64_t)storage::lastTaken() < start;
}

// --- Sensors ---------------------------------------------------------------------------------------

void fingerprint(bool match, uint32_t now) {
  if (!match) {
    LOG("fingerprint rejected\n");
    queueEvent(EVT_FP_REJECTED);
    return;
  }
  if ((stage != Stage::Idle && stage != Stage::Ready) || !doseDue()) {
    LOG("fingerprint accepted, but no pouch is due now\n");
    return;
  }
  goTo(Stage::Ready, now);
  LOG("fingerprint accepted: hold out a hand\n");
}

void hand(uint32_t now) {
  if (stage != Stage::Ready) return;
  if (storage::pouches() == 0) {
    LOG("cartridge empty\n");
    queueEvent(EVT_CARTRIDGE_EMPTY);
    hw::play(Pattern::Fault);
    return;
  }
  beamSeen = false;
  benchPouchOut = false;
  goTo(Stage::Dispensing, now);
  LOG("dispensing\n");
}

void refill(uint8_t n) {
  storage::setPouches(n);
  queueEvent(EVT_REFILLED, n);
  LOG("cartridge refilled: %u pouches\n", n);
}

void clearJam(uint32_t now) {
  if (stage != Stage::Jam) return;
  goTo(Stage::Ready, now);
  LOG("jam cleared: hold out a hand again\n");
}

/** The dispensing steps that follow from the sensors and timers. */
void checkDispenser(uint32_t now) {
  switch (stage) {
    case Stage::Ready:
      if (now - stageAtMs >= READY_MS) goTo(Stage::Idle, now);
      break;
    case Stage::Dispensing: {
      bool broken = hw::beamBroken() || benchPouchOut;
      if (broken) beamSeen = true;
      if (beamSeen && (!broken || benchPouchOut)) {  // broken and cleared: one pouch counted
        benchPouchOut = false;
        uint8_t n = storage::pouches();
        if (n != POUCHES_UNKNOWN && n > 0) storage::setPouches(n - 1);
        onTrayUnix = unixNow();
        trayHad = false;
        benchTaken = false;
        goTo(Stage::OnTray, now);
        LOG("pouch on the tray (%u left)\n", storage::pouches());
      } else if (now - stageAtMs >= MOTOR_TIMEOUT_MS) {
        queueEvent(EVT_JAM);
        goTo(Stage::Jam, now);
        LOG("JAM: no pouch through the beam\n");
      }
      break;
    }
    case Stage::OnTray: {
      if (hw::trayFull()) trayHad = true;
      bool lifted = benchTaken || (trayHad && !hw::trayFull());
      if (!lifted) break;
      bool during = alarmOn;
      stopAlarm();
      uint32_t t = unixNow();
      if (clockSet) storage::setLastTaken(t);
      uint32_t waited = clockSet && onTrayUnix ? t - onTrayUnix : 0;
      queueEvent(EVT_DOSE_TAKEN, waited > 0xFFFF ? 0xFFFF : waited, during);
      goTo(Stage::Idle, now);
      LOG("DOSE TAKEN\n");
      break;
    }
    default:
      break;
  }
}

void publishConfig() {
  ConfigPacket c{};
  DoseSettings& d = storage::dose();
  c.doseHour = d.hour;
  c.doseMinute = d.minute;
  c.alarmMinutes = d.alarmMinutes;
  c.protocolVersion = PROTOCOL_VERSION;
  c.earlyMinutes = d.earlyMinutes;
  strncpy(c.deviceName, ble::name(), NAME_BYTES);
  ble::publishConfig(c);
}

void handle(const BleMessage& m, uint32_t now) {
  switch (m.kind) {
    case BleMessage::TimeMsg: {
      timeval tv{(time_t)m.time.unixTime, 0};
      settimeofday(&tv, nullptr);
      utcOffsetMin = m.time.utcOffsetMin;
      clockSet = true;
      LOG("clock set: %lu, UTC%+d min\n", (unsigned long)m.time.unixTime, utcOffsetMin);
      break;
    }
    case BleMessage::ConfigMsg: {
      // Only the dose time, alarm length and early window are the phone's; name and version stay.
      DoseSettings& d = storage::dose();
      d.hour = m.config.doseHour <= 23 ? m.config.doseHour : DOSE_HOUR_UNSET;
      d.minute = m.config.doseMinute <= 59 ? m.config.doseMinute : 0;
      d.alarmMinutes = constrain(m.config.alarmMinutes, ALARM_MIN_MIN, ALARM_MIN_MAX);
      d.earlyMinutes = m.config.earlyMinutes;
      storage::saveDose();
      publishConfig();
      LOG("dose time %02u:%02u, alarm %u min, window opens %u min before\n", d.hour, d.minute, d.alarmMinutes, d.earlyMinutes);
      break;
    }
    case BleMessage::CommandMsg:
      LOG("command %u\n", m.command);
      switch (m.command) {
        case CMD_FIND:
          findUntilMs = now + FIND_MS;
          if (!alarmOn) hw::play(Pattern::Find);
          break;
        case CMD_TEST:
          queueEvent(EVT_TEST);
          if (!alarmOn) hw::play(Pattern::Ack);
          break;
        case CMD_DEMO_ALARM:
          startAlarm(now, storage::dose().alarmMinutes * 60000UL);
          break;
        case CMD_STOP_ALARM:
          stopAlarm();
          break;
      }
      break;
  }
}

/** F4: ring from the dose time for the alarm length, unless today's pouch was already taken. */
void checkReminder(uint32_t now) {
  if (alarmOn) {
    if ((int32_t)(now - alarmUntilMs) >= 0) stopAlarm();
    return;
  }
  DoseSettings& d = storage::dose();
  if (!clockSet || d.hour == DOSE_HOUR_UNSET) return;
  uint32_t unix = unixNow();
  int32_t day = localDay(unix);
  if (day == alarmDoneDay) return;
  int64_t start = (int64_t)day * 86400 + d.hour * 3600 + d.minute * 60 - utcOffsetMin * 60;
  int64_t end = start + d.alarmMinutes * 60;
  if (unix < start || unix >= end) return;
  if ((int64_t)storage::lastTaken() >= start - d.earlyMinutes * 60) {
    alarmDoneDay = day;  // already taken inside the dose window
    return;
  }
  startAlarm(now, (uint32_t)(end - unix) * 1000);
}

void checkButtons() {
  if (hw::complaintPressed()) {
    LOG("complaint button\n");
    queueEvent(EVT_COMPLAINT);
    hw::play(Pattern::Ack);
  }
}

void checkBattery() {
  uint8_t pct = hw::batteryPct(nullptr);
  if (pct == BATTERY_NONE) return;
  if (pct <= BATTERY_LOW_PCT && !lowBatteryReported) {
    queueEvent(EVT_LOW_BATTERY);
    lowBatteryReported = true;
  } else if (pct > BATTERY_LOW_PCT + 5) {
    lowBatteryReported = false;
  }
}

void publishStatus(uint32_t now) {
  StatusPacket s{};
  uint16_t mv = 0;
  switch (stage) {
    case Stage::Ready: s.state = STATE_READY; break;
    case Stage::Dispensing: s.state = STATE_DISPENSING; break;
    case Stage::OnTray: s.state = STATE_ON_TRAY; break;
    case Stage::Jam: s.state = STATE_JAM; break;
    case Stage::Idle:
      s.state = alarmOn ? STATE_ALARM : ((int32_t)(now - findUntilMs) < 0 ? STATE_FIND : STATE_IDLE);
      break;
  }
  s.batteryPct = hw::batteryPct(&mv);
  s.batteryMv = mv;
  s.pouchesLeft = storage::pouches();
  s.flags = (clockSet ? FLAG_CLOCK_SET : 0) |
            (s.batteryPct != BATTERY_NONE && s.batteryPct <= BATTERY_LOW_PCT ? FLAG_LOW_BATT : 0) |
            (storage::dose().hour != DOSE_HOUR_UNSET ? FLAG_CONFIG_SET : 0) |
            (onBattery() ? FLAG_ON_BATTERY : 0);
  s.pendingEvents = storage::queued();
  s.uptimeS = now / 1000;
  // Notify on a change (uptime alone isn't one) and every STATUS_EVERY_MS.
  bool changed = memcmp(&s, &lastStatus, offsetof(StatusPacket, uptimeS)) != 0;
  bool due = now - statusAt >= STATUS_EVERY_MS;
  ble::publishStatus(s, changed || due);
  if (changed || due) {
    lastStatus = s;
    statusAt = now;
  }
}

#if SERIAL_COMMANDS
const char* HELP =
    "commands: jari (patient's finger), jari lain (another finger), tangan (hand under the sensor),\n"
    "  keluar (a pouch through the beam), ambil (pouch lifted off the tray), bebas (jam cleared),\n"
    "  isi N (cartridge loaded with N pouches), keluhan, padam / listrik (USB power off / back)\n";

/** Bench commands on the serial port stand in for the sensors that aren't wired (config.h). */
void checkSerial(uint32_t now) {
  static char line[24];
  static uint8_t len = 0;
  while (Serial.available()) {
    char ch = (char)Serial.read();
    if (ch != '\n' && ch != '\r') {
      if (len < sizeof(line) - 1) line[len++] = ch;
      continue;
    }
    if (len == 0) continue;
    line[len] = 0;
    len = 0;
    if (!strcmp(line, "jari")) fingerprint(true, now);
    else if (!strcmp(line, "jari lain")) fingerprint(false, now);
    else if (!strcmp(line, "tangan")) hand(now);
    else if (!strcmp(line, "keluar")) benchPouchOut = stage == Stage::Dispensing;
    else if (!strcmp(line, "ambil")) benchTaken = stage == Stage::OnTray;
    else if (!strcmp(line, "bebas")) clearJam(now);
    else if (!strncmp(line, "isi ", 4)) refill((uint8_t)constrain(atoi(line + 4), 0, 254));
    else if (!strcmp(line, "keluhan")) { queueEvent(EVT_COMPLAINT); hw::play(Pattern::Ack); }
    else if (!strcmp(line, "padam")) benchOnBattery = true;
    else if (!strcmp(line, "listrik")) benchOnBattery = false;
    else LOG("%s", HELP);
  }
}
#endif
}  // namespace

void setup() {
#if LOG_SERIAL || SERIAL_COMMANDS
  Serial.begin(115200);
#endif
  hw::begin();
  storage::begin();
  ble::begin();
  publishConfig();
  queueEvent(EVT_BOX_ON);
  LOG("%s ready, protocol v%d, pouches %u, beam pin %d, tray pin %d, motor %s, buzzer pin %d, LED pin %d\n", ble::name(),
      PROTOCOL_VERSION, storage::pouches(), PIN_BEAM, PIN_TRAY, hw::motorFitted() ? "fitted" : "not fitted", PIN_BUZZER, PIN_LED);
#if SERIAL_COMMANDS
  LOG("%s", HELP);
#endif
}

void loop() {
  uint32_t now = millis();
  BleMessage m;
  while (ble::poll(m)) handle(m, now);
#if SERIAL_COMMANDS
  checkSerial(now);
#endif
  hw::update(now);
  checkButtons();
  checkDispenser(now);
  checkReminder(now);
  checkBattery();
  publishStatus(now);
  ble::deliver(now);
  delay(2);
}
