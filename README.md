# AEROSTRIKE — Tactical Multi-Platform 3D Drone Simulator (Android)

Native Android 3D unmanned-platform simulator built with **Kotlin**, **OpenGL ES 3.0 (GLSL ES 3.00 PBR)**, **Jetpack Compose (Material 3)**, **multi-part `.obj` models**, **real PBR/normal-mapped textures** (including CC0 Poly Haven assets), **SoundPool 44.1 kHz WAV SFX + real-time `AudioTrack` synthesis**, and **Android `VibrationEffect` haptics**.

## Direct APK Download (`v2.0.0`)
- **Android 8.0+ (OpenGL ES 3.0, ~18 MB signed debug APK):** [Download AEROSTRIKE-v2.0.0-debug.apk](https://github.com/nextgenixsupport/Aerostrike/raw/apk-download/AEROSTRIKE-v2.0.0-debug.apk)

## What's New in `v2.0.0`
- **5 Distinct Unmanned Platforms (Individual Physics, Models, VFX & Audio):**
  - **Multirotor (`RQ-7 Kestrel` Quad / `MQ-12 Talon` Hex):** 6-DOF quaternion PID, Ground Effect, Vortex Ring State, rotor downwash rings
  - **VTOL Tilt-Rotor (`XV-14 Osprey`):** Continuous nacelle transition (`0° → 88°`) blending vertical rotor thrust into wing-borne aerodynamic lift
  - **Fixed-Wing Strike UCAV (`MQ-9X Reaper`):** Dynamic-pressure lift/drag polar, stall curve & warning, bank-to-turn coordination, contrails & jet exhaust
  - **Naval Surface Drone (`MSV-4 Corsair` USV):** 4-point Gerstner wave buoyancy, keel lateral grip, hull rocking/heeling, Kelvin foam wake & bow spray
  - **Land-Based Combat Drone (`UGV-8 Badger`):** 4-corner terrain heightmap suspension, skid steering, independent rotating cannon turret & mortar arc CCIP
- **PBR Graphics, Reflections & Clouds:** 23 packed textures/normal maps/sprites (CC0 Poly Haven `concrete_wall_008` + bespoke desert sand, sandstone mesa, alpine rock, snow, turf, asphalt, glass skyscraper facade, riveted carbon armor, helipad), Schlick Fresnel sky/cloud reflections, dual-layer volumetric clouds with Mie silver lining, scrolling ocean capillary ripples, exponential valley height fog, and additive fire/smoke/shockwave RGBA sprites.
- **Hybrid Audio & Haptics:** 10 studio-synthesized 44.1 kHz WAV SFX played via `SoundPool`, 5 per-platform `AudioTrack` propulsion synthesizers, and `VibrationEffect` tactile waveforms (gun ticks, cannon recoil, explosion rumble, ARM double-click, stall/VRS buffet).

## Core Features
- **4 Procedural Biomes:** Coast, Desert, City, Mountain
- **Weather & Time-of-Day:** Clear, Overcast/Fog, Rain, Storm (lightning + thunder), Sandstorm, Snow/Blizzard + Dawn / Noon / Golden Hour / Dusk / Night
- **Modes:** 6 Training Drills, 8 Tactical Missions (persisted 1–3★ ratings & debrief), and live Open World Sandbox drawer
- **Optics & HUD:** Chase / FPV / Bomb Cam, EO Daylight / FLIR White-Hot / FLIR Black-Hot / NVG, MIL-STD-1472H dual-layer stroked HUD (4 themes, WCAG AA/AAA palette, `tnum` numerals)
- **Settings:** 6 categories (Flight & Controls, Graphics, HUD & Accessibility, Audio, Simulation, Data & Diagnostics) with JSON export/import

## Build & Run
```bash
gradle :app:testDebugUnitTest :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
See [CREDITS.md](CREDITS.md) for asset attribution.
