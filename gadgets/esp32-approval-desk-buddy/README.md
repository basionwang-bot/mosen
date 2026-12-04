# ESP32-S3 Approval Desk Buddy

Turn an off-the-shelf **ESP32-S3 display board** and a **single mechanical keyboard switch** into a tactile physical companion for your Mosen AI partners ([basion.wang/mosen](https://basion.wang/mosen/)).

- **Idle & Working Presence**: Renders Mosen's signature **Sunlit Cobalt Blue (`#0F62FE`)** squircle face with expressive horizontal white eyes at 30 FPS while your partner researches or runs routines in the background.
- **Physical Human-in-the-Loop**: Whenever a partner pauses on an `Ask` or `Auto` approval card (for example `git push origin main` or sending an external email), the screen wakes up with the exact tool summary:
  - **Single Tap** (`< 600 ms`) → **Approve** and continue immediately.
  - **Long Hold** (`>= 1200 ms`) → **Reject** safely.

---

## Bill of Materials (~¥59 RMB / USD 9)

| Part                   | Recommended Module                                                       | Notes                                                            |
| :--------------------- | :----------------------------------------------------------------------- | :--------------------------------------------------------------- |
| **MCU + Display**      | Waveshare / LilyGO `ESP32-S3-LCD-1.69` (240×280 ST7789 IPS)              | Built-in USB-C, Wi-Fi, and crisp rounded-corner IPS screen       |
| **Approve Switch**     | 1× Tactile / Clicky Mechanical Key Switch (Kailh Box White or Cherry MX) | Wired between `GPIO 0` (or `GPIO 14`) and `GND` (`INPUT_PULLUP`) |
| **Optional Enclosure** | 3D-printed angled desk dock (`25°` tilt)                                 | Fits standard 1u MX switch keycap on top                         |

## Pinout Default (`src/main.cpp`)

| Signal                            | ESP32-S3 GPIO                              |
| :-------------------------------- | :----------------------------------------- |
| ST7789 `SCLK` / `MOSI`            | `GPIO 6` / `GPIO 7`                        |
| ST7789 `DC` / `CS` / `RST` / `BL` | `GPIO 4` / `GPIO 5` / `GPIO 8` / `GPIO 15` |
| Mechanical Approve Switch         | `GPIO 14` (active-low to `GND`)            |

## Build & Flash (PlatformIO)

1. Install [PlatformIO](https://platformio.org/) (`pio`).
2. Copy credentials into build flags or `src/main.cpp` locally (never commit Wi-Fi passwords or device tokens):

   ```bash
   export WIFI_SSID="YourStudioWiFi"
   export WIFI_PASS="replace-me"
   export MOSEN_DEVICE_TOKEN="msn_dev_replace_me"
   ```
3. Compile and flash over USB-C:

   ```bash
   pio run -t upload -t monitor
   ```
