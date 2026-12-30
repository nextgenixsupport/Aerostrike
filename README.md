# AEROSTRIKE — Tactical Multi-Platform 3D Drone Simulator (Android)

Native Android 3D unmanned-platform simulator built with **Kotlin**, **OpenGL ES 3.0 (GLSL ES 3.00 PBR)**, **Jetpack Compose (Material 3)**, **22 CC0 1.0 PBR 3D models**, **12 photographic Poly Haven CC0 PBR terrain/architecture map sets**, **6 360° equirectangular pure-sky HDRI panoramas**, **SoundPool 44.1 kHz WAV SFX + real-time `AudioTrack` synthesis**, and **Android `VibrationEffect` haptics**.

## Direct APK Download (`v3.0.0`)
- **Android 8.0+ (OpenGL ES 3.0 signed debug APK):** [Download AEROSTRIKE-v3.0.0-debug.apk](https://github.com/nextgenixsupport/Aerostrike/raw/apk-download/AEROSTRIKE-v3.0.0-debug.apk)

## What's New in `v3.0.0` — Photorealistic CC0 Assets & PBR Pipeline
- **22 Real CC0 1.0 PBR 3D Models (Mint.gg → compact binary `.a3m`):** Replaced procedural `.obj` meshes with real glTF 2.0 PBR models (each with its own diffuse, tangent-space normal, and ORM AO/Roughness/Metallic maps): quadcopter, attack helicopter, tiltrotor VTOL, surveillance fixed-wing UAV, stealth interceptor, fighter wingman, patrol boat, battleship, armored personnel carrier, tactical convoy truck, AA laser turret, satellite radar dish, lighthouse, hangar, bunker, 3 architectural skyscraper/office/apartment towers, pine & palm trees, and granite/desert rock formations.
- **12 Real Photographic PBR Terrain & Facade Sets (Poly Haven CC0 1.0):** 36 `diff`/`nor`/`rough` maps with anti-tiled dual-scale rotated sampling across Coast, Desert, City, and Mountain biomes plus architectural glass mullion windows on distant towers.
- **6 Real 360° Pure-Sky HDRI Panoramas (Poly Haven CC0 1.0):** Equirectangular skyboxes (`sky_coast`, `sky_desert`, `sky_city`, `sky_mountain`, `sky_storm`, `sky_night`) driving both the sky dome and Fresnel IBL reflections on vehicles, buildings, glass, and Gerstner ocean waves.
- **Upgraded GLSL ES 3.00 PBR Renderer:** Exact `dFdx`/`dFdy` cotangent-frame normal mapping, ORM metallic-roughness shading, orthogonal inverse-transpose normals for non-uniformly scaled buildings/props, 8× anisotropic mipmapped filtering, 9-tap soft PCF directional shadows on terrain/buildings/player/NPCs, and linear-space lighting with per-pass ACES filmic tone mapping + sRGB gamma output to avoid dark banding and HDR clipping in `RGBA8`.

## Earlier in `v2.1.0`
- **Mission & Training Fixes:** Scrollable `BriefingScreen` with pinned `LAUNCH SORTIE`, compact 2-column `DebriefOverlay` & scrollable `PauseOverlay`/`SettingsScreen` rail, `TRN-02` City Slalom clear avenue routing, platform compatibility tags (`AIRCRAFT ONLY` & 1-tap `USE QUAD`), and Android `BackHandler` navigation.
- **Combat, Controls & Open World:** Gimbaled auto-lead aim assist, swept cylinder bullet hit checks, enemy HP bars, gate chevrons/radar blips, DPI-scaled MIL-STD HUD, zero-slop sticks, cancellation-safe `FIRE`/`DROP` triggers, rebalanced AI DPS/accuracy, Open World platform switcher, and `SPAWN WAVE` button.

## Core Features
- **5 Distinct Unmanned Platforms (Individual Physics, VFX & Audio):** Multirotor (`RQ-7 Kestrel` Quad / `MQ-12 Talon` Hex), VTOL Tilt-Rotor (`XV-14 Osprey`), Fixed-Wing UCAV (`MQ-9X Reaper`), Naval USV (`MSV-4 Corsair`), Land UGV (`UGV-8 Badger`)
- **4 Biomes:** Coast, Desert, City, Mountain
- **Weather & Time-of-Day:** Clear, Overcast/Fog, Rain, Storm (lightning + thunder), Sandstorm, Snow/Blizzard + Dawn / Noon / Golden Hour / Dusk / Night
- **Modes:** 6 Training Drills, 8 Tactical Missions (persisted 1–3★ ratings & debrief), and live Open World Sandbox drawer
- **Optics & HUD:** Chase / FPV / Bomb Cam, EO Daylight / FLIR White-Hot / FLIR Black-Hot / NVG, MIL-STD-1472H dual-layer stroked HUD (4 themes)
- **Settings:** 6 categories with JSON export/import

## Build & Run
```bash
gradle :app:testDebugUnitTest :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
See [CREDITS.md](CREDITS.md) for CC0 asset attribution.
