# obd2dash

A live dashboard for a **BMW E87 118d (N47)**, a **Nissan Qashqai J10 1.5 dCi (K9K)** and a **Dacia Duster II 1.0 TCe LPG (H4D)**, running in the browser and talking to the car through an ELM327 OBD-II adapter.

**Open it:** https://jmfreitas.github.io/obd2dash/

## Which car

Pick your car in **Settings (⚙)**. Each car is a **profile**: how to address its modules, which modules to scan, and its engine-module DPF identifiers with their scales. Connection, standard OBD gauges, the chart, CSV and the Android app are shared.

- **BMW E87 118d · N47 (2.0 diesel), 2007–2011** — BMW D-CAN addressing (E-series from 03/2007). N47 DPF identifiers with scales estimated from real readings.
- **Nissan Qashqai J10 1.5 dCi · K9K, 2007–2013** — ordinary diagnostic CAN ids (engine 7E0 → 7E8). Renault K9K DPF identifiers with Renault's own scales: soot mass, DPF Δ pressure, temperatures, successful/failed regenerations, distance since the last one, oil dilution, and the engine's *combustion mode*, which says directly when it is regenerating. Many early Euro 4 engines (K9K 282, 106 hp) have no DPF: **Check adapter** tells you whether yours reports one.
- **Dacia Duster II 1.0 TCe LPG · H4D, 2021** — petrol/LPG profile: which fuel is burning, fuel trims per fuel, turbo pressure, misfires, lambda. The engine-module identifiers come from [OBDb](https://github.com/OBDb) (CC BY-SA 4.0), seen on the sister 0.9 TCe; **not yet confirmed on this engine**. *Find this car's LPG signal* compares a snapshot on petrol with one on LPG.

Standard OBD gauges work on most cars.

## What it shows

The page opens on the **Drive view**: a small top bar (status, **Connect**, ◐ theme, ⚙ settings) and a grid of widgets.

- **Widgets** for speed, RPM, DPF regeneration (diesels) or the fuel burning now (Duster), the car's own engine-module values (soot, back pressure, LPG pressure…) and every standard sensor the car reports. Each shows **▼ min · ▲ max for the trip**; **New trip** in Settings starts over.
- **Labels** instead of pages: tap the chips above the grid (Speed, Engine, Temperatures, Turbo, Exhaust, DPF regen, Fuel / LPG, Electrical; several at once, or All). The choice is kept per car.
- **Dynamic or fixed order**: in dynamic order, what changes most moves to the front every few seconds. Double-tap a widget to pin it first.
- **Colour by change**: a widget glows more the more its value moves. Warnings stay orange / red.
- **7 colour themes** (Dark, Light, BMW-inspired, Duster-inspired, Offroad, Night red, High contrast); ◐ cycles through them.
- **Alarm bar**: orange / red limits, fault codes (read on connect and every 5 minutes, and by every module scan) and a lost connection stay at the top until they clear. ✕ hides one until it clears and comes back, or gets worse.
- **Normal ranges** per widget and car (coolant, oil, intake air, ECU voltage, fuel trims, idle RPM), checked only when it makes sense (engine warm, idling…). Outside its range a widget shows ⚠ with the time it started.
- **Alarms this trip** at the bottom: every alarm and out-of-normal event with start, end and values; Copy, and in the report.

**Debug view** (in Settings) adds every panel underneath, as before:

- Speed and RPM gauges, a 60-second trend, and tiles for every sensor
- **DPF panel**: regeneration status, the signals behind it, soot and ash mass, back pressure and status changes over time; for the BMW, the after-cleaning assistant
- Standard OBD fault codes, and a module scan with each module's own fault codes
- **Expert panel**: adapter check, raw console (read-only requests only), identifier sweep
- Trip log with CSV export, **Copy report for Claude**, and copy buttons on every output box

Preferences (theme, labels, order, debug view) are kept on the device. Planned work: see [ROADMAP.md](ROADMAP.md).

## What you need

- **An ELM327 adapter that really implements its commands.** BMW module access needs `ATSH`, `ATCAF0`, `ATCRA` and ideally `ATCEA`. Many cheap "v2.1" clones reply OK to these without doing them; ones built on a **PIC18F25K80** chip (v1.5) or a vLinker/OBDLink work. Use **Check adapter** to find out.
- **A browser:** Chrome or Edge (Windows, Mac, Linux), or Chrome 137+ on Android. iPhone isn't supported.

### Which way to connect

Browsers can talk to Bluetooth and USB adapters, but **not to Wi-Fi adapters**: those use a raw TCP connection that web pages are not allowed to open. So with a Wi-Fi adapter you need something in between:

| Adapter | Android phone | Windows / Mac / Linux |
|---|---|---|
| **Wi-Fi** | the **Android app** (bridge built in) — recommended; or the web page plus the bridge in Termux | the web page plus the **bridge** (`bmwdash-bridge.bat` or `bmwdash_bridge.py`) |
| **Bluetooth LE** | the web page or the installed web app (PWA) in Chrome | the web page in Chrome / Edge |
| **Classic Bluetooth / USB** | the web page in Chrome 137 or newer, **Connect Serial / Classic BT** | the web page in Chrome / Edge, **Connect Serial / Classic BT** |

The installed web app (PWA) alone can't reach a Wi-Fi adapter; the Android app can't use Bluetooth adapters.

Try **Demo** (in Settings) first to see everything working with simulated data. The connection buttons are all in **Settings (⚙)**; after the first time, **Connect** in the top bar reuses the last one.

### Bluetooth or USB adapters

- Windows, Mac, Linux: pair a classic-Bluetooth adapter in system settings first, then use **Connect Serial / Classic BT**. Bluetooth LE adapters: **Connect Bluetooth LE**.
- Android: same buttons (Chrome 137 or newer).

### Wi-Fi adapters

Browsers can't open the raw TCP connection Wi-Fi adapters use, so a small **bridge** runs on the same device and relays between the page and the adapter. It finds the adapter on the Wi-Fi network by itself, needs no internet, and only accepts connections from that device.

1. Download this repository (Code → Download ZIP) while you still have internet, and unzip it.
2. Plug the adapter in, turn the ignition on, and connect the laptop/phone to the adapter's Wi-Fi network (often called `WiFi_OBDII`, no password). If Windows warns "no internet", stay connected anyway.
3. Start the bridge:
   - **Windows** (nothing to install): double-click `bmwdash-bridge.bat` and keep its window open.
   - **Mac / Linux / Windows with Python:** `python3 bmwdash_bridge.py`
   - **Android:** install [Termux](https://f-droid.org/packages/com.termux/), run `pkg install python` once while online, then `python bmwdash_bridge.py` from the unzipped folder.
4. Open `index.html` from the folder (or `http://localhost:8765/`, which the bridge also serves) and press **Connect Wi-Fi** in Settings.

Leave the address box on `auto`, or type the adapter's address if you know it (most use `192.168.0.10:35000`). Both bridges accept `--adapter` / `-Adapter` to fix the address and `--port` / `-Port` to change the local port (default 8765).

### Web app (PWA)

Open https://jmfreitas.github.io/obd2dash/ in Chrome and choose **Install app** (or **Add to Home screen**). The installed app works **offline** — handy in the car, where there's usually no internet — and updates itself: when the phone has internet it fetches the newest dashboard in the background and shows a **Reload now** bar. The app line in Settings shows the version and has **Check for updates**. Bluetooth adapters work from the web app; Wi-Fi adapters need the bridge or the Android app.

### Android app (Wi-Fi adapters)

The easiest way on an Android phone: an app with the dashboard and the Wi-Fi bridge built in. Nothing else to install, and it works without internet.

1. On the phone, open **[Releases → android-latest](https://github.com/jmfreitas/obd2dash/releases/tag/android-latest)**, download `obd2dash.apk` and open it. Allow your browser to install apps when Android asks. New versions install over the old one.
2. In the car: plug the adapter in, turn the ignition on, connect the phone to the adapter's Wi-Fi (answer "keep connection" if Android warns there's no internet).
3. Open **obd2dash** and press **Connect Wi-Fi** in Settings (then **Connect** in the top bar next time).

The app sends adapter traffic over Wi-Fi even when mobile data is on, keeps the screen on and saves trip logs (CSV) to Downloads. Whenever the phone has internet it fetches newer dashboard versions from GitHub Pages (applied at once if you're not connected to a car) and offers new app builds for download; the app line in Settings shows the versions and has **Check for updates**. Bluetooth adapters aren't supported in the app; use Chrome for those.

## Notes and safety

- Module requests are limited to read services; anything that writes, codes or resets is blocked. The only write actions are **Clear codes** for standard OBD and **Clear engine-module faults**, which both ask first. Resetting learnt DPF values or forcing a regeneration is deliberately not offered.
- The N47 DPF identifiers come from community research; BMW doesn't publish their scaling, so those values are shown raw.
- Don't operate the dashboard while driving. Alarms and normal ranges are aids, not a replacement for the car's own warning lights.

## Development

The dashboard is a single file, `index.html`, with no build step. The Wi-Fi bridge comes in two equivalent versions: `bmwdash_bridge.py` (Python 3.8+, standard library only) and `bmwdash-bridge.ps1` (built-in Windows PowerShell, started by `bmwdash-bridge.bat`). Pushing to `main` publishes it to GitHub Pages via `.github/workflows/pages.yml`, and builds the Android app via `.github/workflows/android.yml` (published as the `android-latest` release). The app lives in `android/`: a WebView plus `BridgeServer.java`, the same bridge in Java; it packs the repository's `index.html` at build time.

## License

GPL-3.0, see [LICENSE](LICENSE).
