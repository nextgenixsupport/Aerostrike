# Asset Credits & Licenses

## 3D PBR Models — **Mint.gg** (CC0 1.0 Universal, Public Domain)
All 22 compact binary `.a3m` PBR meshes in `app/src/main/assets/models/` and their embedded diffuse, tangent-space normal, and ORM maps (`m_*_{d,n,orm}.jpg` in `app/src/main/assets/textures/`) were sourced from **Mint.gg** CC0 1.0 glTF 2.0 assets, oriented to engine `-Z` forward, optimized with `gltfpack`, and downscaled for mobile GLES 3.0 performance:
- **Player & Air Vehicles:** `drone_quad`, `drone_strike` (attack helicopter), `drone_vtol` (tiltrotor aircraft), `drone_fixedwing` (military surveillance drone), `drone_stealth`, `drone_fighter`
- **Naval & Land Vehicles / Turrets:** `drone_naval` (patrol boat), `prop_warship` (battleship), `drone_land` (armored personnel carrier), `prop_truck`, `prop_aa_turret` (tactical laser turret), `prop_radar` (satellite dish)
- **Landmarks, Buildings & Nature:** `prop_lighthouse`, `prop_hangar`, `prop_bunker`, `bldg_sky`, `bldg_office`, `bldg_apt`, `prop_pine`, `prop_palm`, `prop_rock_gran`, `prop_rock_des`

## Terrain/Facade PBR Textures & 360° Sky HDRIs — **Poly Haven** (CC0 1.0 Universal, Public Domain)
All 12 photographic PBR map sets (36 `ph_*_{diff,nor,rough}.jpg` maps) and 6 equirectangular sky panoramas (`sky_*.jpg`) in `app/src/main/assets/textures/` are derived from **[Poly Haven](https://polyhaven.com/)** CC0 1.0 assets:
- **Terrain & Architecture PBR Sets:** `coast_sand_01`, `leafy_grass`, `cliff_side`, `aerial_sand`, `aerial_rocks_01`, `aerial_asphalt_01`, `brushed_concrete`, `concrete_tile_facade`, `aerial_grass_rock`, `aerial_rocks_02`, `snow_field_aerial`, `concrete_block_wall`
- **360° Pure-Sky Panoramas:** `aristea_wreck_puresky` (`sky_coast`), `drackenstein_quarry_puresky` (`sky_desert`), `belfast_sunset_puresky` (`sky_city`), `drakensberg_solitary_mountain_puresky` (`sky_mountain`), `overcast_soil_puresky` (`sky_storm`), `aarfontein_night` (`sky_night`, lower hemisphere mirrored from upper sky)

## Custom Utility Assets & Audio
- **VFX & Utility Sprites:** `helipad.jpg`, `water_n.png`, `smoke_puff.png`, `fire_puff.png`, `shockwave_ring.png` (created for AEROSTRIKE)
- **Audio (`app/src/main/assets/audio/*.wav`):** Procedurally synthesized 16-bit 44.1 kHz PCM sound effects paired with real-time `AudioTrack` per-platform propulsion synthesis.
