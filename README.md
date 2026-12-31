# AEROSTRIKE — Tactical Multi-Domain 3D Simulator (Android)

Native Android 3D air/naval/land unmanned, armored, and supersonic fighter simulator built with **Kotlin**, **OpenGL ES 3.0 (GLSL ES 3.00 PBR)**, **Jetpack Compose (Material 3)**, **53 CC0 1.0 PBR `.a3m` meshes**, **12 photographic Poly Haven CC0 PBR terrain/architecture sets**, **7 crisp 2K Poly Haven pure-sky cloud & sun panoramas**, **SoundPool 44.1 kHz WAV SFX + real-time `AudioTrack` synthesis**, and **Android `VibrationEffect` haptics**.

## Direct APK Download (`v5.0.0`)
- **Android 8.0+ (OpenGL ES 3.0 signed debug APK):** [Download AEROSTRIKE-v5.0.0-debug.apk](https://github.com/nextgenixsupport/Aerostrike/raw/apk-download/AEROSTRIKE-v5.0.0-debug.apk)

## What's New in `v5.0.0` — Streaming World, Airport Runways, Fighter Jets & 2K Pure Skies
- **Procedural Chunk Streaming (`WorldChunkStreamer`):** Expanded all 4 theaters to **7.2 km × 7.2 km** (`halfSizeM = 3600f`, `168×168` terrain mesh, `4200f` ocean plane, `viewDistanceM` up to `3200m`) with deterministic `160m × 160m` chunk streaming (`activeRadiusChunks = 5`). As you fly or drive, dense downtown/mid-rise/townhouse districts, factories, oil refineries, stadiums, coastal archipelago islands, wind farms, pine/palm groves, and boulders dynamically load with full solid collision, LOS occlusion, shadows, and CCIP roof prediction — unloading cleanly behind you while protecting airport approach/departure corridors.
- **Full Airport Runways & Complex:** Every biome now features a smoothly flattened **540–580 m × 38 m paved runway** with weathered FAA/ICAO `36`/`18` markings (`runway.jpg`), parallel taxiway, concrete apron, control tower, hangars, **parked CC0 airliner, airport crash-tender fire truck, and shuttle bus**, refueling station, white edge / green threshold / red stop-bar lights, sequential animated **"rabbit" approach strobes**, **4-light PAPI glideslope**, and a **live wind-aligned animated windsock**.
- **2 Playable Fighter Jets + Dogfight NPCs (12 Total Platforms):** Added **F-22X Raptor (`JET`)** (`drone_stealth.a3m`) and straightened **SU-37 Viper (`FGT`)** (`drone_fighter.a3m`) with runway ground roll (`Vr` rotation, nosewheel steering, rolling friction, auto-retracting tricycle landing gear), `L = q·S·CL(α)` lift, induced + compressibility wave drag, afterburner (`>82%` throttle, `1.65×` thrust, Mach shock diamonds), Prandtl–Glauert vapor cone, exact coordinated bank-to-turn yaw (`ω = g·tan(φ)/V`), G-load & Mach HUD readouts, visibly deflecting ailerons/elevators/rudders, wingtip contrails, **defensive flares (`FLR`)**, deep twin-jet audio roar + afterburner crackle, and **`NpcType.FIGHTER_JET`** banking dogfight AI with decoy flares, truck dust, boat wakes, and damage smoke plumes (`<45%` HP).
- **Photorealistic 2K Clear Skies & Clouds:** Upgraded to **7 Poly Haven 8K→2K pure-sky panoramas** (including golden-hour **`sky_sunset.jpg`**) with clean `SKY_FRAG` fidelity so Clear skies display vivid blue skies, sunlit cumulus clouds, and crisp Mie solar coronas without muddying washout.

## Earlier in `v4.0.0`, `v3.0.0` & `v2.1.0`
- **5 Land Vehicles & Articulated Props:** `APC`, `TANK` (360° turret), `4X4`, `MRAP`, `BUGY`, spinning 6-spoke wheels, RWS turrets, spinning helicopter rotor, tilting VTOL nacelles (`0° → 88°`), spinning wind turbines, and redesigned Home Screen + `HangarScreen`.
- **CC0 PBR Pipeline & Modes:** Mint.gg CC0 glTF 2.0 assets + Poly Haven CC0 PBR maps, `dFdx`/`dFdy` normal mapping, ORM metallic-roughness, Fresnel IBL, 9-tap soft PCF shadows, ACES + sRGB gamma encoding, 6 Training Drills, 8 Tactical Operations, Open World sandbox drawer, and MIL-STD HUD.

## Build & Run
```bash
gradle :app:testDebugUnitTest :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
See [CREDITS.md](CREDITS.md) for CC0 asset attribution.
