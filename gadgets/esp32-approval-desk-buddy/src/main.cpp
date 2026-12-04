/**
 * Mosen ESP32-S3 Approval Desk Buddy — Reference Firmware (Apache-2.0)
 * https://basion.wang/mosen/
 *
 * Connects outbound over WSS to your Mosen workspace, animates Mosen's signature eyes,
 * displays live approval prompts, and turns a mechanical key switch into a tactile
 * Tap-to-Approve / Hold-to-Reject physical controller.
 */

#include <Arduino.h>
#include <WiFi.h>
#include <WebSocketsClient.h>
#include <ArduinoJson.h>
#include <LovyanGFX.hpp>
#include "mosen_eyes.h"

#ifndef WIFI_SSID
#define WIFI_SSID "REPLACE_WITH_WIFI_SSID"
#endif

#ifndef WIFI_PASS
#define WIFI_PASS "REPLACE_WITH_WIFI_PASSWORD"
#endif

#ifndef MOSEN_HOST
#define MOSEN_HOST "app.hermespet.cc"
#endif

#ifndef MOSEN_DEVICE_TOKEN
#define MOSEN_DEVICE_TOKEN "REPLACE_WITH_SCOPED_DEVICE_TOKEN"
#endif

static constexpr int PIN_APPROVE_BTN    = 14;
static constexpr uint32_t SHORT_TAP_MS  = 50;
static constexpr uint32_t LONG_HOLD_MS  = 1200;

class DeskDisplay : public lgfx::LGFX_Device {
  lgfx::Panel_ST7789 _panel;
  lgfx::Bus_SPI _bus;
  lgfx::Light_PWM _light;

public:
  DeskDisplay() {
    auto busCfg = _bus.config();
    busCfg.spi_host = SPI2_HOST;
    busCfg.freq_write = 40000000;
    busCfg.pin_sclk = 6;
    busCfg.pin_mosi = 7;
    busCfg.pin_miso = -1;
    busCfg.pin_dc   = 4;
    _bus.config(busCfg);
    _panel.setBus(&_bus);

    auto panelCfg = _panel.config();
    panelCfg.pin_cs   = 5;
    panelCfg.pin_rst  = 8;
    panelCfg.panel_width  = 240;
    panelCfg.panel_height = 280;
    panelCfg.offset_y     = 20;
    panelCfg.invert       = true;
    _panel.config(panelCfg);

    auto lightCfg = _light.config();
    lightCfg.pin_bl = 15;
    _light.config(lightCfg);
    _panel.setLight(&_light);
    setPanel(&_panel);
  }
};

static DeskDisplay display;
static lgfx::LGFX_Sprite sprite(&display);
static WebSocketsClient wsClient;

static CompanionMood currentMood = CompanionMood::Idle;
static String activeApprovalId   = "";
static String activeBotName      = "Mosen Partner";
static String activeSummary      = "Ready on your desk";
static uint32_t buttonDownAt     = 0;
static bool holdHandled          = false;

static void sendApprovalDecision(const char* decision) {
  if (activeApprovalId.isEmpty()) return;
  JsonDocument doc;
  doc["type"]       = "approval-decision";
  doc["approvalId"] = activeApprovalId;
  doc["decision"]   = decision;
  String payload;
  serializeJson(doc, payload);
  wsClient.sendTXT(payload);

  currentMood      = (strcmp(decision, "approve") == 0) ? CompanionMood::Done : CompanionMood::Idle;
  activeSummary    = (strcmp(decision, "approve") == 0) ? "Approved via Desk Key" : "Rejected via Desk Key";
  activeApprovalId = "";
}

static void onWsEvent(WStype_t type, uint8_t* payload, size_t length) {
  if (type != WStype_TEXT) return;
  JsonDocument doc;
  if (deserializeJson(doc, payload, length)) return;

  const char* msgType = doc["type"] | "";
  if (strcmp(msgType, "companion-state") == 0) {
    const char* state = doc["state"] | "idle";
    if (strcmp(state, "approval-pending") == 0) {
      currentMood      = CompanionMood::ApprovalPending;
      activeApprovalId = doc["approval"]["approvalId"] | "";
      activeBotName    = doc["approval"]["botName"] | "Mosen Partner";
      activeSummary    = doc["approval"]["summary"] | "Action requires confirmation";
    } else if (strcmp(state, "thinking") == 0) {
      currentMood      = CompanionMood::Thinking;
      activeApprovalId = "";
      activeSummary    = "Working in background...";
    } else {
      currentMood      = CompanionMood::Idle;
      activeApprovalId = "";
      activeSummary    = "Connected · Standing by";
    }
  }
}

static void renderFrame() {
  const uint32_t now = millis();
  const bool blinking = (now % 4200) < 130;
  const int gazeX = (currentMood == CompanionMood::Thinking) ? ((now / 500) % 2 == 0 ? -4 : 4) : 0;

  sprite.fillScreen(COLOR_BG_DARK);
  drawMosenFace(sprite, 120, 96, currentMood, blinking, gazeX);

  sprite.setTextDatum(textdatum_t::top_center);
  sprite.setTextColor(currentMood == CompanionMood::ApprovalPending ? COLOR_AMBER_RING : 0x94A3B8);
  sprite.drawString(activeBotName, 120, 174, &fonts::Font2);

  sprite.setTextColor(0xF8FAFC);
  sprite.drawString(activeSummary.substring(0, 28), 120, 198, &fonts::Font2);

  if (currentMood == CompanionMood::ApprovalPending) {
    sprite.fillRoundRect(24, 232, 192, 30, 8, COLOR_COBALT_BADGE);
    sprite.setTextColor(0xFFFFFF);
    sprite.drawString("TAP: ALLOW  |  HOLD: DENY", 120, 239, &fonts::Font2);
  }
  sprite.pushSprite(0, 0);
}

void setup() {
  Serial.begin(115200);
  pinMode(PIN_APPROVE_BTN, INPUT_PULLUP);

  display.init();
  display.setBrightness(200);
  sprite.createSprite(240, 280);

  WiFi.mode(WIFI_STA);
  WiFi.begin(WIFI_SSID, WIFI_PASS);
  while (WiFi.status() != WL_CONNECTED) {
    delay(250);
  }

  String authHeader = String("Authorization: Bearer ") + MOSEN_DEVICE_TOKEN;
  wsClient.setExtraHeaders(authHeader.c_str());
  wsClient.beginSSL(MOSEN_HOST, 443, "/api/v1/user-device/connect");
  wsClient.onEvent(onWsEvent);
  wsClient.setReconnectInterval(3000);
}

void loop() {
  wsClient.loop();

  const bool pressed = (digitalRead(PIN_APPROVE_BTN) == LOW);
  const uint32_t now = millis();

  if (pressed && buttonDownAt == 0) {
    buttonDownAt = now;
    holdHandled  = false;
  } else if (pressed && !holdHandled && (now - buttonDownAt >= LONG_HOLD_MS)) {
    holdHandled = true;
    sendApprovalDecision("reject");
  } else if (!pressed && buttonDownAt > 0) {
    const uint32_t heldMs = now - buttonDownAt;
    if (!holdHandled && heldMs >= SHORT_TAP_MS) {
      sendApprovalDecision("approve");
    }
    buttonDownAt = 0;
  }

  static uint32_t lastDraw = 0;
  if (now - lastDraw >= 33) {
    lastDraw = now;
    renderFrame();
  }
}
