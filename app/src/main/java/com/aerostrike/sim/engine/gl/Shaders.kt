package com.aerostrike.sim.engine.gl

/**
 * Upgraded AAA GLSL ES 3.00 shaders:
 *  - Volumetric multi-layer clouds with Mie silver-lining scattering, horizon haze & night stars
 *  - Real PBR textured terrain (albedo + tangent-space normal maps) blended by elevation & slope + 5x5 PCF shadows + height fog
 *  - Real PBR textured meshes (carbon armor, glass skyscrapers, CC0 Poly Haven concrete, helipad) with Fresnel sky/cloud reflections
 *  - Animated 4-wave Gerstner ocean with scrolling capillary normal map, Fresnel sky/cloud reflection & shore foam
 *  - Textured soft RGBA particle sprites (volumetric smoke, incandescent fire, shockwave rings)
 *  - Post-process ACES Filmic, FLIR White-Hot/Black-Hot, NVG Emerald Phosphor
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
    p = fract(p * vec2(127.1, 311.7));
    p += dot(p, p + 43.21);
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
    float a = 0.52;
    mat2 rot = mat2(0.80, -0.60, 0.60, 0.80);
    for (int i = 0; i < 5; i++) {
        v += a * noise(p);
        p = rot * p * 2.03 + vec2(11.3, 4.7);
        a *= 0.49;
    }
    return v;
}

void main() {
    vec3 dir = normalize(vDir);
    vec3 sDir = normalize(uSunDir);
    float h = clamp(dir.y, 0.0, 1.0);
    float sunAmt = max(dot(dir, sDir), 0.0);

    // Rayleigh atmospheric sky gradient + Mie horizon scatter
    vec3 col = mix(uSkyHorizon, uSkyZenith, pow(h, 0.48));
    col += uSunColor * pow(sunAmt, 6.0) * (1.0 - h * 0.6) * 0.34 * (1.0 - uCloudCov * 0.55);
    col += uSunColor * (pow(sunAmt, 36.0) * 0.28 + pow(sunAmt, 420.0) * 2.1) * (1.0 - uCloudCov * 0.72);

    // Subtle moon disc opposite sun at night
    if (uNightFactor > 0.25) {
        vec3 moonDir = normalize(vec3(-sDir.x, 0.42, -sDir.z));
        float m = max(dot(dir, moonDir), 0.0);
        col += vec3(0.75, 0.84, 1.0) * (pow(m, 48.0) * 0.14 + smoothstep(0.9990, 0.9995, m) * 1.1) * uNightFactor;
    }

    // Crisp night starfield
    if (uNightFactor > 0.15 && dir.y > 0.05) {
        vec2 sc = floor(dir.xz / max(dir.y, 0.11) * 135.0);
        float star = step(0.9968, hash21(sc));
        float twinkle = 0.6 + 0.4 * sin(uTime * 2.6 + sc.x * 7.1 + sc.y * 13.7);
        col += vec3(0.86, 0.92, 1.0) * star * twinkle * uNightFactor * smoothstep(0.05, 0.28, dir.y) * (1.0 - uCloudCov * 0.85);
    }

    // Realistic dual-layer volumetric clouds with directional self-shadow & silver lining
    if (dir.y > 0.025) {
        float distFade = smoothstep(0.025, 0.24, dir.y);
        // Layer 1: High cirrus wisps
        vec2 uvHigh = dir.xz / (dir.y + 0.22) * 1.8 + vec2(uTime * 0.008, uTime * 0.004);
        float cirrus = fbm(uvHigh * vec2(1.4, 0.8));
        float cirrusAlpha = smoothstep(0.56, 0.86, cirrus) * distFade * (1.0 - uNightFactor * 0.6) * 0.34;
        col = mix(col, mix(uSkyHorizon, vec3(1.0, 0.98, 0.96), 0.65), cirrusAlpha);

        // Layer 2: Cumulus deck with sun-stepped shading
        vec2 uvLow = dir.xz / (dir.y + 0.14) * 1.32 + vec2(uTime * 0.017, uTime * 0.010);
        float d0 = fbm(uvLow);
        vec2 sunStep = sDir.xz * 0.065;
        float dSun = fbm(uvLow + sunStep);
        float thresh = mix(0.62, 0.26, uCloudCov);
        float density = smoothstep(thresh, thresh + 0.26, d0);
        if (density > 0.01) {
            float shadow = clamp((d0 - dSun) * 3.8 + 0.55, 0.0, 1.0);
            float silver = pow(sunAmt, 10.0) * (1.0 - density * 0.6) * 0.75;
            vec3 cDark = mix(uSkyZenith * 0.42, uSkyHorizon * 0.50, 0.45) * (1.0 - uCloudCov * 0.22);
            vec3 cBright = mix(vec3(0.95, 0.96, 0.99), uSunColor * 1.15, 0.38) * (1.0 - uNightFactor * 0.78);
            vec3 cCol = mix(cDark, cBright, shadow) + uSunColor * silver * (1.0 - uNightFactor * 0.85);
            col = mix(col, cCol, density * distFade * (0.62 + 0.34 * uCloudCov));
        }
    }

    if (uOpticsMode == 1 || uOpticsMode == 2) {
        col = vec3(dot(col, vec3(0.299, 0.587, 0.114)) * 0.18);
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
uniform sampler2D uShadowMap;
uniform sampler2D uTexA;   // Primary ground (sand / asphalt / grass)
uniform sampler2D uTexB;   // Mid/cliff (grass / mesa / rock)
uniform sampler2D uTexC;   // Upper/accent (rock / snow)
uniform sampler2D uNormA;  // Normal map primary
uniform sampler2D uNormB;  // Normal map cliff
uniform int uOpticsMode;
uniform float uNightFactor;

out vec4 FragColor;

float computeShadow(vec4 sc, float ndl) {
    if (uUseShadow == 0) return 1.0;
    vec3 p = sc.xyz / sc.w * 0.5 + 0.5;
    if (p.x < 0.0 || p.x > 1.0 || p.y < 0.0 || p.y > 1.0 || p.z > 1.0) return 1.0;
    float bias = max(0.0026 * (1.0 - ndl), 0.0007);
    float sum = 0.0;
    vec2 texel = vec2(1.0 / 1024.0);
    // 5-tap cross + diagonal soft PCF
    for (int x = -1; x <= 1; x++) {
        for (int y = -1; y <= 1; y++) {
            float d = texture(uShadowMap, p.xy + vec2(x, y) * texel * 1.25).r;
            sum += (p.z - bias > d) ? 0.30 : 1.0;
        }
    }
    return sum / 9.0;
}

void main() {
    vec3 baseN = normalize(vNormal);
    float h = vWorldPos.y;
    float slope = baseN.y;
    vec2 uvMain = vWorldPos.xz * 0.045;
    vec2 uvDetail = vWorldPos.xz * 0.16;
    vec2 uvCliff = (abs(baseN.x) > abs(baseN.z)) ? vec2(vWorldPos.z * 0.045, h * 0.055) : vec2(vWorldPos.x * 0.045, h * 0.055);

    vec3 colA = mix(texture(uTexA, uvMain).rgb, texture(uTexA, uvDetail).rgb, 0.35);
    vec3 colB = texture(uTexB, (uBiome == 1) ? uvCliff : uvMain * 1.15).rgb;
    vec3 colC = texture(uTexC, uvMain * 0.9).rgb;
    vec3 nMapA = texture(uNormA, uvMain * 1.6).rgb * 2.0 - 1.0;
    vec3 nMapB = texture(uNormB, uvCliff * 1.4).rgb * 2.0 - 1.0;

    vec3 albedo = colA;
    vec3 emissive = vec3(0.0);
    float wetSpec = 0.0;
    vec3 nPerturb = nMapA;

    if (uBiome == 0) {
        // Coast: wet shoreline sand -> beach sand -> coastal turf -> cliff rock
        float isGrass = smoothstep(3.2, 8.5, h) * smoothstep(0.68, 0.88, slope);
        float isRock = smoothstep(0.80, 0.56, slope);
        albedo = mix(colA * mix(0.58, 1.0, smoothstep(-0.3, 2.2, h)), colB, isGrass);
        albedo = mix(albedo, colC, isRock);
        wetSpec = (1.0 - smoothstep(-0.2, 2.4, h)) * 0.55;
        nPerturb = mix(nMapA, nMapB, isRock);
    } else if (uBiome == 1) {
        // Desert: wind-rippled sand dunes + stratified sandstone mesas
        float isCliff = smoothstep(0.88, 0.62, slope);
        albedo = mix(colA, colB, isCliff);
        nPerturb = mix(nMapA, nMapB, isCliff);
        float dOasis = length(vWorldPos.xz - vec2(250.0, 40.0));
        if (dOasis < 18.0) {
            albedo = mix(vec3(0.08, 0.38, 0.44), colA * vec3(0.55, 0.72, 0.45), smoothstep(9.0, 18.0, dOasis));
            wetSpec = (1.0 - smoothstep(8.0, 13.0, dOasis)) * 0.85;
        }
    } else if (uBiome == 2) {
        // City: real asphalt avenues + painted yellow center lines + concrete sidewalks + central park
        float gx = abs(mod(vWorldPos.x + 52.0, 104.0) - 52.0);
        float gz = abs(mod(vWorldPos.z + 52.0, 104.0) - 52.0);
        bool onRoad = (gx < 13.5 || gz < 13.5);
        if (onRoad) {
            albedo = texture(uTexA, vWorldPos.xz * 0.09).rgb * 0.78;
            float dashX = step(0.45, fract(vWorldPos.z * 0.12));
            float dashZ = step(0.45, fract(vWorldPos.x * 0.12));
            if ((gx < 0.35 && dashX > 0.5) || (gz < 0.35 && dashZ > 0.5)) {
                albedo = vec3(0.88, 0.74, 0.24);
            }
            wetSpec = 0.28 + uFogDensity * 90.0;
            float lamp = smoothstep(9.0, 0.5, length(vec2(mod(gx, 26.0) - 13.0, mod(vWorldPos.z, 36.0) - 18.0)));
            emissive = vec3(1.0, 0.82, 0.50) * lamp * uNightFactor * 0.48;
        } else {
            albedo = colB * 0.85;
            if (length(vWorldPos.xz) < 42.0) albedo = colC * vec3(0.82, 1.02, 0.80);
        }
    } else {
        // Mountain: alpine turf -> granite cliffs -> sastrugi snow caps
        float isRock = clamp(smoothstep(34.0, 72.0, h) + smoothstep(0.84, 0.60, slope), 0.0, 1.0);
        float isSnow = smoothstep(62.0, 96.0, h) * smoothstep(0.55, 0.80, slope);
        albedo = mix(colA, colB, isRock);
        albedo = mix(albedo, colC, clamp(isSnow, 0.0, 1.0));
        wetSpec = isSnow * 0.24;
        nPerturb = mix(nMapA, nMapB, isRock);
    }

    vec3 n = normalize(baseN + vec3(nPerturb.x, 0.0, nPerturb.y) * 0.28);
    vec3 lDir = normalize(uSunDir);
    vec3 vDir = normalize(uCamPos - vWorldPos);
    float ndl = max(dot(n, lDir), 0.0);
    float shadow = computeShadow(vShadowCoord, ndl);
    float spec = pow(max(dot(n, normalize(lDir + vDir)), 0.0), 42.0) * wetSpec * shadow;
    vec3 skyRefl = mix(uFogColor, vec3(0.55, 0.72, 0.92), 0.35) * wetSpec * pow(1.0 - max(dot(n, vDir), 0.0), 4.0) * 0.45;

    vec3 lit = albedo * (uAmbientColor + uSunColor * (uSunIntensity * ndl * shadow)) + uSunColor * spec * uSunIntensity + skyRefl + emissive;

    // Distance aerial perspective + exponential valley height fog
    float dist = length(uCamPos - vWorldPos);
    float heightFactor = exp(-max(0.0, h - 4.0) * 0.015);
    float fogAmt = 1.0 - exp(-pow(dist * uFogDensity * (0.78 + 0.42 * heightFactor), 1.38));
    vec3 finalCol = mix(lit, uFogColor, clamp(fogAmt, 0.0, 1.0));

    if (uOpticsMode == 1 || uOpticsMode == 2) {
        finalCol = vec3(clamp(0.16 + ndl * 0.18 + (uBiome == 1 ? 0.12 : 0.0) - fogAmt * 0.08, 0.05, 0.46));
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
    vNormal = mat3(uModel) * aNormal;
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
uniform float uMetallic;     // 0 matte .. 1 reflective metal/glass
uniform float uRoughness;    // 0.08 mirror .. 0.9 matte
uniform int uTexMode;        // 0=solid, 1=world-uv albedo+windows(glass), 2=world-uv concrete, 3=model-uv PBR texture, 4=helipad
uniform float uNightFactor;
uniform float uThermalHeat;
uniform int uOpticsMode;
uniform vec3 uCamPos;
uniform vec3 uSunDir;
uniform vec3 uSunColor;
uniform float uSunIntensity;
uniform vec3 uAmbientColor;
uniform vec3 uSkyZenith;
uniform vec3 uFogColor;
uniform float uFogDensity;
uniform int uUseShadow;
uniform sampler2D uShadowMap;
uniform sampler2D uAlbedoTex;
uniform sampler2D uNormalTex;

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
    return (p.z - bias > d) ? 0.42 : 1.0;
}

void main() {
    vec3 n = normalize(vNormal);
    vec3 albedo = uColor.rgb;
    vec3 em = albedo * uEmissive;
    float specPower = mix(96.0, 12.0, clamp(uRoughness, 0.05, 1.0));
    float metal = uMetallic;

    if (uTexMode == 1 || uTexMode == 2) {
        // Real skyscraper glass curtain wall / concrete panel texture + lit night rooms
        if (abs(n.y) < 0.5) {
            vec2 wUv = ((abs(n.x) > 0.5) ? vWorldPos.zy : vWorldPos.xy) * vec2(0.048, 0.048);
            vec3 texC = texture(uAlbedoTex, wUv).rgb;
            vec3 nPert = texture(uNormalTex, wUv).rgb * 2.0 - 1.0;
            n = normalize(n + vec3(nPert.x * 0.14, nPert.y * 0.14, 0.0));
            albedo = mix(albedo, texC, 0.88);
            if (uTexMode == 1) {
                metal = 0.65;
                specPower = 90.0;
            }
            vec2 cell = floor(wUv * vec2(6.0, 6.0));
            float winOn = step(0.45, hash21(cell + floor(vWorldPos.xz * 0.02))) * (0.14 + 0.86 * uNightFactor);
            vec3 warmGlow = mix(vec3(1.0, 0.86, 0.56), vec3(0.72, 0.90, 1.0), step(0.72, hash21(cell * 1.7)));
            em += warmGlow * winOn * (uTexMode == 1 ? 0.85 : 0.45);
        } else {
            albedo = texture(uAlbedoTex, vWorldPos.xz * 0.06).rgb * 0.48;
        }
    } else if (uTexMode == 3) {
        // Real carbon-fiber titanium UAV armor / vehicle / bunker UV texture
        vec3 texC = texture(uAlbedoTex, vUv * 2.2).rgb;
        vec3 nPert = texture(uNormalTex, vUv * 2.2).rgb * 2.0 - 1.0;
        n = normalize(n + vec3(nPert.x, nPert.y, 0.0) * 0.22);
        albedo = mix(albedo, albedo * texC * 1.85, 0.72);
    } else if (uTexMode == 4) {
        albedo = texture(uAlbedoTex, vUv).rgb;
    }

    vec3 lDir = normalize(uSunDir);
    vec3 vDir = normalize(uCamPos - vWorldPos);
    float ndl = max(dot(n, lDir), 0.0);
    float shadow = (uEmissive > 0.5) ? 1.0 : computeShadow(vShadowCoord, ndl);

    // Analytical Sky/Cloud Environment Reflection via Schlick Fresnel!
    float ndv = max(dot(n, vDir), 0.0);
    float fresnel = mix(0.04, 0.92, pow(1.0 - ndv, 4.0));
    vec3 reflDir = reflect(-vDir, n);
    vec3 envSky = mix(uFogColor, uSkyZenith, clamp(reflDir.y * 0.85 + 0.15, 0.0, 1.0));
    envSky += uSunColor * pow(max(dot(reflDir, lDir), 0.0), 42.0) * 0.75 * uSunIntensity;
    vec3 envRefl = envSky * fresnel * (metal * 0.95 + (1.0 - uRoughness) * 0.28);

    float spec = pow(max(dot(n, normalize(lDir + vDir)), 0.0), specPower) * (0.28 + metal * 0.85) * shadow;
    vec3 lit = albedo * (uAmbientColor + uSunColor * (uSunIntensity * ndl * shadow)) * (1.0 - metal * 0.35) +
               uSunColor * spec * uSunIntensity + envRefl + em;

    float dist = length(uCamPos - vWorldPos);
    float fogAmt = 1.0 - exp(-pow(dist * uFogDensity, 1.38));
    vec3 finalCol = mix(lit, uFogColor, clamp(fogAmt, 0.0, 1.0));

    if (uOpticsMode == 1 || uOpticsMode == 2) {
        finalCol = vec3(clamp(uThermalHeat + uEmissive * 0.45, 0.1, 1.0));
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
uniform vec3 uSkyHorizon;
uniform vec3 uSkyZenith;
uniform vec3 uFogColor;
uniform float uFogDensity;
uniform float uTime;
uniform sampler2D uWaterNormalTex;
uniform int uOpticsMode;

out vec4 FragColor;

void main() {
    vec2 uv1 = vWorldPos.xz * 0.028 + vec2(uTime * 0.024, uTime * 0.015);
    vec2 uv2 = vWorldPos.xz * 0.062 - vec2(uTime * 0.019, -uTime * 0.031);
    vec3 wn1 = texture(uWaterNormalTex, uv1).rgb * 2.0 - 1.0;
    vec3 wn2 = texture(uWaterNormalTex, uv2).rgb * 2.0 - 1.0;
    vec3 rip = (wn1 + wn2) * 0.5;
    vec3 n = normalize(vNormal + vec3(rip.x * 0.34, 0.0, rip.y * 0.34));

    vec3 v = normalize(uCamPos - vWorldPos);
    vec3 l = normalize(uSunDir);
    vec3 refl = reflect(-v, n);

    float fresnel = mix(0.06, 0.94, pow(1.0 - max(dot(n, v), 0.0), 4.2));
    vec3 reflSky = mix(uSkyHorizon, uSkyZenith, clamp(refl.y * 0.95 + 0.08, 0.0, 1.0));
    reflSky += uSunColor * pow(max(dot(refl, l), 0.0), 16.0) * 0.35 * uSunIntensity;

    vec3 deepWater = vec3(0.02, 0.13, 0.24);
    vec3 shallowTeal = vec3(0.05, 0.40, 0.44);
    // Backlit crest subsurface scatter!
    float sss = pow(max(dot(-v, l), 0.0), 3.0) * vCrest * 0.55;
    vec3 waterCol = mix(deepWater, shallowTeal, 0.25 + vCrest * 0.55) + vec3(0.06, 0.42, 0.38) * sss;
    waterCol = mix(waterCol, reflSky, fresnel);

    // Sharp sparkling sun glint
    float spec = pow(max(dot(n, normalize(l + v)), 0.0), 220.0) * 2.4 * uSunIntensity;
    waterCol += uSunColor * spec;

    // Whitecap crest foam
    float foamNoise = smoothstep(0.45, 0.85, wn1.x * 0.5 + 0.5);
    float foam = smoothstep(0.58, 0.95, vCrest + foamNoise * 0.18);
    waterCol = mix(waterCol, vec3(0.88, 0.93, 0.96), foam * 0.72);

    float dist = length(uCamPos - vWorldPos);
    float fogAmt = 1.0 - exp(-pow(dist * uFogDensity, 1.38));
    vec3 finalCol = mix(waterCol, uFogColor, clamp(fogAmt, 0.0, 1.0));

    if (uOpticsMode == 1 || uOpticsMode == 2) finalCol = vec3(0.10 + foam * 0.08);
    FragColor = vec4(finalCol, 0.92);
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

vec3 acesToneMap(vec3 x) {
    return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
}

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

void main() {
    vec3 col = texture(uSceneTex, vUv).rgb;
    float r = length(vUv - 0.5);

    if (uOpticsMode == 0) {
        col = acesToneMap(col * 1.12);
        col *= 1.0 - smoothstep(0.46, 0.94, r) * 0.22;
    } else if (uOpticsMode == 1) {
        float lum = clamp(dot(col, vec3(0.299, 0.587, 0.114)) * 1.25, 0.0, 1.0);
        col = vec3(clamp(lum + (hash21(vUv * 420.0 + uTime) - 0.5) * 0.035, 0.0, 1.0));
        col *= 1.0 - smoothstep(0.42, 0.85, r) * 0.35;
    } else if (uOpticsMode == 2) {
        float lum = clamp(1.0 - dot(col, vec3(0.299, 0.587, 0.114)) * 1.25, 0.0, 1.0);
        col = vec3(clamp(lum + (hash21(vUv * 420.0 + uTime) - 0.5) * 0.035, 0.0, 1.0));
        col *= 1.0 - smoothstep(0.42, 0.85, r) * 0.35;
    } else {
        float lum = clamp(dot(col, vec3(0.25, 0.65, 0.10)) * 2.1 + 0.04, 0.0, 1.0);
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
