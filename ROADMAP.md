# obd2dash roadmap

Updated 27 December 2026. Visual board: https://claude.ai/artifact/WDm3cQFjXSNS5gcUvgzvEe

## Done

| Phase | What | Notes |
|---|---|---|
| A | One list for every widget; **trip min / max** on each | kept if the page reloads; **New trip** starts over; in the report |
| B | **Drive view**: small top bar (Connect, ◐ theme, ⚙), Settings drawer for car and connection, **Debug view** with every earlier panel | Connect reuses the last connection method |
| C | **Labels** (Speed, Engine, Temperatures, Turbo, Exhaust, DPF regen, Fuel / LPG, Electrical), several at once, kept per car; **7 colour themes** | defaults: BMW Speed + Engine + DPF regen · Qashqai + Temperatures · Duster + Fuel / LPG |
| D | **Colour by change** (warnings keep orange / red); **dynamic order**, always on, also while driving | re-sorts every 5 s in coarse steps, animated; double-tap pins a widget first |
| G | **Alarm bar** on top + **Alarms this trip** list at the bottom | limits, fault codes (on connect, every 5 min, module scans), lost connection; ✕ hides until it clears and comes back, or gets worse |
| H | **Normal ranges** per widget and car, with ⚠ and start time on the widget | starting values only, checked when it makes sense (engine warm, idling, moving); listed, not in the alarm bar |

Decisions behind G and H: out-of-normal shows on the widget and in the list only; Hide lasts until the alarm clears and comes back; ranges are a min–max band, from starting values per car.

### Starting normal ranges

| Widget | Range | Checked when |
|---|---|---|
| Coolant | 80–105 °C (BMW 80–110) | engine warm (coolant ≥ 70 °C for 2 min) |
| Oil temperature | 80–125 °C | engine warm |
| Intake air | −30–60 °C | moving |
| ECU voltage | 12.6–14.8 V | engine running |
| Short / long fuel trim | −10…+10 % | engine warm |
| Idle RPM | BMW 650–1000 · Qashqai 700–1000 · Duster 700–1100 | idling (standing, < 1300 rpm, 5 s) |

These are starting points, to be tuned with real readings from each car.

## Next

- Try the Drive view, alarms and normal ranges in all three cars; widen the ranges that raise false alarms.
- Car tests already pending: Duster (fault codes P158B / P1316, LPG and petrol trims), Qashqai (Check adapter + Scan), BMW after the DPF cleaning (after-cleaning assistant, Clear engine-module faults).

## Backlog

- **Edit normal min / max in Settings.** The page already reads `obdNormals_<car>` from local storage over the starting values; the editing screen is missing.
- **Learn normal ranges from past trips** (percentiles per condition, only after enough data).
- **Limits on how fast a value changes** (e.g. temperature rising faster than X °C per minute).
- **BMW back-pressure normal range**, once there are reference readings with the cleaned DPF.
- Sound or vibration for alarms (not requested; weigh against distraction).

## On standby: Android Auto (phases E and F)

- **E · Test**: a minimal car-screen app with six values (speed, rpm, coolant, DPF status, back pressure, soot), tested in the Desktop Head Unit and in the car.
- **F · Full version**, only if E works: labels and alerts on the car screen.

Why it's on standby:
- Android Auto doesn't show web pages or the app's WebView; apps use the Car App Library's fixed screen templates (grids, lists, text), so no gauges or charts.
- Allowed app categories are navigation, points of interest, IoT, calls and weather; there is no car-diagnostics category.
- Apps built with the Car App Library don't appear from "unknown sources", so testing in the car needs a Google Play developer account and an internal test track.
- The OBD logic runs in JavaScript in the WebView, which may pause with the phone locked; it would need a foreground service or native OBD code.
