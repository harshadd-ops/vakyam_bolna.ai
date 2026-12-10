# Adaptive Sensor Safeguards Architecture

Vakyam runs continuous computer vision (`30 FPS` CameraX + ML Kit contours + OpenCV matching) and bursts of on-device LLM inference while mounted on wheelchairs or bedside stands for 8–14 hours/day. `SensorHealthController` (`com.demo.opencv.sensors`) runs on the main looper—independent of the throttled camera pipeline—to protect hardware thermals, battery safety, ambient legibility, low-light accuracy, and eye comfort.

---

## Architecture Overview

```
MainActivity (lifecycle + CameraX analyzer)
 └─ SensorHealthController
     ├─ ThermalMonitor + ThermalPolicy + FrameRateGovernor
     ├─ BatteryThermalMonitor + BatteryHeatGuard
     ├─ AmbientColorMonitor + WarmTintPolicy
     ├─ LowLightPolicy (camera/lux ring light)
     └─ BlinkRateMonitor + RestController
```

---

## Safeguard Subsystems

### 1. Thermal-Adaptive Frame Governor (`ThermalPolicy`, `FrameRateGovernor`)
Because unprivileged Android apps cannot read raw CPU die thermistors consistently across OEMs, Vakyam uses `PowerManager` thermal status (API 29+) and thermal headroom forecasts (API 30+) combined with battery temperature:

| Tier | Trigger Conditions | Frame Target | Pipeline Behaviour |
|---|---|---|---|
| `FULL` | Nominal thermal status | `30 fps` | Full CameraX → ML Kit → OpenCV + Gemma 4 E2B |
| `BALANCED` | Light/moderate thermal pressure or `≥ 41 °C` battery | `24 fps` | Smooth pacing; preserves dwell & saccade detection |
| `POWER_SAVER` | Severe thermal status / headroom approaching `1.0` / `≥ 44 °C` battery | `20 fps` (floor `10 fps`) | Defers local Gemma inference to deterministic `fallbackSentence()` so typing remains cool and responsive |

A `10 fps` hard floor preserves `BallisticGestureDetector` saccade windows (`> 200 ms` baseline reset guard).

### 2. Bedside Charging-Heat Guard (`BatteryThermalMonitor`, `BatteryHeatGuard`)
Mounted AAC phones often stay plugged into fast chargers near bedding. `BatteryThermalMonitor` listens to sticky `ACTION_BATTERY_CHANGED` broadcasts for pack thermistor tenths-of-°C and `EXTRA_PLUGGED` status:

| State | Entry / Exit Hysteresis | Action |
|---|---|---|
| `NORMAL` | Below thresholds | Normal operation |
| `WARM` | **Plugged** and `≥ 42 °C` (clears `≤ 40 °C`) | Soft chime + amber status banner (*check charger airflow*) |
| `HOT` | **Plugged** and `≥ 45 °C` (`≤ 43 °C`), or **unplugged** `≥ 48 °C` (`≤ 46 °C`) | Alarm-stream alert chime (`30 s` cadence), spoken caregiver unplug alert, forces `POWER_SAVER` |

Removing the charger while in `HOT` immediately clears the charging-heat warning once temperature drops below the unplugged threshold.

### 3. Low-Light Ring Light (`LowLightPolicy`)
In dim bedrooms or ICU wards, `LowLightPolicy` engages a high-luminance edge ring overlay whenever ambient light stays below `3 lux` for a sustained `3 s` hold:

- **Self-lux compensation:** Subtracts the estimated ambient contribution of the screen's own bright ring so the ring light never cancels itself in a dark room.
- Disengages cleanly when bright ambient lighting returns.

### 4. Ambient Color-Temperature Tint (`AmbientColorMonitor`, `WarmTintPolicy`)
Reads hardware color-temperature sensors (where present on the device, such as `android.sensor.light_cct`) and applies perceptual **mired-space (`10⁶ / K`) EMA smoothing** (`α = 0.2`) to drive a touch-passthrough amber overlay (`WarmTintPolicy`):

- `≥ 5000 K` (daylight / cool ward lighting): `0.00` alpha (neutral)
- `≤ 2700 K` (warm bedside lamp): up to `0.14` alpha (softens glare without reducing contrast or affecting camera vision frames)
- Repaints only when alpha delta reaches `≥ 0.01` to prevent flicker.

### 5. Blink-Rate & Eye-Rest Monitor (`BlinkRateMonitor`, `RestController`)
Tracks spontaneous blink cadence and prolonged eye absence/closure:

- Gently reminds the user (*"Rest your eyes"*) if blink cadence falls below `6 blinks/min` during extended typing.
- Automatically transitions to a dimmed rest overlay (`RestController` + `RestOverlay`) after `1 min` of sustained closed/absent eyes so the patient can sleep undisturbed.

---

## Runtime Telemetry Verification Hooks

All thresholds can be exercised deterministically via ADB without physical stress:

```bash
adb shell am broadcast -a com.vakyam.debug.SENSOR --ef cct 2700
adb shell cmd thermalservice override-status 3
adb shell dumpsys battery set temp 460
adb shell cmd thermalservice reset && adb shell dumpsys battery reset
```

Full implementation modules live in [`app/src/main/java/com/demo/opencv/sensors/`](../../app/src/main/java/com/demo/opencv/sensors) and [`app/src/main/java/com/demo/opencv/rest/`](../../app/src/main/java/com/demo/opencv/rest).
