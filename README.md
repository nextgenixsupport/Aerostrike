# AEROSTRIKE — Tactical 3D Drone Simulator (Android)

Native Android 3D quadrotor/hexacopter flight & combat simulator built with **Kotlin**, **OpenGL ES 3.0 (GLSL ES 3.00)**, **Jetpack Compose (Material 3)**, and a **zero-asset procedural `AudioTrack` sound engine**.

## Direct APK Download
- **Android 8.0+ (OpenGL ES 3.0, 15.2 MB signed debug APK):** [Download AEROSTRIKE-v1.0.0-debug.apk](https://github.com/nextgenixsupport/Aerostrike/raw/apk-download/AEROSTRIKE-v1.0.0-debug.apk)

## Features
- **4 Procedural Biomes**: Coast (Gerstner ocean waves, Fresnel reflections, lighthouse, archipelago), Desert (dunes, sandstone mesas, oasis, FOB), City (skyscrapers with emissive night window grids, urban canyon winds), Mountain (glacial valley, alpine peaks, snowline, pines).
- **Dynamic Weather & Time-of-Day**: Clear, Overcast/Fog, Rain, Storm (lightning + delayed thunder), Sandstorm, Snow/Blizzard + Dawn / Noon / Golden Hour / Dusk / Night atmospheric Rayleigh/Mie solver.
- **6-DOF Physics (`sim-core`)**: Fixed 120 Hz quaternion rigid body, cascaded PID (`Stabilize`, `Sport`, `Acro`), 4/6-rotor lag, Cheeseman-Bennett Ground Effect, Vortex Ring State, altitude air density, dynamic wind shear/ridge lift, battery voltage sag, and building AABB collision.
- **Combat & CCIP Ballistics**: `SAFE/ARM` master safety gate, autocannon with heat/recoil/tracers, HE Precision / Cluster / Smoke Marker bombs, and RK2-integrated **Constantly Computed Impact Point (CCIP)** wind-compensated reticle.
- **AI NPCs**: LOS-occluded AA Flak turrets (`PATROL → LOCKING → ENGAGE`), 3D steering intercept drones, convoy trucks, wave-buoyant patrol boats, rotating radar dishes, and friendly wingmen.
- **Game Modes**: 6 Training Academy drills, 8 multi-biome Tactical Missions with persisted 1–3★ ratings & debrief telemetry, and a live Open World Sandbox with in-flight biome/weather/time/god-mode drawer.
- **Procedural Audio & Optics**: Real-time harmonic rotor synthesis per motor RPM, wind/rain/sandstorm ambience, autocannon punch, falling bomb Doppler whistle, speed-of-sound delayed explosions, MIL-STD-1472H alert tones, plus **Chase / FPV / Bomb Cam** and **Daylight / FLIR White-Hot / FLIR Black-Hot / NVG** shader optics.
- **Settings Management**: 6 categories (Flight & Controls, Graphics, HUD & Accessibility, Audio, Simulation, Data & Diagnostics) with JSON persistence, clipboard export/import, and confirmed factory resets.

## Build & Run
```bash
# Run pure-Kotlin simulation core unit tests
gradle :app:testDebugUnitTest

# Build installable debug APK
gradle :app:assembleDebug

# Install to a connected Android device (Android 8.0+ / GLES 3.0)
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
*(Or open `/home/antigravity/Aerostrike` directly in Android Studio.)*

## Architecture
- `com.aerostrike.sim.core.*` — Pure Kotlin 120 Hz simulation core (zero Android dependencies, JVM unit-tested).
- `com.aerostrike.sim.engine.gl.*` — Multi-pass GLES 3.0 renderer (shadow map FBO, sky/clouds, terrain, city buildings, Gerstner water, particles, post-process optics).
- `com.aerostrike.sim.engine.audio.*` — Real-time `AudioTrack` PCM16 synthesizer.
- `com.aerostrike.sim.ui.*` — WCAG AA/AAA & MIL-STD-1472H Compose Material 3 menus, settings console, and 60fps dual-layer stroked cockpit HUD.
