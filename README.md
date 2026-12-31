# AEROSTRIKE — Tactical Multi-Domain 3D Simulator (Android)

Native Android 3D air/naval/land unmanned, armored, and supersonic fighter simulator built with **Kotlin**, **OpenGL ES 3.0 (GLSL ES 3.00 PBR)**, **Jetpack Compose (Material 3)**, **80 CC0 1.0 PBR `.a3m` meshes** (including real split rotating wheels, rotors, props & turrets), **12 photographic Poly Haven CC0 PBR terrain/architecture sets**, **7 crisp 2K Poly Haven pure-sky cloud & sun panoramas**, **SoundPool 44.1 kHz WAV SFX + real-time `AudioTrack` synthesis**, and **Android `VibrationEffect` haptics**.

## Direct APK Download (`v6.0.0`)
- **Android 8.0+ (OpenGL ES 3.0 signed debug APK):** [Download AEROSTRIKE-v6.0.0-debug.apk](https://github.com/nextgenixsupport/Aerostrike/raw/apk-download/AEROSTRIKE-v6.0.0-debug.apk)

## What's New in `v6.0.0` — Real Clear Skies, Split Articulated Vehicles & Symmetry Fixes
- **Bulletproof 360° Photographic Skybox:** Fixed the critical `GL_LESS` depth-rejection bug that discarded skybox pixels (`gl_Position = p.xyww` at `z = 1.0` against cleared depth `1.0`) — now drawn with `GL_DEPTH_TEST` disabled + `GL_LEQUAL` restored cleanly. Default launch time is now **`NOON`** (vivid sunlit blue sky & real white cumulus clouds instead of hazy sunset). Upgraded `sky_mountain.jpg` to Poly Haven `citrus_orchard_puresky` (2048×1024). Fixed `SKY_FRAG` clear-day blue exposure/saturation, eliminated duplicate bright solar disc & sun punching through dark storm clouds, deepened night sky contrast, and smoothly faded lower-hemisphere cloud mirror below the horizon.
- **Real Split Articulated Geometry (Zero Double Wheels / Floating Boxes):**
  - Replaced duplicate procedural car-rim overlays and floating box turrets with **real split PBR sub-meshes** sharing parent GPU textures (zero extra texture RAM): **Quadcopter** (`4` real spinning props), **VTOL Tiltrotor** (`2` real spinning red-tipped 4-blade proprotors — removed piercing nacelle cylinders), **MQ-9 Reaper** (real spinning 4-blade tail pusher prop), **8×8 APC** (`8` real spinning & Ackermann-steered olive tires), **4×4 JLTV** (`4` real spinning & steered sandy tires + real rotating sculpted tan roof MG), **SWAT MRAP** (`4` detached-island real spinning & steered tires), and **Dune Buggy** (`4` real spinning & steered dusty off-road tires).
  - Replaced boxy cube RWS turrets on MRAP, Dune Buggy, and Patrol Boat with **bolted miniature gunmetal PBR turrets** flush on roof rings/foredeck, and raised the Patrol Boat spinning marine radar cleanly above the cabin roof (`y = 3.96m`).
  - Removed overlapping double-tires/rims from Main Battle Tank (`LAND_TITAN` / `ENEMY_TANK`) and Convoy Truck so real sculpted treads & tires render cleanly.
- **Laser-Symmetrical F-15E, Tactical Helicopter Rotor, Repaired Turbine & Fiery Afterburners:**
  - Mirror-symmetrized **`drone_fighter.a3m`** (`JET_VIPER`) to a clean F-15E twin-tail fighter (fixed raw GLB wing/nozzle skew!), removed protruding flat-box slabs from both fighter jets, aligned twin **translucent fiery amber/blue afterburner plumes + Mach shock diamonds** and contrails precisely to measured nozzle & wingtip coordinates.
  - Replaced broken spaghetti helicopter rotor blades with a clean **symmetrical 4-blade matte-charcoal tactical main rotor + yellow warning tips + swashplate mast** and subtle spinning tail-rotor blur disc.
  - Reattached the missing `169`-triangle detached blade tip back onto **`prop_turbine_blades.a3m`**, removing the floating stub from `prop_turbine_tower.a3m`.

## Earlier in `v5.0.0` & `v4.0.0`
- **7.2 × 7.2 km Streaming World & Airports:** `WorldChunkStreamer` procedural city/industrial/forest chunk streaming, 540–580 m paved runways (`runway.jpg`), PAPI glide-slope, animated "rabbit" strobes, live windsock, parked airliner/fire truck/shuttle bus, 12 total platforms (`JET_RAPTOR`, `JET_VIPER`, 5 land vehicles, 4 drones/VTOL, patrol boat), dogfight AI & defensive flares.
- **CC0 PBR Pipeline & Modes:** Mint.gg CC0 glTF 2.0 assets + Poly Haven CC0 PBR maps, `dFdx`/`dFdy` normal mapping, ORM metallic-roughness, Fresnel IBL, 9-tap soft PCF shadows, ACES + sRGB gamma encoding, 6 Training Drills, 8 Tactical Operations, Open World sandbox drawer, and MIL-STD HUD.

## Build & Run
```bash
gradle :app:testDebugUnitTest :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
See [CREDITS.md](CREDITS.md) for CC0 asset attribution.
