package com.aerostrike.sim.engine.gl

/**
 * Photorealistic GLSL ES 3.00 PBR Pipeline (v3.0.0):
 *  - True linear-space lighting & sRGB gamma encoding with ACES filmic tone mapping
 *  - Exact dFdx/dFdy cotangent-frame tangent-space normal mapping across terrain, buildings & CC0 models
 *  - Real Poly Haven 360° equirectangular sky panoramas driving both skybox AND Fresnel IBL reflections
 *  - Anti-tiled dual-scale rotated Poly Haven aerial PBR terrain (diffuse + normal + roughness)
 *  - True glTF PBR Metallic-Roughness + ORM (AO/Roughness/Metallic) shader on all 22 CC0 .a3m models
 *  - 9-tap soft PCF directional shadows on terrain, buildings, vehicles, turrets, ships, trees & rocks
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
uniform sampler2D uEnvMap;
uniform vec3 uSkyZenith;
uniform vec3 uSkyHorizon;
uniform vec3 uSunDir;
uniform vec3 uSunColor;
uniform float uTime;
uniform float uCloudCov;
uniform float uNightFactor;
uniform int uOpticsMode;
out vec4 FragColor;

vec3 srgbToLin(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }

vec3 acesToneMap(vec3 x) {
    return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
}

vec3 sampleEquirect(vec3 dir, float drift) {
    vec3 d = normalize(dir);
    vec2 uv = vec2(atan(d.z, d.x) * 0.15915494 + 0.5 + drift, 0.5 - asin(clamp(d.y, -1.0, 1.0)) * 0.31830989);
    return pow(max(texture(uEnvMap, uv).rgb, vec3(0.0)), vec3(2.2));
}

void main() {
    vec3 dir = normalize(vDir);
    vec3 sDir = normalize(uSunDir);
    float h = clamp(dir.y, 0.0, 1.0);
    float sunAmt = max(dot(dir, sDir), 0.0);

    // Crisp 2048x1024 photographic Poly Haven pure-sky panorama with gentle cloud drift!
    float drift = uTime * 0.00045;
    vec3 envPhoto = sampleEquirect(dir, drift);
    vec3 atmos = mix(srgbToLin(uSkyHorizon), srgbToLin(uSkyZenith), pow(h, 0.56));

    // Preserve vivid natural blue sky & bright sunlit clouds on clear days; keep night sky deep midnight navy!
    float weatherTint = clamp((uCloudCov - 0.35) * 1.15, 0.0, 0.72);
    float nightGain = mix(1.0, 0.14, uNightFactor);
    vec3 col = mix(envPhoto * 0.86, envPhoto * mix(vec3(1.0), atmos * 1.08, 0.58), weatherTint) * nightGain;
    // Slight clear-day saturation lift so azure sky stays crisp after ACES tone mapping
    float lum = dot(col, vec3(0.2126, 0.7152, 0.0722));
    col = max(mix(vec3(lum), col, mix(1.24, 1.0, max(weatherTint, uNightFactor))), vec3(0.0));
    // Fade only below the horizon (dir.y < 0) so downward chase cameras never show a blurry upside-down cloud mirror
    float nadirFade = 1.0 - smoothstep(-0.22, 0.04, dir.y);
    vec3 horizonHaze = srgbToLin(uSkyHorizon) * mix(0.86, 0.06, uNightFactor);
    col = mix(col, horizonHaze, nadirFade * 0.88);
    // Keep subtle horizon aerial seam right at dir.y == 0 without washing out horizon cumulus clouds
    col = mix(col, horizonHaze, (1.0 - smoothstep(-0.02, 0.05, dir.y)) * 0.24);

    // Subtle atmospheric Mie solar corona aligned with the real sky sun (no fake sun punching through storms/double disc!)
    float clearSun = pow(clamp(1.0 - uCloudCov, 0.0, 1.0), 3.0) * (1.0 - uNightFactor * 0.96);
    col += srgbToLin(uSunColor) * (pow(sunAmt, 16.0) * 0.12 + pow(sunAmt, 96.0) * 0.14) * clearSun;

    if (uOpticsMode == 1 || uOpticsMode == 2) {
        col = vec3(dot(col, vec3(0.299, 0.587, 0.114)) * 0.16);
    } else {
        col = pow(acesToneMap(col * 1.00), vec3(1.0 / 2.2));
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
uniform int uBiome;
uniform int uUseShadow;
uniform float uShadowSize;
uniform sampler2D uShadowMap;
uniform sampler2D uEnvMap;
uniform sampler2D uTexA;
uniform sampler2D uTexB;
uniform sampler2D uTexC;
uniform sampler2D uNormA;
uniform sampler2D uNormB;
uniform sampler2D uRoughA;
uniform sampler2D uRoughB;
uniform int uOpticsMode;
uniform float uNightFactor;

out vec4 FragColor;

float hash21(vec2 p) {
    p = fract(p * vec2(127.1, 311.7));
    p += dot(p, p + 43.21);
    return fract(p.x * p.y);
}

float noise(vec2 p) {
    vec2 i = floor(p); vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash21(i), hash21(i + vec2(1.0, 0.0)), u.x),
               mix(hash21(i + vec2(0.0, 1.0)), hash21(i + vec2(1.0, 1.0)), u.x), u.y);
}

vec3 perturbNormal(vec3 n, vec3 p, vec2 uv, vec3 mapN, float strength) {
    vec3 dp1 = dFdx(p);
    vec3 dp2 = dFdy(p);
    vec2 duv1 = dFdx(uv);
    vec2 duv2 = dFdy(uv);
    vec3 dp2perp = cross(dp2, n);
    vec3 dp1perp = cross(n, dp1);
    vec3 T = dp2perp * duv1.x + dp1perp * duv2.x;
    vec3 B = dp2perp * duv1.y + dp1perp * duv2.y;
    float invmax = inversesqrt(max(dot(T, T), dot(B, B)) + 1e-8);
    mat3 TBN = mat3(T * invmax, B * invmax, n);
    return normalize(TBN * normalize(mix(vec3(0.0, 0.0, 1.0), mapN, strength)));
}

vec3 sampleEquirect(vec3 dir) {
    vec3 d = normalize(dir);
    vec2 uv = vec2(atan(d.z, d.x) * 0.15915494 + 0.5, 0.5 - asin(clamp(d.y, -1.0, 1.0)) * 0.31830989);
    return pow(max(texture(uEnvMap, uv).rgb, vec3(0.0)), vec3(2.2));
}

float computeShadow(vec4 sc, float ndl) {
    if (uUseShadow == 0) return 1.0;
    vec3 p = sc.xyz / sc.w * 0.5 + 0.5;
    if (p.x < 0.0 || p.x > 1.0 || p.y < 0.0 || p.y > 1.0 || p.z > 1.0) return 1.0;
    float bias = max(0.0024 * (1.0 - ndl), 0.0006);
    vec2 texel = vec2(1.0 / max(uShadowSize, 512.0));
    float sum = 0.0;
    for (int x = -1; x <= 1; x++) {
        for (int y = -1; y <= 1; y++) {
            float d = texture(uShadowMap, p.xy + vec2(x, y) * texel * 1.2).r;
            sum += (p.z - bias > d) ? 0.28 : 1.0;
        }
    }
    return sum / 9.0;
}

vec3 srgbToLin(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }

vec3 acesToneMap(vec3 x) {
    return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
}

vec3 sampleAntiTiled(sampler2D tex, vec2 wp, float freq, float blendN) {
    mat2 rot = mat2(0.80, -0.60, 0.60, 0.80);
    vec3 a = texture(tex, wp * freq).rgb;
    vec3 b = texture(tex, (rot * wp) * (freq * 0.37) + vec2(0.37, 0.71)).rgb;
    return mix(a, b, blendN);
}

void main() {
    vec3 baseN = normalize(vNormal);
    float h = vWorldPos.y;
    float slope = baseN.y;
    // Low-frequency world variation breaks ALL tile repetition from any altitude!
    float macro = noise(vWorldPos.xz * 0.011);
    float tintVar = 0.84 + 0.28 * noise(vWorldPos.xz * 0.0045 + vec2(7.3, 19.1));

    vec2 uvMain = vWorldPos.xz * 0.036;
    vec2 uvCliff = (abs(baseN.x) > abs(baseN.z)) ? vec2(vWorldPos.z * 0.034, h * 0.042) : vec2(vWorldPos.x * 0.034, h * 0.042);

    vec3 colA = srgbToLin(sampleAntiTiled(uTexA, vWorldPos.xz, 0.040, macro));
    vec3 colB = srgbToLin((uBiome == 1) ? texture(uTexB, uvCliff).rgb : sampleAntiTiled(uTexB, vWorldPos.xz, 0.034, macro));
    vec3 colC = srgbToLin(sampleAntiTiled(uTexC, vWorldPos.xz, 0.032, 1.0 - macro));

    vec3 nMapA = texture(uNormA, uvMain).rgb * 2.0 - 1.0;
    vec3 nMapB = texture(uNormB, (uBiome == 1) ? uvCliff : uvMain * 0.92).rgb * 2.0 - 1.0;
    float roughA = texture(uRoughA, uvMain).r;
    float roughB = texture(uRoughB, (uBiome == 1) ? uvCliff : uvMain * 0.92).r;

    vec3 albedo = colA;
    float rough = roughA;
    vec3 nMap = nMapA;
    vec2 nUv = uvMain;
    vec3 emissive = vec3(0.0);
    float wetBoost = 0.0;

    if (uBiome == 0) {
        // Coast: real wet beach sand -> coastal turf -> cliff rock
        float isGrass = smoothstep(3.0, 9.0, h) * smoothstep(0.68, 0.88, slope);
        float isRock = smoothstep(0.80, 0.56, slope);
        float wetness = 1.0 - smoothstep(-0.2, 2.5, h);
        albedo = mix(colA * mix(1.0, 0.42, wetness), colB, isGrass);
        albedo = mix(albedo, colC, isRock) * tintVar;
        rough = mix(mix(roughA, 0.14, wetness), roughB, isRock);
        wetBoost = wetness * 0.72;
        nMap = mix(nMapA, nMapB, isRock);
        nUv = mix(uvMain, uvCliff, isRock);
    } else if (uBiome == 1) {
        // Desert: real aerial dunes + stratified sandstone mesas + oasis lagoon
        float isCliff = smoothstep(0.88, 0.62, slope);
        albedo = mix(colA, colB, isCliff) * tintVar;
        rough = mix(roughA, roughB, isCliff);
        nMap = mix(nMapA, nMapB, isCliff);
        nUv = mix(uvMain, uvCliff, isCliff);
        float dOasis = length(vWorldPos.xz - vec2(250.0, 40.0));
        if (dOasis < 18.0) {
            albedo = mix(vec3(0.015, 0.12, 0.16), albedo * vec3(0.45, 0.68, 0.35), smoothstep(9.0, 18.0, dOasis));
            rough = mix(0.06, rough, smoothstep(8.0, 13.0, dOasis));
            wetBoost = (1.0 - smoothstep(8.0, 13.0, dOasis)) * 0.9;
        }
    } else if (uBiome == 2) {
        // City: real aerial asphalt roads + crisp yellow/white markings + brushed concrete plazas + park grass
        float gx = abs(mod(vWorldPos.x + 52.0, 104.0) - 52.0);
        float gz = abs(mod(vWorldPos.z + 52.0, 104.0) - 52.0);
        bool onRoad = (gx < 13.5 || gz < 13.5);
        if (onRoad) {
            albedo = srgbToLin(texture(uTexA, vWorldPos.xz * 0.085).rgb) * 0.72;
            rough = clamp(roughA * 0.85, 0.22, 0.92);
            float dashX = step(0.45, fract(vWorldPos.z * 0.11));
            float dashZ = step(0.45, fract(vWorldPos.x * 0.11));
            if ((gx < 0.32 && dashX > 0.5) || (gz < 0.32 && dashZ > 0.5)) albedo = srgbToLin(vec3(0.88, 0.72, 0.18));
            if ((gx > 12.1 && gx < 12.6) || (gz > 12.1 && gz < 12.6)) albedo = srgbToLin(vec3(0.84, 0.84, 0.84));
            float lamp = smoothstep(8.5, 0.4, length(vec2(mod(gx, 26.0) - 13.0, mod(vWorldPos.z, 36.0) - 18.0)));
            emissive = vec3(1.0, 0.72, 0.34) * lamp * uNightFactor * 0.75;
            wetBoost = clamp(uFogDensity * 80.0, 0.0, 0.35);
        } else {
            albedo = srgbToLin(sampleAntiTiled(uTexB, vWorldPos.xz, 0.055, macro)) * 0.75;
            rough = roughB;
            if (length(vWorldPos.xz) < 42.0) {
                albedo = colC * vec3(0.75, 1.0, 0.72);
                rough = 0.88;
            }
        }
    } else {
        // Mountain: real aerial alpine grass-rock -> dark granite cliffs -> aerial snowfields
        float isRock = clamp(smoothstep(34.0, 72.0, h) + smoothstep(0.84, 0.58, slope), 0.0, 1.0);
        float isSnow = smoothstep(60.0, 95.0, h) * smoothstep(0.55, 0.80, slope);
        albedo = mix(colA, colB, isRock);
        albedo = mix(albedo, colC, clamp(isSnow, 0.0, 1.0)) * tintVar;
        rough = mix(mix(roughA, roughB, isRock), 0.42, isSnow);
        nMap = mix(nMapA, nMapB, isRock);
        nUv = mix(uvMain, uvCliff, isRock);
    }

    vec3 n = perturbNormal(baseN, vWorldPos, nUv, nMap, 0.65);
    vec3 lDir = normalize(uSunDir);
    vec3 vDir = normalize(uCamPos - vWorldPos);
    float ndl = max(dot(n, lDir), 0.0);
    float ndv = max(dot(n, vDir), 0.0);
    float shadow = computeShadow(vShadowCoord, ndl);

    float specPow = mix(128.0, 12.0, clamp(rough, 0.05, 1.0));
    float spec = pow(max(dot(n, normalize(lDir + vDir)), 0.0), specPow) * (0.14 + wetBoost * 0.95) * shadow;
    vec3 envRefl = sampleEquirect(reflect(-vDir, n)) * (0.04 + wetBoost * 0.82) * pow(1.0 - ndv, 4.0);
    float slopeAo = mix(0.66, 1.0, smoothstep(0.32, 0.88, slope));
    vec3 amb = srgbToLin(uAmbientColor) * slopeAo * 0.95;

    vec3 lit = albedo * (amb + srgbToLin(uSunColor) * (uSunIntensity * 1.35 * ndl * shadow)) +
               srgbToLin(uSunColor) * spec * uSunIntensity + envRefl + emissive;

    // Distance aerial perspective + exponential valley height fog
    float dist = length(uCamPos - vWorldPos);
    float heightFactor = exp(-max(0.0, h - 4.0) * 0.015);
    float fogAmt = 1.0 - exp(-pow(dist * uFogDensity * (0.76 + 0.42 * heightFactor), 1.36));
    vec3 fogLin = srgbToLin(uFogColor);
    vec3 finalCol = mix(lit, fogLin, clamp(fogAmt, 0.0, 1.0));

    if (uOpticsMode == 1 || uOpticsMode == 2) {
        finalCol = vec3(clamp(0.08 + ndl * 0.14 + (uBiome == 1 ? 0.08 : 0.0) - fogAmt * 0.04, 0.02, 0.35));
    } else {
        finalCol = pow(acesToneMap(finalCol * 1.18), vec3(1.0 / 2.2));
    }
    FragColor = vec4(finalCol, 1.0);
}
"""

    const val LIT_VERT = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aUv;
uniform mat4 uModel;
uniform mat4 uVP;
uniform mat4 uLightVP;
out vec3 vWorldPos;
out vec3 vNormal;
out vec2 vUv;
out vec4 vShadowCoord;
void main() {
    vec4 wp = uModel * vec4(aPos, 1.0);
    vWorldPos = wp.xyz;
    vec3 c0 = uModel[0].xyz;
    vec3 c1 = uModel[1].xyz;
    vec3 c2 = uModel[2].xyz;
    vNormal = mat3(c0 / max(dot(c0, c0), 1e-6), c1 / max(dot(c1, c1), 1e-6), c2 / max(dot(c2, c2), 1e-6)) * aNormal;
    vUv = aUv;
    vShadowCoord = uLightVP * wp;
    gl_Position = uVP * wp;
}
"""

    const val LIT_FRAG = """#version 300 es
precision highp float;
in vec3 vWorldPos;
in vec3 vNormal;
in vec2 vUv;
in vec4 vShadowCoord;

uniform vec4 uColor;
uniform float uEmissive;
uniform float uMetallic;
uniform float uRoughness;
uniform int uTexMode;      // 0=solid, 1=world-uv glass tower, 2=world-uv concrete, 3=glTF PBR .a3m (diff+norm+ORM), 4=helipad
uniform float uNightFactor;
uniform float uThermalHeat;
uniform int uOpticsMode;
uniform vec3 uCamPos;
uniform vec3 uSunDir;
uniform vec3 uSunColor;
uniform float uSunIntensity;
uniform vec3 uAmbientColor;
uniform vec3 uFogColor;
uniform float uFogDensity;
uniform int uUseShadow;
uniform float uShadowSize;
uniform sampler2D uShadowMap;
uniform sampler2D uEnvMap;
uniform sampler2D uAlbedoTex;
uniform sampler2D uNormalTex;
uniform sampler2D uOrmTex;

out vec4 FragColor;

float hash21(vec2 p) {
    p = fract(p * vec2(234.34, 435.345));
    p += dot(p, p + 34.23);
    return fract(p.x * p.y);
}

vec3 srgbToLin(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }

vec3 acesToneMap(vec3 x) {
    return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
}

vec3 perturbNormal(vec3 n, vec3 p, vec2 uv, vec3 mapN, float strength) {
    vec3 dp1 = dFdx(p);
    vec3 dp2 = dFdy(p);
    vec2 duv1 = dFdx(uv);
    vec2 duv2 = dFdy(uv);
    vec3 dp2perp = cross(dp2, n);
    vec3 dp1perp = cross(n, dp1);
    vec3 T = dp2perp * duv1.x + dp1perp * duv2.x;
    vec3 B = dp2perp * duv1.y + dp1perp * duv2.y;
    float invmax = inversesqrt(max(dot(T, T), dot(B, B)) + 1e-8);
    mat3 TBN = mat3(T * invmax, B * invmax, n);
    return normalize(TBN * normalize(mix(vec3(0.0, 0.0, 1.0), mapN, strength)));
}

vec3 sampleEquirect(vec3 dir) {
    vec3 d = normalize(dir);
    vec2 uv = vec2(atan(d.z, d.x) * 0.15915494 + 0.5, 0.5 - asin(clamp(d.y, -1.0, 1.0)) * 0.31830989);
    return pow(max(texture(uEnvMap, uv).rgb, vec3(0.0)), vec3(2.2));
}

float computeShadow(vec4 sc, float ndl) {
    if (uUseShadow == 0) return 1.0;
    vec3 p = sc.xyz / sc.w * 0.5 + 0.5;
    if (p.x < 0.0 || p.x > 1.0 || p.y < 0.0 || p.y > 1.0 || p.z > 1.0) return 1.0;
    float bias = max(0.0028 * (1.0 - ndl), 0.0007);
    vec2 texel = vec2(1.0 / max(uShadowSize, 512.0));
    float sum = 0.0;
    for (int x = -1; x <= 1; x++) {
        for (int y = -1; y <= 1; y++) {
            float d = texture(uShadowMap, p.xy + vec2(x, y) * texel * 1.15).r;
            sum += (p.z - bias > d) ? 0.30 : 1.0;
        }
    }
    return sum / 9.0;
}

void main() {
    vec3 baseN = normalize(vNormal);
    vec3 n = baseN;
    vec3 albedo = srgbToLin(uColor.rgb);
    float metal = uMetallic;
    float rough = clamp(uRoughness, 0.06, 1.0);
    float ao = 1.0;
    vec3 em = albedo * uEmissive;

    if (uTexMode == 1 || uTexMode == 2) {
        // Real Poly Haven concrete facade / skyscraper glass curtain wall scaled to true 3.6m floors!
        if (abs(baseN.y) < 0.5) {
            vec2 wUv = ((abs(baseN.x) > 0.5) ? vWorldPos.zy : vWorldPos.xy) * vec2(0.085, 0.085);
            vec3 texC = srgbToLin(texture(uAlbedoTex, wUv).rgb);
            vec3 nMap = texture(uNormalTex, wUv).rgb * 2.0 - 1.0;
            n = perturbNormal(baseN, vWorldPos, wUv, nMap, 0.55);
            albedo = mix(albedo, texC, 0.85);
            if (uTexMode == 1) {
                // Architectural reflective glass mullion grid
                vec2 winUv = ((abs(baseN.x) > 0.5) ? vWorldPos.zy : vWorldPos.xy) * vec2(0.28, 0.27);
                vec2 f = fract(winUv);
                bool pane = (f.x > 0.12 && f.x < 0.88 && f.y > 0.18 && f.y < 0.88);
                if (pane) {
                    metal = 0.78; rough = 0.10;
                    albedo = mix(albedo * 0.45, vec3(0.04, 0.09, 0.14), 0.72);
                    vec2 cell = floor(winUv);
                    float winOn = step(0.56, hash21(cell + floor(vWorldPos.xz * 0.03))) * (0.06 + 0.94 * uNightFactor);
                    vec3 glow = mix(vec3(1.0, 0.72, 0.35), vec3(0.55, 0.78, 1.0), step(0.75, hash21(cell * 1.9)));
                    em += glow * winOn * 0.95;
                } else {
                    metal = 0.32; rough = 0.48;
                }
            } else {
                rough = clamp(texture(uOrmTex, wUv).r, 0.35, 0.95);
            }
        } else {
            albedo = srgbToLin(texture(uAlbedoTex, vWorldPos.xz * 0.08).rgb) * 0.42;
            rough = 0.82;
        }
    } else if (uTexMode == 3) {
        // Real CC0 glTF PBR asset: Diffuse + Tangent-Space Normal + ORM (R=AO, G=Roughness, B=Metallic)!
        vec3 texD = srgbToLin(texture(uAlbedoTex, vUv).rgb);
        vec3 nMap = texture(uNormalTex, vUv).rgb * 2.0 - 1.0;
        vec3 orm = texture(uOrmTex, vUv).rgb;
        albedo = texD * srgbToLin(uColor.rgb);
        ao = mix(0.45, 1.0, orm.r);
        rough = clamp(orm.g, 0.08, 0.96);
        metal = clamp(orm.b, 0.0, 0.98);
        n = perturbNormal(baseN, vWorldPos, vUv, nMap, 0.82);
    } else if (uTexMode == 4) {
        albedo = srgbToLin(texture(uAlbedoTex, vUv).rgb);
        rough = 0.82;
    }

    vec3 lDir = normalize(uSunDir);
    vec3 vDir = normalize(uCamPos - vWorldPos);
    vec3 hDir = normalize(lDir + vDir);
    float ndl = max(dot(n, lDir), 0.0);
    float ndv = max(dot(n, vDir), 0.0);
    float ndh = max(dot(n, hDir), 0.0);
    float shadow = (uEmissive > 0.5) ? 1.0 : computeShadow(vShadowCoord, ndl);

    // True PBR Schlick Fresnel + Energy-Conserving Specular + Equirectangular Sky IBL!
    vec3 f0 = mix(vec3(0.04), albedo, metal);
    vec3 fresnel = f0 + (max(vec3(1.0 - rough), f0) - f0) * pow(1.0 - ndv, 5.0);
    float specPow = mix(196.0, 10.0, rough * rough);
    float specNorm = (specPow + 2.0) * 0.125;
    vec3 directSpec = fresnel * pow(ndh, specPow) * specNorm * 0.35 * ndl * shadow * srgbToLin(uSunColor) * uSunIntensity;

    vec3 kD = (vec3(1.0) - fresnel) * (1.0 - metal);
    vec3 diffuse = kD * albedo * srgbToLin(uSunColor) * (uSunIntensity * 1.45 * ndl * shadow);

    vec3 reflDir = reflect(-vDir, n);
    vec3 ibl = sampleEquirect(reflDir);
    vec3 ambientDiff = kD * albedo * mix(srgbToLin(uAmbientColor), ibl * 0.55, 0.38) * ao;
    vec3 ambientSpec = ibl * fresnel * (1.0 - rough * 0.72) * ao;

    vec3 lit = ambientDiff + ambientSpec + diffuse + directSpec + em;

    float dist = length(uCamPos - vWorldPos);
    float fogAmt = 1.0 - exp(-pow(dist * uFogDensity, 1.36));
    vec3 finalCol = mix(lit, srgbToLin(uFogColor), clamp(fogAmt, 0.0, 1.0));

    if (uOpticsMode == 1 || uOpticsMode == 2) {
        finalCol = vec3(clamp(uThermalHeat * 0.55 + uEmissive * 0.35, 0.05, 1.0));
    } else {
        finalCol = pow(acesToneMap(finalCol * 1.18), vec3(1.0 / 2.2));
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
    float y = 0.0; float dx = 0.0; float dz = 0.0;

    float p1 = x * 0.045 + z * 0.020 + uTime * 1.15;
    y += 0.55 * sin(p1); dx += 0.55 * 0.045 * cos(p1); dz += 0.55 * 0.020 * cos(p1);

    float p2 = -x * 0.028 + z * 0.062 + uTime * 1.55;
    y += 0.34 * sin(p2); dx += 0.34 * -0.028 * cos(p2); dz += 0.34 * 0.062 * cos(p2);

    float p3 = x * 0.095 - z * 0.048 + uTime * 2.10;
    y += 0.19 * sin(p3); dx += 0.19 * 0.095 * cos(p3); dz += 0.19 * -0.048 * cos(p3);

    float p4 = x * 0.150 + z * 0.130 + uTime * 2.65;
    y += 0.10 * sin(p4); dx += 0.10 * 0.150 * cos(p4); dz += 0.10 * 0.130 * cos(p4);

    vWorldPos = vec3(x, y, z);
    vNormal = normalize(vec3(-dx, 1.0, -dz));
    vCrest = smoothstep(0.32, 1.05, y);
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
uniform vec3 uFogColor;
uniform float uFogDensity;
uniform float uTime;
uniform sampler2D uEnvMap;
uniform sampler2D uWaterNormalTex;
uniform int uOpticsMode;

out vec4 FragColor;

vec3 srgbToLin(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }

vec3 acesToneMap(vec3 x) {
    return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
}

vec3 sampleEquirect(vec3 dir) {
    vec3 d = normalize(dir);
    vec2 uv = vec2(atan(d.z, d.x) * 0.15915494 + 0.5, 0.5 - asin(clamp(d.y, -1.0, 1.0)) * 0.31830989);
    return pow(max(texture(uEnvMap, uv).rgb, vec3(0.0)), vec3(2.2));
}

void main() {
    vec2 uv1 = vWorldPos.xz * 0.032 + vec2(uTime * 0.024, uTime * 0.015);
    vec2 uv2 = vWorldPos.xz * 0.074 - vec2(uTime * 0.019, -uTime * 0.031);
    vec3 wn1 = texture(uWaterNormalTex, uv1).rgb * 2.0 - 1.0;
    vec3 wn2 = texture(uWaterNormalTex, uv2).rgb * 2.0 - 1.0;
    vec3 rip = (wn1 + wn2) * 0.5;
    vec3 n = normalize(vNormal + vec3(rip.x * 0.38, 0.0, rip.y * 0.38));

    vec3 v = normalize(uCamPos - vWorldPos);
    vec3 l = normalize(uSunDir);
    vec3 refl = reflect(-v, n);

    // Real 360° Poly Haven cloud/sky reflection across sparkling ocean waves!
    float fresnel = mix(0.04, 0.96, pow(1.0 - max(dot(n, v), 0.0), 4.5));
    vec3 reflSky = sampleEquirect(refl);
    vec3 deepWater = vec3(0.005, 0.030, 0.065);
    vec3 shallowTeal = vec3(0.012, 0.13, 0.15);
    float sss = pow(max(dot(-v, l), 0.0), 3.0) * vCrest * 0.55;
    vec3 waterCol = mix(deepWater, shallowTeal, 0.25 + vCrest * 0.55) + vec3(0.015, 0.16, 0.14) * sss;
    waterCol = mix(waterCol, reflSky, fresnel);

    float spec = pow(max(dot(n, normalize(l + v)), 0.0), 280.0) * 3.8 * uSunIntensity;
    waterCol += srgbToLin(uSunColor) * spec;

    float foamNoise = smoothstep(0.45, 0.85, wn1.x * 0.5 + 0.5);
    float foam = smoothstep(0.58, 0.95, vCrest + foamNoise * 0.18);
    waterCol = mix(waterCol, vec3(0.75, 0.82, 0.88), foam * 0.68);

    float dist = length(uCamPos - vWorldPos);
    float fogAmt = 1.0 - exp(-pow(dist * uFogDensity, 1.36));
    vec3 finalCol = mix(waterCol, srgbToLin(uFogColor), clamp(fogAmt, 0.0, 1.0));

    if (uOpticsMode == 1 || uOpticsMode == 2) {
        finalCol = vec3(0.06 + foam * 0.06);
    } else {
        finalCol = pow(acesToneMap(finalCol * 1.18), vec3(1.0 / 2.2));
    }
    FragColor = vec4(finalCol, 0.94);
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
    gl_PointSize = clamp(aSize * uScreenHeight / max(clip.w, 0.8), 2.0, 148.0);
    vColor = aColor;
}
"""

    const val PARTICLE_FRAG = """#version 300 es
precision mediump float;
in vec4 vColor;
uniform sampler2D uSpriteTex;
out vec4 FragColor;
void main() {
    vec4 tex = texture(uSpriteTex, gl_PointCoord);
    float alpha = tex.a * vColor.a;
    if (alpha < 0.02) discard;
    FragColor = vec4(tex.rgb * vColor.rgb, alpha);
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
uniform int uOpticsMode;
uniform float uDamageFlash;
uniform float uTime;
out vec4 FragColor;

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

void main() {
    vec3 col = texture(uSceneTex, vUv).rgb;
    float r = length(vUv - 0.5);

    if (uOpticsMode == 0) {
        // Scene FBO is already ACES-tonemapped & sRGB-encoded per pass (zero RGBA8 banding / HDR clip)
        col *= 1.0 - smoothstep(0.46, 0.94, r) * 0.22;
    } else if (uOpticsMode == 1) {
        float lum = clamp(pow(dot(col, vec3(0.299, 0.587, 0.114)) * 2.2, 0.65), 0.0, 1.0);
        col = vec3(clamp(lum + (hash21(vUv * 420.0 + uTime) - 0.5) * 0.035, 0.0, 1.0));
        col *= 1.0 - smoothstep(0.42, 0.85, r) * 0.35;
    } else if (uOpticsMode == 2) {
        float lum = clamp(1.0 - pow(dot(col, vec3(0.299, 0.587, 0.114)) * 2.2, 0.65), 0.0, 1.0);
        col = vec3(clamp(lum + (hash21(vUv * 420.0 + uTime) - 0.5) * 0.035, 0.0, 1.0));
        col *= 1.0 - smoothstep(0.42, 0.85, r) * 0.35;
    } else {
        float lum = clamp(pow(dot(col, vec3(0.25, 0.65, 0.10)) * 1.45 + 0.03, 0.72), 0.0, 1.0);
        float g = clamp(lum * (0.94 + 0.06 * sin(vUv.y * 540.0)) + (hash21(vUv * 380.0 + uTime * 3.0) - 0.5) * 0.06, 0.0, 1.0);
        col = vec3(g * 0.22, g, g * 0.34);
        col *= 1.0 - smoothstep(0.38, 0.78, r) * 0.62;
    }

    if (uDamageFlash > 0.01) {
        col = mix(col, vec3(0.95, 0.18, 0.14), smoothstep(0.20, 0.72, r) * uDamageFlash * 0.55);
    }
    FragColor = vec4(col, 1.0);
}
"""
}
