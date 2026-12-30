package com.aerostrike.sim.engine.gl

/**
 * Custom GLSL ES 3.00 shaders for Aerostrike:
 *  - Depth shadow map pass
 *  - Analytical Rayleigh/Mie sky dome + drifting FBM clouds + night stars
 *  - Biome-blended terrain with PCF 3x3 soft shadows, city road grids, dune ripples, snowline, and aerial fog
 *  - Lit PBR-lite mesh pass with emissive window grids (City night/dusk) & thermal heat tag
 *  - Animated 4-wave Gerstner coastal ocean with Schlick Fresnel sky reflection, sun glint & shore foam
 *  - Pooled glowing particles & tracer beams
 *  - Full-screen Post-Process optics (ACES Filmic tone map, FLIR White-Hot/Black-Hot, NVG Emerald Phosphor, vignette, hit flash)
 */
object Shaders {

    const val SHADOW_VERT = """#version 300 es
layout(location = 0) in vec3 aPos;
uniform mat4 uLightMVP;
void main() {
    gl_Position = uLightMVP * vec4(aPos, 1.0);
}
"""

    const val SHADOW_FRAG = """#version 300 es
precision mediump float;
void main() {}
"""

    const val SKY_VERT = """#version 300 es
layout(location = 0) in vec3 aPos;
uniform mat4 uVPNoTrans;
out vec3 vDir;
void main() {
    vDir = aPos;
    vec4 p = uVPNoTrans * vec4(aPos, 1.0);
    gl_Position = p.xyww;
}
"""

    const val SKY_FRAG = """#version 300 es
precision highp float;
in vec3 vDir;
uniform vec3 uSkyZenith;
uniform vec3 uSkyHorizon;
uniform vec3 uSunDir;
uniform vec3 uSunColor;
uniform float uTime;
uniform float uCloudCov;
uniform float uNightFactor;
uniform int uOpticsMode;
out vec4 FragColor;

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float noise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(
        mix(hash21(i), hash21(i + vec2(1.0, 0.0)), u.x),
        mix(hash21(i + vec2(0.0, 1.0)), hash21(i + vec2(1.0, 1.0)), u.x),
        u.y
    );
}

float fbm(vec2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        v += a * noise(p);
        p *= 2.04;
        a *= 0.5;
    }
    return v;
}

void main() {
    vec3 dir = normalize(vDir);
    float h = clamp(dir.y, 0.0, 1.0);
    vec3 col = mix(uSkyHorizon, uSkyZenith, pow(h, 0.55));

    // Sun halo & disc
    float sunAmt = max(dot(dir, normalize(uSunDir)), 0.0);
    col += uSunColor * (pow(sunAmt, 12.0) * 0.25 + pow(sunAmt, 240.0) * 1.45) * (1.0 - uCloudCov * 0.65);

    // Night stars
    if (uNightFactor > 0.15 && dir.y > 0.06) {
        vec2 sc = floor(dir.xz / max(dir.y, 0.12) * 110.0);
        float star = step(0.9965, hash21(sc));
        float twinkle = 0.65 + 0.35 * sin(uTime * 3.0 + sc.x * 7.1 + sc.y * 13.7);
        col += vec3(0.85, 0.92, 1.0) * star * twinkle * uNightFactor * smoothstep(0.06, 0.32, dir.y);
    }

    // Drifting procedural FBM cloud dome
    if (dir.y > 0.03) {
        vec2 uv = dir.xz / (dir.y + 0.16) * 1.45 + vec2(uTime * 0.014, uTime * 0.008);
        float c = fbm(uv);
        float threshold = mix(0.66, 0.28, uCloudCov);
        float alpha = smoothstep(threshold, threshold + 0.24, c) * smoothstep(0.03, 0.22, dir.y);
        vec3 cloudLit = mix(uSkyHorizon * 0.9, vec3(1.0, 0.98, 0.95) * (1.0 - uNightFactor * 0.8), 0.55 + 0.45 * sunAmt);
        vec3 cloudDark = mix(uSkyZenith * 0.55, uSkyHorizon * 0.62, 0.4);
        vec3 cloudCol = mix(cloudDark, cloudLit, smoothstep(threshold, 0.92, c));
        col = mix(col, cloudCol, alpha * (0.45 + 0.45 * uCloudCov));
    }

    if (uOpticsMode == 1 || uOpticsMode == 2) {
        // Cold sky background in FLIR thermal mode
        float lum = dot(col, vec3(0.299, 0.587, 0.114)) * 0.18;
        col = vec3(lum);
    }
    FragColor = vec4(col, 1.0);
}
"""

    const val TERRAIN_VERT = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
uniform mat4 uVP;
uniform mat4 uLightVP;
out vec3 vWorldPos;
out vec3 vNormal;
out vec4 vShadowCoord;
void main() {
    vWorldPos = aPos;
    vNormal = aNormal;
    vShadowCoord = uLightVP * vec4(aPos, 1.0);
    gl_Position = uVP * vec4(aPos, 1.0);
}
"""

    const val TERRAIN_FRAG = """#version 300 es
precision highp float;
in vec3 vWorldPos;
in vec3 vNormal;
in vec4 vShadowCoord;

uniform vec3 uCamPos;
uniform vec3 uSunDir;
uniform vec3 uSunColor;
uniform float uSunIntensity;
uniform vec3 uAmbientColor;
uniform vec3 uFogColor;
uniform float uFogDensity;
uniform int uBiome; // 0=COAST, 1=DESERT, 2=CITY, 3=MOUNTAIN
uniform int uUseShadow;
uniform sampler2D uShadowMap;
uniform int uOpticsMode;
uniform float uNightFactor;

out vec4 FragColor;

float hash21(vec2 p) {
    p = fract(p * vec2(127.1, 311.7));
    p += dot(p, p + 34.23);
    return fract(p.x * p.y);
}

float microNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(
        mix(hash21(i), hash21(i + vec2(1.0, 0.0)), u.x),
        mix(hash21(i + vec2(0.0, 1.0)), hash21(i + vec2(1.0, 1.0)), u.x),
        u.y
    );
}

float computeShadow(vec4 sc, float ndl) {
    if (uUseShadow == 0) return 1.0;
    vec3 p = sc.xyz / sc.w * 0.5 + 0.5;
    if (p.x < 0.0 || p.x > 1.0 || p.y < 0.0 || p.y > 1.0 || p.z > 1.0) return 1.0;
    float bias = max(0.0028 * (1.0 - ndl), 0.0008);
    float sum = 0.0;
    vec2 texel = vec2(1.0 / 1024.0);
    for (int x = -1; x <= 1; x++) {
        for (int y = -1; y <= 1; y++) {
            float d = texture(uShadowMap, p.xy + vec2(x, y) * texel).r;
            sum += (p.z - bias > d) ? 0.35 : 1.0;
        }
    }
    return sum / 9.0;
}

void main() {
    vec3 n = normalize(vNormal);
    float h = vWorldPos.y;
    float slope = n.y;
    float grain = microNoise(vWorldPos.xz * 0.08) * 0.14 + microNoise(vWorldPos.xz * 0.32) * 0.06 - 0.10;
    vec3 albedo = vec3(0.45);
    vec3 emissive = vec3(0.0);

    if (uBiome == 0) {
        // Coast: wet sand -> warm beach -> lush grass -> rocky cliff
        vec3 sand = vec3(0.76, 0.68, 0.50);
        vec3 wetSand = vec3(0.46, 0.40, 0.29);
        vec3 grass = vec3(0.22, 0.38, 0.19);
        vec3 rock = vec3(0.36, 0.35, 0.33);
        albedo = mix(wetSand, sand, smoothstep(-0.2, 2.2, h));
        albedo = mix(albedo, grass, smoothstep(3.5, 9.0, h) * smoothstep(0.68, 0.88, slope));
        albedo = mix(albedo, rock, smoothstep(0.80, 0.55, slope));
    } else if (uBiome == 1) {
        // Desert: dune sand with wind ripple & stratified sandstone cliffs
        vec3 sandLight = vec3(0.80, 0.64, 0.42);
        vec3 sandDark = vec3(0.64, 0.46, 0.28);
        float ripple = sin(vWorldPos.x * 0.8 + vWorldPos.z * 0.35) * 0.5 + 0.5;
        vec3 dune = mix(sandDark, sandLight, 0.5 + 0.35 * ripple);
        float strata = sin(h * 1.45 + grain * 4.0) * 0.5 + 0.5;
        vec3 cliff = mix(vec3(0.55, 0.30, 0.18), vec3(0.76, 0.48, 0.28), strata);
        albedo = mix(dune, cliff, smoothstep(0.88, 0.62, slope));
        // Oasis water pool tint near (250, 40)
        float dOasis = length(vWorldPos.xz - vec2(250.0, 40.0));
        if (dOasis < 18.0) {
            albedo = mix(vec3(0.10, 0.42, 0.48), vec3(0.20, 0.45, 0.20), smoothstep(10.0, 18.0, dOasis));
        }
    } else if (uBiome == 2) {
        // City: dark asphalt avenues, concrete sidewalks, crosswalk lines, glowing streetlights at night
        float gx = abs(mod(vWorldPos.x + 52.0, 104.0) - 52.0);
        float gz = abs(mod(vWorldPos.z + 52.0, 104.0) - 52.0);
        bool onRoad = (gx < 13.0 || gz < 13.0);
        if (onRoad) {
            albedo = vec3(0.14, 0.15, 0.17);
            float dashX = step(0.45, fract(vWorldPos.z * 0.12));
            float dashZ = step(0.45, fract(vWorldPos.x * 0.12));
            if ((gx < 0.35 && dashX > 0.5) || (gz < 0.35 && dashZ > 0.5)) {
                albedo = vec3(0.82, 0.72, 0.28);
            }
            // Streetlight pools at night along main grid
            float lamp = smoothstep(7.0, 0.5, length(vec2(mod(gx, 26.0) - 13.0, mod(vWorldPos.z, 36.0) - 18.0)));
            emissive = vec3(1.0, 0.80, 0.48) * lamp * uNightFactor * 0.38;
        } else {
            albedo = vec3(0.32, 0.34, 0.36);
            // Central park lawn around (0, 0)
            if (length(vWorldPos.xz) < 40.0) {
                albedo = vec3(0.18, 0.34, 0.19);
            }
        }
    } else {
        // Mountain: alpine meadow -> granite rock -> snowline caps
        vec3 pine = vec3(0.17, 0.28, 0.16);
        vec3 rock = vec3(0.33, 0.34, 0.36);
        vec3 snow = vec3(0.89, 0.92, 0.96);
        albedo = mix(pine, rock, smoothstep(38.0, 74.0, h) + smoothstep(0.84, 0.60, slope));
        float snowMask = smoothstep(64.0, 96.0, h) * smoothstep(0.56, 0.80, slope);
        albedo = mix(albedo, snow, clamp(snowMask, 0.0, 1.0));
    }

    albedo = clamp(albedo + vec3(grain * 0.38), 0.02, 0.98);

    vec3 lDir = normalize(uSunDir);
    float ndl = max(dot(n, lDir), 0.0);
    float shadow = computeShadow(vShadowCoord, ndl);
    vec3 lit = albedo * (uAmbientColor + uSunColor * (uSunIntensity * ndl * shadow)) + emissive;

    // Distance aerial perspective fog
    float dist = length(uCamPos - vWorldPos);
    float fogAmt = 1.0 - exp(-pow(dist * uFogDensity, 1.45));
    vec3 finalCol = mix(lit, uFogColor, clamp(fogAmt, 0.0, 1.0));

    if (uOpticsMode == 1 || uOpticsMode == 2) {
        // Ambient cool ground signature in thermal FLIR mode
        float heat = clamp(0.16 + ndl * 0.18 + (uBiome == 1 ? 0.12 : 0.0) - fogAmt * 0.1, 0.05, 0.48);
        finalCol = vec3(heat);
    }

    FragColor = vec4(finalCol, 1.0);
}
"""

    const val LIT_VERT = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
uniform mat4 uModel;
uniform mat4 uVP;
uniform mat4 uLightVP;
out vec3 vWorldPos;
out vec3 vNormal;
out vec4 vShadowCoord;
void main() {
    vec4 wp = uModel * vec4(aPos, 1.0);
    vWorldPos = wp.xyz;
    vNormal = mat3(uModel) * aNormal;
    vShadowCoord = uLightVP * wp;
    gl_Position = uVP * wp;
}
"""

    const val LIT_FRAG = """#version 300 es
precision highp float;
in vec3 vWorldPos;
in vec3 vNormal;
in vec4 vShadowCoord;

uniform vec4 uColor;       // rgba (a < 1 for rotor blur discs/gates)
uniform float uEmissive;   // self-lit intensity
uniform int uIsBuilding;   // 1 = glass window grid, 2 = concrete window grid
uniform float uNightFactor;
uniform float uThermalHeat; // 0.2 cold .. 1.0 hot engine/turret
uniform int uOpticsMode;
uniform vec3 uCamPos;
uniform vec3 uSunDir;
uniform vec3 uSunColor;
uniform float uSunIntensity;
uniform vec3 uAmbientColor;
uniform vec3 uFogColor;
uniform float uFogDensity;
uniform int uUseShadow;
uniform sampler2D uShadowMap;

out vec4 FragColor;

float hash21(vec2 p) {
    p = fract(p * vec2(234.34, 435.345));
    p += dot(p, p + 34.23);
    return fract(p.x * p.y);
}

float computeShadow(vec4 sc, float ndl) {
    if (uUseShadow == 0) return 1.0;
    vec3 p = sc.xyz / sc.w * 0.5 + 0.5;
    if (p.x < 0.0 || p.x > 1.0 || p.y < 0.0 || p.y > 1.0 || p.z > 1.0) return 1.0;
    float bias = max(0.0028 * (1.0 - ndl), 0.0008);
    float d = texture(uShadowMap, p.xy).r;
    return (p.z - bias > d) ? 0.45 : 1.0;
}

void main() {
    vec3 n = normalize(vNormal);
    vec3 albedo = uColor.rgb;
    vec3 em = albedo * uEmissive;

    // Procedural architectural window grids on vertical building walls
    if (uIsBuilding > 0 && abs(n.y) < 0.5) {
        vec2 uv = (abs(n.x) > 0.5) ? vWorldPos.zy : vWorldPos.xy;
        vec2 cell = floor(uv * vec2(0.28, 0.22));
        vec2 f = fract(uv * vec2(0.28, 0.22));
        float pane = step(0.18, f.x) * step(f.x, 0.84) * step(0.24, f.y) * step(f.y, 0.82);
        if (pane > 0.5 && vWorldPos.y > 4.0) {
            float litRnd = hash21(cell + floor(vWorldPos.xz * 0.01));
            float winOn = step(0.46, litRnd) * (0.18 + 0.82 * uNightFactor);
            vec3 glassDay = (uIsBuilding == 1) ? vec3(0.18, 0.30, 0.44) : vec3(0.11, 0.14, 0.18);
            vec3 warmGlow = mix(vec3(1.0, 0.86, 0.58), vec3(0.75, 0.90, 1.0), step(0.75, litRnd));
            albedo = mix(albedo * 0.72, glassDay, 0.75);
            em += warmGlow * winOn * 0.85;
        } else {
            albedo *= 0.88;
        }
    }

    vec3 lDir = normalize(uSunDir);
    vec3 viewDir = normalize(uCamPos - vWorldPos);
    float ndl = max(dot(n, lDir), 0.0);
    float spec = pow(max(dot(n, normalize(lDir + viewDir)), 0.0), 28.0) * (uIsBuilding == 1 ? 0.55 : 0.25);
    float shadow = (uEmissive > 0.5) ? 1.0 : computeShadow(vShadowCoord, ndl);
    vec3 lit = albedo * (uAmbientColor + uSunColor * (uSunIntensity * ndl * shadow)) + uSunColor * spec * uSunIntensity + em;

    float dist = length(uCamPos - vWorldPos);
    float fogAmt = 1.0 - exp(-pow(dist * uFogDensity, 1.45));
    vec3 finalCol = mix(lit, uFogColor, clamp(fogAmt, 0.0, 1.0));

    if (uOpticsMode == 1 || uOpticsMode == 2) {
        float t = clamp(uThermalHeat + uEmissive * 0.45, 0.1, 1.0);
        finalCol = vec3(t);
    }

    FragColor = vec4(finalCol, uColor.a);
}
"""

    const val WATER_VERT = """#version 300 es
layout(location = 0) in vec3 aPos;
uniform mat4 uVP;
uniform float uTime;
out vec3 vWorldPos;
out vec3 vNormal;
out float vCrest;

void main() {
    float x = aPos.x;
    float z = aPos.z;
    // Matches CPU BiomeWorld.waveHeightAt identically for buoy/boat coupling!
    float y = 0.0;
    float dx = 0.0;
    float dz = 0.0;

    float p1 = x * 0.045 + z * 0.020 + uTime * 1.15;
    y += 0.55 * sin(p1);
    dx += 0.55 * 0.045 * cos(p1);
    dz += 0.55 * 0.020 * cos(p1);

    float p2 = -x * 0.028 + z * 0.062 + uTime * 1.55;
    y += 0.34 * sin(p2);
    dx += 0.34 * -0.028 * cos(p2);
    dz += 0.34 * 0.062 * cos(p2);

    float p3 = x * 0.095 - z * 0.048 + uTime * 2.10;
    y += 0.19 * sin(p3);
    dx += 0.19 * 0.095 * cos(p3);
    dz += 0.19 * -0.048 * cos(p3);

    float p4 = x * 0.150 + z * 0.130 + uTime * 2.65;
    y += 0.10 * sin(p4);
    dx += 0.10 * 0.150 * cos(p4);
    dz += 0.10 * 0.130 * cos(p4);

    vWorldPos = vec3(x, y, z);
    vNormal = normalize(vec3(-dx, 1.0, -dz));
    vCrest = smoothstep(0.35, 1.05, y);
    gl_Position = uVP * vec4(vWorldPos, 1.0);
}
"""

    const val WATER_FRAG = """#version 300 es
precision highp float;
in vec3 vWorldPos;
in vec3 vNormal;
in float vCrest;

uniform vec3 uCamPos;
uniform vec3 uSunDir;
uniform vec3 uSunColor;
uniform float uSunIntensity;
uniform vec3 uSkyHorizon;
uniform vec3 uSkyZenith;
uniform vec3 uFogColor;
uniform float uFogDensity;
uniform float uTime;
uniform int uOpticsMode;

out vec4 FragColor;

void main() {
    vec3 n = normalize(vNormal);
    vec3 v = normalize(uCamPos - vWorldPos);
    vec3 l = normalize(uSunDir);

    // Subtle micro-ripples in fragment normal
    float rip = sin(vWorldPos.x * 0.7 + uTime * 2.4) * cos(vWorldPos.z * 0.65 - uTime * 1.9) * 0.05;
    n = normalize(n + vec3(rip, 0.0, rip * 0.7));

    float fresnel = pow(1.0 - max(dot(n, v), 0.0), 4.0);
    vec3 reflSky = mix(uSkyHorizon, uSkyZenith, 0.25 + 0.45 * max(reflect(-v, n).y, 0.0));
    vec3 deepWater = vec3(0.03, 0.15, 0.26);
    vec3 shallowTeal = vec3(0.06, 0.38, 0.42);
    vec3 waterCol = mix(deepWater, shallowTeal, 0.25 + vCrest * 0.55);
    waterCol = mix(waterCol, reflSky, clamp(fresnel * 0.85, 0.06, 0.88));

    // Sun specular glint
    vec3 h = normalize(l + v);
    float spec = pow(max(dot(n, h), 0.0), 140.0) * 1.6 * uSunIntensity;
    waterCol += uSunColor * spec;

    // Crest foam
    float foam = smoothstep(0.68, 1.0, vCrest);
    waterCol = mix(waterCol, vec3(0.86, 0.92, 0.95), foam * 0.65);

    float dist = length(uCamPos - vWorldPos);
    float fogAmt = 1.0 - exp(-pow(dist * uFogDensity, 1.45));
    vec3 finalCol = mix(waterCol, uFogColor, clamp(fogAmt, 0.0, 1.0));

    if (uOpticsMode == 1 || uOpticsMode == 2) {
        finalCol = vec3(0.11 + foam * 0.08);
    }
    FragColor = vec4(finalCol, 0.90);
}
"""

    const val PARTICLE_VERT = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec4 aColor;
layout(location = 2) in float aSize;
uniform mat4 uVP;
uniform float uScreenHeight;
out vec4 vColor;
void main() {
    vec4 clip = uVP * vec4(aPos, 1.0);
    gl_Position = clip;
    gl_PointSize = clamp(aSize * uScreenHeight / max(clip.w, 1.0), 1.5, 110.0);
    vColor = aColor;
}
"""

    const val PARTICLE_FRAG = """#version 300 es
precision mediump float;
in vec4 vColor;
uniform int uSoftCircle;
out vec4 FragColor;
void main() {
    if (uSoftCircle == 1) {
        vec2 d = gl_PointCoord - vec2(0.5);
        float r2 = dot(d, d);
        if (r2 > 0.25) discard;
        float falloff = smoothstep(0.25, 0.02, r2);
        FragColor = vec4(vColor.rgb, vColor.a * falloff);
    } else {
        FragColor = vColor;
    }
}
"""

    const val LINE_VERT = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec4 aColor;
uniform mat4 uVP;
out vec4 vColor;
void main() {
    vColor = aColor;
    gl_Position = uVP * vec4(aPos, 1.0);
}
"""

    const val LINE_FRAG = """#version 300 es
precision mediump float;
in vec4 vColor;
out vec4 FragColor;
void main() {
    FragColor = vColor;
}
"""

    const val POST_VERT = """#version 300 es
layout(location = 0) in vec2 aPos;
out vec2 vUv;
void main() {
    vUv = aPos * 0.5 + 0.5;
    gl_Position = vec4(aPos, 0.0, 1.0);
}
"""

    const val POST_FRAG = """#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uSceneTex;
uniform int uOpticsMode; // 0=EO Normal, 1=FLIR White-Hot, 2=FLIR Black-Hot, 3=NVG
uniform float uDamageFlash;
uniform float uTime;
out vec4 FragColor;

vec3 acesToneMap(vec3 x) {
    const float a = 2.51;
    const float b = 0.03;
    const float c = 2.43;
    const float d = 0.59;
    const float e = 0.14;
    return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
}

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

void main() {
    vec3 col = texture(uSceneTex, vUv).rgb;
    vec2 centered = vUv - 0.5;
    float r = length(centered);

    if (uOpticsMode == 0) {
        // ACES Filmic tone mapping + gentle vignette
        col = acesToneMap(col * 1.08);
        col *= 1.0 - smoothstep(0.45, 0.92, r) * 0.24;
    } else if (uOpticsMode == 1) {
        // FLIR White-Hot
        float lum = clamp(dot(col, vec3(0.299, 0.587, 0.114)) * 1.25, 0.0, 1.0);
        float grain = (hash21(vUv * 420.0 + uTime) - 0.5) * 0.035;
        col = vec3(clamp(lum + grain, 0.0, 1.0));
        col *= 1.0 - smoothstep(0.42, 0.85, r) * 0.35;
    } else if (uOpticsMode == 2) {
        // FLIR Black-Hot
        float lum = clamp(1.0 - dot(col, vec3(0.299, 0.587, 0.114)) * 1.25, 0.0, 1.0);
        float grain = (hash21(vUv * 420.0 + uTime) - 0.5) * 0.035;
        col = vec3(clamp(lum + grain, 0.0, 1.0));
        col *= 1.0 - smoothstep(0.42, 0.85, r) * 0.35;
    } else {
        // NVG Phosphor Green + subtle scanline & sensor noise
        float lum = clamp(dot(col, vec3(0.25, 0.65, 0.10)) * 2.1 + 0.04, 0.0, 1.0);
        float scan = 0.94 + 0.06 * sin(vUv.y * 540.0);
        float grain = (hash21(vUv * 380.0 + uTime * 3.0) - 0.5) * 0.06;
        float g = clamp(lum * scan + grain, 0.0, 1.0);
        col = vec3(g * 0.24, g * 1.0, g * 0.36);
        // Binocular mask vignette
        col *= 1.0 - smoothstep(0.38, 0.78, r) * 0.62;
    }

    // Subtle red edge flash on impact / hit
    if (uDamageFlash > 0.01) {
        float edge = smoothstep(0.20, 0.72, r);
        col = mix(col, vec3(0.95, 0.18, 0.14), edge * uDamageFlash * 0.55);
    }

    FragColor = vec4(col, 1.0);
}
"""
}
