# AEROSTRIKE — Tactical Multi-Domain 3D Simulator (Android)

Native Android 3D air/naval/land unmanned & armored vehicle simulator built with **Kotlin**, **OpenGL ES 3.0 (GLSL ES 3.00 PBR)**, **Jetpack Compose (Material 3)**, **45 CC0 1.0 PBR `.a3m` meshes**, **12 photographic Poly Haven CC0 PBR terrain/architecture sets**, **6 360° pure-sky HDRI panoramas**, **SoundPool 44.1 kHz WAV SFX + real-time `AudioTrack` synthesis**, and **Android `VibrationEffect` haptics**.

## Direct APK Download (`v4.0.0`)
- **Android 8.0+ (OpenGL ES 3.0 signed debug APK):** [Download AEROSTRIKE-v4.0.0-debug.apk](https://github.com/nextgenixsupport/Aerostrike/raw/apk-download/AEROSTRIKE-v4.0.0-debug.apk)

## What's New in `v4.0.0` — Expanded Land Fleet, 4 km Maps, Articulated Animations & Home Screen
- **5 Playable Land Vehicles (+ `ENEMY_TANK` AI):** Added **MBT-10 Titan (`TANK`)** main battle tank (360° rotating turret + recoil), **JLTV-7 Viper (`4X4`)** fast tactical utility 4×4 (Ackermann steering), **MRAP-4 Bastion (`MRAP`)** heavy armored truck (strobe lightbar), and **ATV-2 Nomad (`BUGY`)** agile desert dune buggy alongside **UGV-8 Badger (`APC`)** — **10 total playable platforms** across Air, Naval, and Land!
- **4.0 km × 4.0 km Expanded Maps (2.78× Area):** Upgraded all 4 biomes (`halfSizeM = 2000f`, `148×148` terrain mesh, `2200f` ocean plane, `viewDistanceM` up to `2600m`) with **13×13 City urban grid** (6 skyscraper/office/apartment/commercial styles), **port cranes, airport control towers, warehouses, barracks, checkpoints, shipping containers, gas stations, water towers, solar farms, jersey barriers, night-lit double-arm street lamps**, and **animated spinning wind turbines**.
- **Articulated Vehicle & Prop Animations:** Split 4 watertight CC0 assemblies into moving sub-meshes (`drone_strike_body`/`rotor`, `mbt_hull`/`turret`, `prop_aa_base`/`head`, `prop_turbine_tower`/`blades`), plus exact-aligned spinning 6-spoke tires (`wheelSpinRad` tied to ground speed), steering front axles (`steeringAngle`), independent RWS turrets & elevating guns, weapon recoil & muzzle flashes, quadcopter solid spinning props + LED strobes, helicopter tail rotor, tilting VTOL nacelles (`0° → 88°`), fixed-wing pusher prop + jet exhaust plume, marine radar bars, headlights, and brake lights.
- **Tactical Home Screen & Dedicated Hangar:** Redesigned `MainMenuScreen` with clean top header bar (`v4.0`, star tally, live weather/time/map chips), unobstructed center live 3D showcase, bottom-left active vehicle spec card (`SPD`/`ARM`/`ORD`), right primary rail (`DEPLOY FREE ROAM`, `MISSIONS`, `TRAINING`, `HANGAR & MAPS`), and a new `HangarScreen` with `ALL / AIR / NAVAL / LAND` filters and 4×4 km biome selection.

## Earlier in `v3.0.0` & `v2.1.0`
- **Photorealistic CC0 PBR Pipeline:** Mint.gg CC0 glTF 2.0 assets + Poly Haven CC0 terrain/architecture PBR maps + 6 pure-sky equirectangular HDRIs, `dFdx`/`dFdy` cotangent normal mapping, ORM metallic-roughness PBR, Fresnel IBL, 9-tap soft PCF shadows, and per-pass ACES + sRGB gamma encoding.
- **Mission, Training & Controls:** 6 Training Drills, 8 Tactical Operations (with persisted 1–3★ ratings), Open World sandbox drawer, gimbal auto-lead aim assist, swept bullet hits, DPI-scaled MIL-STD HUD, and Android `BackHandler` navigation.

## Build & Run
```bash
gradle :app:testDebugUnitTest :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
See [CREDITS.md](CREDITS.md) for CC0 asset attribution.
