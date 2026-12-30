package com.elkaddiri.rgaith.gl

import android.opengl.GLES30
import android.util.Log

class ShaderProgram(vertexSrc: String, fragmentSrc: String, private val name: String) {
    val id: Int
    private val uniformCache = HashMap<String, Int>()

    init {
        val vs = compile(GLES30.GL_VERTEX_SHADER, vertexSrc, "$name.vert")
        val fs = compile(GLES30.GL_FRAGMENT_SHADER, fragmentSrc, "$name.frag")
        id = GLES30.glCreateProgram()
        GLES30.glAttachShader(id, vs)
        GLES30.glAttachShader(id, fs)
        GLES30.glLinkProgram(id)
        val status = IntArray(1)
        GLES30.glGetProgramiv(id, GLES30.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(id)
            GLES30.glDeleteProgram(id)
            Log.e("GhaithShader", "Link error in $name: $log")
            throw RuntimeException("Shader link error in $name: $log")
        }
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
    }

    private fun compile(type: Int, src: String, label: String): Int {
        val s = GLES30.glCreateShader(type)
        GLES30.glShaderSource(s, src)
        GLES30.glCompileShader(s)
        val status = IntArray(1)
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(s)
            GLES30.glDeleteShader(s)
            Log.e("GhaithShader", "Compile error in $label: $log")
            throw RuntimeException("Shader compile error in $label: $log")
        }
        return s
    }

    fun use() {
        GLES30.glUseProgram(id)
    }

    fun loc(name: String): Int = uniformCache.getOrPut(name) {
        GLES30.glGetUniformLocation(id, name)
    }

    fun setMat4(name: String, m: FloatArray) {
        val l = loc(name)
        if (l >= 0) GLES30.glUniformMatrix4fv(l, 1, false, m, 0)
    }

    fun setVec2(name: String, x: Float, y: Float) {
        val l = loc(name)
        if (l >= 0) GLES30.glUniform2f(l, x, y)
    }

    fun setVec3(name: String, x: Float, y: Float, z: Float) {
        val l = loc(name)
        if (l >= 0) GLES30.glUniform3f(l, x, y, z)
    }

    fun setFloat(name: String, v: Float) {
        val l = loc(name)
        if (l >= 0) GLES30.glUniform1f(l, v)
    }

    fun setInt(name: String, v: Int) {
        val l = loc(name)
        if (l >= 0) GLES30.glUniform1i(l, v)
    }
}

object Shaders {

    /**
     * Common GLSL helpers: ACES filmic tone mapping, Cook-Torrance GGX PBR, and 3x3 PCF shadow sampling.
     */
    private const val PBR_COMMON = """
const float PI = 3.14159265359;

vec3 toLinear(vec3 c) {
    return pow(max(c, vec3(0.0)), vec3(2.2));
}

vec3 acesToneMap(vec3 x) {
    const float a = 2.51;
    const float b = 0.03;
    const float c = 2.43;
    const float d = 0.59;
    const float e = 0.14;
    return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
}

vec3 envSkyColor(vec3 dir, vec3 sunDir, vec3 horizonCol, vec3 zenithCol) {
    float elev = clamp(dir.y, -0.1, 1.0);
    vec3 groundBounce = horizonCol * 0.28 + vec3(0.08, 0.08, 0.07);
    vec3 midSky = mix(horizonCol, zenithCol, 0.48);
    vec3 col = mix(horizonCol, midSky, smoothstep(0.0, 0.26, elev));
    col = mix(col, zenithCol, smoothstep(0.20, 0.85, elev));
    col = mix(groundBounce, col, smoothstep(-0.08, 0.04, dir.y));
    float sunDot = max(dot(normalize(dir), sunDir), 0.0);
    col += vec3(1.15, 1.08, 0.92) * (pow(sunDot, 24.0) * 0.28 + pow(sunDot, 192.0) * 1.15);
    return col;
}

float distributionGGX(vec3 N, vec3 H, float roughness) {
    float a = roughness * roughness;
    float a2 = a * a;
    float NdotH = max(dot(N, H), 0.0);
    float denom = (NdotH * NdotH * (a2 - 1.0) + 1.0);
    return a2 / max(PI * denom * denom, 0.0001);
}

float geometrySchlickGGX(float NdotV, float roughness) {
    float r = roughness + 1.0;
    float k = (r * r) / 8.0;
    return NdotV / (NdotV * (1.0 - k) + k);
}

float geometrySmith(vec3 N, vec3 V, vec3 L, float roughness) {
    return geometrySchlickGGX(max(dot(N, V), 0.0), roughness) *
           geometrySchlickGGX(max(dot(N, L), 0.0), roughness);
}

vec3 fresnelSchlick(float cosTheta, vec3 F0) {
    return F0 + (1.0 - F0) * pow(clamp(1.0 - cosTheta, 0.0, 1.0), 5.0);
}

vec3 cookTorrance(vec3 N, vec3 V, vec3 L, vec3 albedo, float metallic, float roughness, vec3 sunRadiance) {
    vec3 H = normalize(V + L);
    float NdotL = max(dot(N, L), 0.0);
    float NdotV = max(dot(N, V), 0.0);
    if (NdotL <= 0.0) return vec3(0.0);

    vec3 F0 = mix(vec3(0.04), albedo, metallic);
    float NDF = distributionGGX(N, H, roughness);
    float G   = geometrySmith(N, V, L, roughness);
    vec3  F   = fresnelSchlick(max(dot(H, V), 0.0), F0);

    vec3 spec = (NDF * G * F) / max(4.0 * NdotV * NdotL, 0.001);
    vec3 kD = (vec3(1.0) - F) * (1.0 - metallic);
    return (kD * albedo / PI + spec) * sunRadiance * NdotL;
}

float sampleShadowPCF(sampler2D shadowMap, vec4 lightSpacePos, vec3 N, vec3 L) {
    vec3 proj = lightSpacePos.xyz / max(lightSpacePos.w, 0.0001);
    proj = proj * 0.5 + 0.5;
    if (proj.z > 1.0 || proj.x < 0.0 || proj.x > 1.0 || proj.y < 0.0 || proj.y > 1.0) {
        return 1.0;
    }
    float bias = max(0.0024 * (1.0 - max(dot(N, L), 0.0)), 0.00065);
    vec2 texel = vec2(1.0) / vec2(textureSize(shadowMap, 0));
    float shadow = 0.0;
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            float d = texture(shadowMap, proj.xy + vec2(float(x), float(y)) * texel * 0.95).r;
            shadow += (proj.z - bias > d) ? 0.0 : 1.0;
        }
    }
    return shadow / 9.0;
}
"""

    /**
     * 0. Shadow Map Depth Pass Shader
     */
    const val SHADOW_VERT = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
uniform mat4 uLightSpaceMVP;
void main() {
    gl_Position = uLightSpaceMVP * vec4(aPos, 1.0);
}
"""

    const val SHADOW_FRAG = """#version 300 es
precision highp float;
void main() {
    // Hardware writes depth automatically
}
"""

    /**
     * 1. Physically Inspired Rayleigh + Mie Desert Sunset Sky Dome
     */
    const val SKY_VERT = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
uniform mat4 uViewProj;
out vec3 vDir;
void main() {
    vDir = normalize(aPos);
    vec4 p = uViewProj * vec4(aPos, 1.0);
    gl_Position = p.xyww;
}
"""

    const val SKY_FRAG = """#version 300 es
precision highp float;
in vec3 vDir;
uniform vec3 uSunDir;
uniform vec3 uSkyHorizon;
uniform vec3 uSkyMid;
uniform vec3 uSkyZenith;
uniform float uTime;
uniform float uFogBoost;
out vec4 fragColor;

float hash21(vec2 p) {
    p = fract(p * vec2(127.1, 311.7));
    p += dot(p, p + 34.5);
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

void main() {
    vec3 dir = normalize(vDir);
    vec3 sunDir = normalize(uSunDir);
    float elev = clamp(dir.y, 0.0, 1.0);

    // Crisp Rayleigh clear-day atmospheric gradient
    vec3 horizon = uSkyHorizon;
    vec3 midSky  = uSkyMid;
    vec3 zenith  = uSkyZenith;

    vec3 col = mix(horizon, midSky, smoothstep(0.0, 0.24, elev));
    col = mix(col, zenith, smoothstep(0.18, 0.80, elev));

    // Clean, realistic sunlit cumulus clouds with soft blue-grey undersides
    if (elev > 0.05) {
        vec2 cuv = dir.xz / (elev + 0.20) * 1.35 + vec2(uTime * 0.006, -uTime * 0.004);
        float c = noise(cuv) * 0.56 + noise(cuv * 2.4 + 4.1) * 0.29 + noise(cuv * 5.4 - 1.7) * 0.15;
        float cloudMask = smoothstep(0.55, 0.80, c) * smoothstep(0.05, 0.20, elev) * (1.0 - smoothstep(0.62, 0.96, elev));
        float sunEdge = noise(cuv + sunDir.xz * 0.09);
        float lit = clamp(0.58 + (c - sunEdge) * 2.2, 0.22, 1.0);
        vec3 cloudShade = mix(midSky * 0.78 + vec3(0.18), horizon * 0.96, 0.35);
        vec3 cloudTop = vec3(1.12, 1.10, 1.06);
        vec3 cloudCol = mix(cloudShade, cloudTop, lit);
        col = mix(col, cloudCol, cloudMask * 0.72);
    }

    // Tight crisp Mie scattering sun corona + clean solar disc (zero hazy washout)
    float mu = max(dot(dir, sunDir), 0.0);
    float mieBroad = pow(mu, 18.0) * 0.22;
    float mieTight = pow(mu, 96.0) * 0.65;
    float disc = smoothstep(0.9968, 0.9988, mu) * 3.4;
    col += horizon * mieBroad + vec3(1.25, 1.16, 0.95) * mieTight + vec3(2.8, 2.7, 2.4) * disc;

    // Very subtle atmospheric horizon band (keeps distant mountains crisp!)
    float dustBand = exp(-elev * 18.0);
    col = mix(col, horizon * 0.98, dustBand * (0.12 + 0.10 * uFogBoost));

    fragColor = vec4(col, 1.0);
}
"""

    /**
     * 2. PBR Normal-Mapped Desert Terrain, Stratified Cliffs, Boulders,
     *    Projected Water Caustics, Real PCF Shadows & Volumetric Dust Fog!
     */
    const val TERRAIN_VERT = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aUv;
layout(location = 3) in vec4 aColor;

uniform mat4 uModel;
uniform mat4 uViewProj;
uniform mat4 uLightSpaceMatrix;

out vec3 vWorldPos;
out vec3 vWorldNormal;
out vec2 vUv;
out vec4 vColor;
out vec4 vLightSpacePos;

void main() {
    vec4 wp = uModel * vec4(aPos, 1.0);
    vWorldPos = wp.xyz;
    vWorldNormal = normalize(mat3(uModel) * aNormal);
    vUv = aUv;
    vColor = aColor;
    vLightSpacePos = uLightSpaceMatrix * wp;
    gl_Position = uViewProj * wp;
}
"""

    const val TERRAIN_FRAG = """#version 300 es
precision highp float;

in vec3 vWorldPos;
in vec3 vWorldNormal;
in vec2 vUv;
in vec4 vColor;
in vec4 vLightSpacePos;

uniform sampler2D uRoadAlbedo;
uniform sampler2D uRoadNormal;
uniform sampler2D uRoadRough;
uniform sampler2D uRockAlbedo;
uniform sampler2D uRockNormal;
uniform sampler2D uShadowMap;

uniform vec3 uCamPos;
uniform vec3 uSunDir;
uniform vec3 uSunColor;
uniform vec3 uSkyHorizon;
uniform vec3 uSkyZenith;
uniform vec3 uFogColor;
uniform vec3 uFogSunColor;
uniform vec3 uRockTintLow;
uniform vec3 uRockTintHigh;
uniform vec3 uLedgeDustColor;
uniform float uSnowCap;
uniform float uTime;
uniform float uWaterY;
uniform float uFogDensity;
uniform float uFogBoost;

out vec4 fragColor;

$PBR_COMMON

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float detailNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(
        mix(hash21(i), hash21(i + vec2(1.0, 0.0)), u.x),
        mix(hash21(i + vec2(0.0, 1.0)), hash21(i + vec2(1.0, 1.0)), u.x),
        u.y
    );
}

float causticPattern(vec2 p, float t) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    float d = 1.0;
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            vec2 nb = vec2(float(x), float(y));
            vec2 pt = vec2(hash21(i + nb), hash21(i + nb + 19.7));
            pt = 0.5 + 0.42 * sin(t * 1.45 + 6.2831 * pt);
            d = min(d, length(nb + pt - f));
        }
    }
    return pow(clamp(d, 0.0, 1.0), 3.3);
}

vec3 perturbNormal(vec3 N, vec3 pos, vec2 uv, vec3 mapN, float strength) {
    vec3 Q1 = dFdx(pos);
    vec3 Q2 = dFdy(pos);
    vec2 st1 = dFdx(uv);
    vec2 st2 = dFdy(uv);
    float det = st1.x * st2.y - st1.y * st2.x;
    vec3 rawT = (abs(det) < 1e-6) ? vec3(1.0, 0.0, 0.0) : (det >= 0.0 ? (Q1 * st2.y - Q2 * st1.y) : (Q2 * st1.y - Q1 * st2.y));
    vec3 projT = rawT - N * dot(N, rawT);
    if (dot(projT, projT) < 1e-8) {
        vec3 fallback = (abs(N.y) < 0.99) ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
        projT = cross(fallback, N);
    }
    vec3 T = normalize(projT);
    vec3 B = cross(N, T);
    vec3 tbnN = mapN * 2.0 - 1.0;
    tbnN.xy *= strength;
    return normalize(T * tbnN.x + B * tbnN.y + N * max(tbnN.z, 0.12));
}

void main() {
    vec3 baseN = normalize(vWorldNormal);
    vec3 V = normalize(uCamPos - vWorldPos);
    vec3 L = normalize(uSunDir);

    // vColor.a encodes material: 0.0 = road, 1.0 = cliff/rock, -1.0 = raw painted prop (wood/metal/trees)
    bool isProp = (vColor.a < -0.5);
    float rockMask = clamp(vColor.a, 0.0, 1.0);

    vec3 albedo;
    vec3 N;
    float roughness;
    float metallic = 0.0;

    if (isProp) {
        // Natural matte botanical foliage, bark & timber (no plastic metallic sheen!)
        float leafMicro = 0.88 + 0.24 * detailNoise(vWorldPos.xz * 2.8 + vWorldPos.y * 1.9);
        albedo = toLinear(vColor.rgb) * leafMicro;
        N = baseN;
        roughness = 0.86;
        metallic = 0.0;
    } else {
        vec2 roadUv = vUv * vec2(1.25, 0.44);
        vec2 rockUv = vec2((vWorldPos.x * 0.72 + vWorldPos.z * 0.68), vWorldPos.y * 1.15) * 0.068;

        // Neutral high-contrast surface grain multiplied by true biome vertex colors
        vec3 roadTex = texture(uRoadAlbedo, roadUv).rgb;
        vec3 roadAlb = toLinear(roadTex);
        vec3 roadNrm = texture(uRoadNormal, roadUv).rgb;
        float roadRgh = texture(uRoadRough, roadUv).r;

        // Subtle macro world-space breakup prevents flat/repetitive ground look
        float macroVar = detailNoise(vWorldPos.xz * 0.075) * 0.65 + detailNoise(vWorldPos.xz * 0.26) * 0.35;
        float macroTint = 0.86 + 0.28 * macroVar;

        // Crisp worn tire track lines along road surface (vUv.x in 0..1)
        float rutL = smoothstep(0.11, 0.02, abs(vUv.x - 0.34));
        float rutR = smoothstep(0.11, 0.02, abs(vUv.x - 0.66));
        float trackWear = max(rutL, rutR) * (1.0 - rockMask);
        vec3 roadBase = roadAlb * toLinear(vColor.rgb) * (1.42 * macroTint) * mix(1.0, 0.80, trackWear * 0.55);

        // Stratified rock texture preserving real geological bands & dark crevices
        vec3 rockTexAlb = texture(uRockAlbedo, rockUv).rgb;
        float rockLum = dot(rockTexAlb, vec3(0.30, 0.59, 0.11));
        vec3 biomeRock = mix(uRockTintLow, uRockTintHigh, clamp(rockLum * 1.35, 0.0, 1.0));
        vec3 rockAlb = toLinear(biomeRock) * (0.64 + 0.72 * rockLum) * (0.88 + 0.24 * macroVar);
        vec3 rockNrm = texture(uRockNormal, rockUv).rgb;

        vec3 Nroad = perturbNormal(baseN, vWorldPos, roadUv, roadNrm, 1.75);
        vec3 Nrock = perturbNormal(baseN, vWorldPos, rockUv, rockNrm, 2.75);

        albedo = mix(roadBase, rockAlb, rockMask);
        N = normalize(mix(Nroad, Nrock, rockMask));
        roughness = mix(clamp(roadRgh - trackWear * 0.12, 0.42, 0.96), 0.90, rockMask);

        // Natural moss/sand/grass settling on upward-facing ledges (noise-broken, never flat chalk!)
        float ledgeDust = smoothstep(0.60, 0.92, baseN.y) * rockMask * (0.45 + 0.55 * macroVar);
        albedo = mix(albedo, toLinear(uLedgeDustColor) * (0.84 + 0.30 * macroVar), ledgeDust * 0.32);

        // Crisp alpine snow caps on high mountain ridges when uSnowCap > 0
        if (uSnowCap > 0.01) {
            float snowH = smoothstep(13.0, 28.0, vWorldPos.y);
            float snowSlope = smoothstep(0.30, 0.70, baseN.y);
            float snowMask = snowH * snowSlope * rockMask * uSnowCap;
            albedo = mix(albedo, toLinear(vec3(0.95, 0.97, 1.0)), snowMask);
            roughness = mix(roughness, 0.46, snowMask);
        }
    }

    // Wet shoreline darkening + crisp specular mud glints near oasis/ocean!
    float waterDepth = max(uWaterY - vWorldPos.y, 0.0);
    float wetMask = 1.0 - smoothstep(-0.05, 1.05, vWorldPos.y - uWaterY);
    if (!isProp) {
        albedo *= mix(1.0, 0.44, wetMask);
        roughness = mix(roughness, 0.16, wetMask);
    }

    float shadow = sampleShadowPCF(uShadowMap, vLightSpacePos, baseN, L);

    vec3 sunRadiance = uSunColor * 3.05;
    vec3 direct = cookTorrance(N, V, L, albedo, metallic, roughness, sunRadiance) * shadow;

    // Subtle warm sun translucency for trees & green foliage
    if (isProp) {
        float wrap = clamp((dot(baseN, L) + 0.38) / 1.38, 0.0, 1.0);
        direct += albedo * uSunColor * wrap * 0.24 * shadow;
    }

    // Natural sky-dome hemisphere ambient (cool sky from above, subtle ground bounce below)
    float hemi = 0.5 + 0.5 * N.y;
    vec3 skyBounce = mix(uSkyHorizon * 0.34, uSkyZenith * 0.58 + vec3(0.28, 0.32, 0.36), hemi);
    vec3 groundBounce = uSkyHorizon * 0.22 + vec3(0.08, 0.07, 0.06);
    vec3 ambientSky = mix(groundBounce, skyBounce, hemi);
    vec3 ambient = albedo * ambientSky * (0.76 + 0.24 * shadow);

    vec3 R = reflect(-V, N);
    float fresnel = pow(1.0 - max(dot(N, V), 0.0), 4.0);
    vec3 envRefl = envSkyColor(R, L, uSkyHorizon, uSkyZenith) * fresnel * (1.0 - roughness) * 0.42;

    vec3 col = ambient + direct + envRefl;

    // Projected animated Voronoi water caustics onto submerged riverbed & boulders!
    if (waterDepth > 0.005 && !isProp) {
        vec2 cuv = vWorldPos.xz * 0.65;
        float c1 = causticPattern(cuv + vec2(uTime * 0.20, uTime * 0.12), uTime);
        float c2 = causticPattern(cuv * 1.48 - vec2(uTime * 0.16, -uTime * 0.22), uTime * 1.18);
        float caustic = clamp((c1 + c2) * 1.65, 0.0, 1.4);
        float fade = smoothstep(0.0, 0.10, waterDepth) * (1.0 - smoothstep(1.3, 3.2, waterDepth));
        col += vec3(1.15, 1.32, 1.25) * caustic * fade * (0.45 + 0.55 * shadow);
        col = mix(col, vec3(0.06, 0.18, 0.22), clamp(waterDepth * 0.26, 0.0, 0.45));
    }

    // Crystal-clear foreground & midground (zero fog up to 95m!), gentle realistic aerial perspective beyond
    float dist = length(vWorldPos - uCamPos);
    float fogDist = max(dist - 95.0, 0.0);
    float fogFactor = 1.0 - exp(-fogDist * uFogDensity * (1.0 + 0.35 * uFogBoost));
    fogFactor = clamp(fogFactor, 0.0, 0.46);

    vec3 viewDir = normalize(vWorldPos - uCamPos);
    float sunScatter = pow(max(dot(viewDir, L), 0.0), 8.0);
    vec3 fogColor = mix(uFogColor, uFogSunColor, sunScatter * 0.38);
    col = mix(col, fogColor, fogFactor);

    fragColor = vec4(col, 1.0);
}
"""

    /**
     * 3. Realistic Oasis Water Surface: animated ripples, crisp Fresnel sky reflections, caustics & shoreline foam.
     */
    const val WATER_VERT = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec2 aUv;
uniform mat4 uViewProj;
uniform float uTime;
out vec3 vWorldPos;
out vec2 vUv;
void main() {
    vec3 p = aPos;
    p.y += sin(p.x * 0.72 + uTime * 2.5) * 0.038 + cos(p.z * 0.60 - uTime * 2.0) * 0.032;
    vWorldPos = p;
    vUv = aUv;
    gl_Position = uViewProj * vec4(p, 1.0);
}
"""

    const val WATER_FRAG = """#version 300 es
precision highp float;
in vec3 vWorldPos;
in vec2 vUv;
uniform vec3 uCamPos;
uniform vec3 uSunDir;
uniform vec3 uSkyHorizon;
uniform vec3 uSkyZenith;
uniform vec3 uWaterTint;
uniform vec3 uFogColor;
uniform float uTime;
uniform float uFogDensity;
uniform float uFogBoost;
out vec4 fragColor;

$PBR_COMMON

float hash21(vec2 p) {
    p = fract(p * vec2(234.34, 435.345));
    p += dot(p, p + 34.23);
    return fract(p.x * p.y);
}

float caustic(vec2 p, float t) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    float d = 1.0;
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            vec2 nb = vec2(float(x), float(y));
            vec2 pt = vec2(hash21(i + nb), hash21(i + nb + 11.3));
            pt = 0.5 + 0.4 * sin(t * 1.7 + 6.2831 * pt);
            d = min(d, length(nb + pt - f));
        }
    }
    return pow(clamp(d, 0.0, 1.0), 3.7);
}

void main() {
    vec3 V = normalize(uCamPos - vWorldPos);
    vec3 L = normalize(uSunDir);

    float nx = cos(vWorldPos.x * 0.95 + uTime * 2.3) * 0.075 +
               sin(vWorldPos.z * 1.45 - uTime * 1.8) * 0.055 +
               cos((vWorldPos.x - vWorldPos.z) * 2.8 + uTime * 3.1) * 0.025;
    float nz = sin(vWorldPos.z * 0.90 - uTime * 2.6) * 0.075 +
               cos(vWorldPos.x * 1.25 + uTime * 1.6) * 0.055 +
               sin((vWorldPos.x + vWorldPos.z) * 2.5 - uTime * 2.9) * 0.025;
    vec3 N = normalize(vec3(nx, 1.0, nz));

    float cosTheta = max(dot(N, V), 0.0);
    float fresnel = 0.02 + 0.98 * pow(1.0 - cosTheta, 5.0);
    fresnel = clamp(fresnel * 1.05 + 0.06, 0.06, 0.88);

    vec3 R = reflect(-V, N);
    vec3 reflSky = envSkyColor(R, L, uSkyHorizon, uSkyZenith);
    float spec = pow(max(dot(R, L), 0.0), 260.0) * 4.5;

    float c = caustic(vWorldPos.xz * 0.62 + vec2(uTime * 0.16, -uTime * 0.13), uTime);
    vec3 causticTint = mix(vec3(0.95, 1.15, 1.18), uWaterTint * 2.4 + vec3(0.3), 0.35);
    vec3 col = mix(uWaterTint, reflSky, fresnel) + causticTint * (c * 0.65) + vec3(2.4, 2.3, 2.0) * spec;

    float edgeDist = min(vUv.x, 1.0 - vUv.x);
    float edgeFade = smoothstep(0.0, 0.12, edgeDist);
    float foam = (1.0 - smoothstep(0.04, 0.16, edgeDist)) * (0.4 + 0.6 * sin(vWorldPos.z * 2.1 + uTime * 2.0));
    col = mix(col, vec3(0.96, 0.98, 1.0), clamp(foam * 0.42, 0.0, 0.42));

    float dist = length(vWorldPos - uCamPos);
    float fogDist = max(dist - 105.0, 0.0);
    float fogFactor = clamp(1.0 - exp(-fogDist * uFogDensity * (1.0 + 0.35 * uFogBoost)), 0.0, 0.42);
    col = mix(col, uFogColor, fogFactor);

    float alpha = clamp(0.42 + fresnel * 0.44 + c * 0.18, 0.0, 0.90) * edgeFade;
    fragColor = vec4(col, alpha);
}
"""

    /**
     * 4. PBR Weathered Vehicle Shader:
     *    - Procedural rust, scratches, and desert dust patina blended over sculpted bodywork
     *    - Metallic GGX specular + sky environment reflections on curved teal paint & chrome
     *    - Emissive glowing round taillights
     *    - Real-time PCF directional shadow receiving!
     */
    const val CAR_VERT = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec4 aColor;

uniform mat4 uModel;
uniform mat4 uViewProj;
uniform mat4 uLightSpaceMatrix;

out vec3 vLocalPos;
out vec3 vWorldPos;
out vec3 vWorldNormal;
out vec4 vColor;
out vec4 vLightSpacePos;

void main() {
    vLocalPos = aPos;
    vec4 wp = uModel * vec4(aPos, 1.0);
    vWorldPos = wp.xyz;
    vWorldNormal = normalize(mat3(uModel) * aNormal);
    vColor = aColor;
    vLightSpacePos = uLightSpaceMatrix * wp;
    gl_Position = uViewProj * wp;
}
"""

    const val CAR_FRAG = """#version 300 es
precision highp float;
in vec3 vLocalPos;
in vec3 vWorldPos;
in vec3 vWorldNormal;
in vec4 vColor;
in vec4 vLightSpacePos;

uniform sampler2D uWeatherTex;
uniform sampler2D uShadowMap;
uniform vec3 uCamPos;
uniform vec3 uSunDir;
uniform vec3 uSunColor;
uniform vec3 uSkyHorizon;
uniform vec3 uSkyZenith;
uniform float uFogDensity;
uniform float uFogBoost;
uniform vec3 uFogColor;
uniform vec3 uFogSunColor;
uniform float uBrakeGlow;
uniform float uWetness;

out vec4 fragColor;

$PBR_COMMON

void main() {
    vec3 N = normalize(vWorldNormal);
    vec3 V = normalize(uCamPos - vWorldPos);
    vec3 L = normalize(uSunDir);

    // vColor.a encodes material:
    //  0.00 = glowing taillight lens
    //  0.20 = muddy rubber tire
    //  0.48 = dark matte chassis / louver / exhaust bore
    //  0.68 = weathered chrome / steel rim / rollbar
    //  0.85+ = painted weathered metal bodywork (receives procedural rust + dust)
    float mat = vColor.a;
    vec3 baseCol = toLinear(vColor.rgb);

    // Triplanar-style weathering sample in vehicle local coordinates so patina wraps seamlessly!
    vec2 wUv = vLocalPos.xz * 0.42 + vLocalPos.xy * 0.35;
    vec3 wTex = texture(uWeatherTex, wUv).rgb;
    float rustMask = wTex.r;
    float scratch = wTex.g;
    float dustMask = wTex.b;

    if (mat < 0.08) {
        // Hot emissive taillight cluster:
        //  baseCol.r > 0.8 & g < 0.3 -> Red brake/tail lamp
        //  baseCol.r > 0.8 & g > 0.4 & b < 0.2 -> Amber turn signal
        //  otherwise -> White reverse lamp
        float isBrake = (baseCol.g < 0.22) ? 1.0 : 0.0;
        float pulse = mix(1.05, 1.85 + uBrakeGlow * 4.2, isBrake);
        vec3 col = baseCol * pulse;
        fragColor = vec4(col, 1.0);
        return;
    }

    float metallic = 0.08;
    float roughness = 0.85;

    if (mat > 0.80) {
        // Rich crisp painted bodywork with subtle authentic expedition wear & lower trail dust
        vec3 rustCol = toLinear(vec3(0.36, 0.14, 0.05));
        float rustAmount = smoothstep(0.55, 0.90, rustMask + (1.0 - smoothstep(0.45, 0.95, vLocalPos.y)) * 0.12);
        baseCol = mix(baseCol, rustCol, rustAmount * 0.42);

        float lowerDirt = (1.0 - smoothstep(0.24, 0.72, vLocalPos.y)) * (0.38 + 0.62 * dustMask);
        baseCol = mix(baseCol, toLinear(vec3(0.54, 0.38, 0.24)), lowerDirt * 0.34);

        metallic = mix(0.58, 0.12, max(rustAmount, lowerDirt * 0.6));
        roughness = mix(0.22, 0.82, max(rustAmount * 0.8, lowerDirt));
        roughness = clamp(roughness + (scratch - 0.5) * 0.14, 0.16, 0.90);
    } else if (mat > 0.60) {
        // Crisp brushed steel / chrome bumper / roll cage / wheel rims
        baseCol = mix(baseCol, toLinear(vec3(0.42, 0.28, 0.16)), rustMask * 0.18);
        metallic = 0.88 - rustMask * 0.22;
        roughness = 0.18 + rustMask * 0.28 + (scratch - 0.5) * 0.10;
    } else if (mat > 0.35) {
        // Matte dark interior/louvers/exhaust
        metallic = 0.38;
        roughness = 0.64;
    } else {
        // Realistic dark rubber tire treads with subtle trail dust
        float treadDust = (0.35 + 0.65 * dustMask) * 0.34;
        baseCol = mix(baseCol, toLinear(vec3(0.42, 0.30, 0.20)), treadDust);
        metallic = 0.0;
        roughness = 0.88;
    }

    // Wetness sheen when driving through oasis/coastal water!
    roughness = mix(roughness, roughness * 0.34, uWetness);

    float shadow = mix(0.42, 1.0, sampleShadowPCF(uShadowMap, vLightSpacePos, N, L));
    vec3 sunRadiance = uSunColor * 3.10;
    vec3 direct = cookTorrance(N, V, L, baseCol, metallic, roughness, sunRadiance) * shadow;

    // Real-biome Sky/Horizon Image-Based Specular Reflection!
    vec3 R = reflect(-V, N);
    vec3 F0 = mix(vec3(0.04), baseCol, metallic);
    vec3 F = fresnelSchlick(max(dot(N, V), 0.0), F0);
    vec3 envRefl = envSkyColor(R, L, uSkyHorizon, uSkyZenith) * F * (1.0 - roughness * 0.68);

    // Hemisphere ambient occlusion (darker under the car & chassis, cool natural sky bounce above)
    float bodyAO = smoothstep(0.08, 0.92, vLocalPos.y);
    float hemi = 0.5 + 0.5 * N.y;
    vec3 skyAmb = uSkyZenith * 0.52 + vec3(0.28, 0.32, 0.36);
    vec3 groundAmb = uSkyHorizon * 0.20 + vec3(0.09, 0.08, 0.07);
    vec3 amb = mix(groundAmb, skyAmb, hemi) * (0.48 + 0.52 * bodyAO);
    vec3 col = baseCol * amb * (1.0 - metallic * 0.45) + direct + envRefl * (0.58 + 0.42 * bodyAO);

    // Crisp rim separation light
    float rim = pow(1.0 - max(dot(N, V), 0.0), 3.2) * max(dot(-V, L) * 0.5 + 0.5, 0.0);
    col += uSunColor * rim * 0.16;

    float dist = length(vWorldPos - uCamPos);
    float fogDist = max(dist - 115.0, 0.0);
    float fogFactor = clamp(1.0 - exp(-fogDist * uFogDensity * (1.0 + 0.30 * uFogBoost)), 0.0, 0.36);
    vec3 viewDir = normalize(vWorldPos - uCamPos);
    float sunScatter = pow(max(dot(viewDir, L), 0.0), 8.0);
    vec3 fogColor = mix(uFogColor, uFogSunColor, sunScatter * 0.32);
    col = mix(col, fogColor, fogFactor);

    fragColor = vec4(col, 1.0);
}
"""

    /**
     * 5. Tattered Red Cloth Flag with realistic multi-harmonic wind waves & glowing SSS backlighting!
     */
    const val FLAG_VERT = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec2 aUv;

uniform mat4 uModel;
uniform mat4 uViewProj;
uniform float uTime;
uniform float uSpeedFactor;

out vec3 vWorldPos;
out vec3 vNormal;
out vec2 vUv;

void main() {
    vec3 p = aPos;
    float dist = aUv.x; // 0 attached to pole, 1 trailing edge
    float freq = mix(6.5, 18.5, uSpeedFactor);
    float amp = (0.09 + 0.26 * uSpeedFactor) * pow(dist, 0.85);

    float w1 = sin(dist * 7.8 - uTime * freq + aUv.y * 2.1) * amp;
    float w2 = cos(dist * 13.5 - uTime * (freq * 1.42) - aUv.y * 3.4) * (amp * 0.36);
    float flutter = sin(dist * 24.0 - uTime * (freq * 2.1) + aUv.y * 6.0) * (amp * 0.14 * dist);
    p.x += w1 + w2 + flutter;
    p.y += sin(dist * 5.2 - uTime * freq * 0.82) * 0.06 * dist - dist * dist * 0.05;

    float dW = cos(dist * 7.8 - uTime * freq + aUv.y * 2.1) * amp * 7.8;
    vec3 localN = normalize(vec3(1.0, 0.0, -dW));

    vec4 wp = uModel * vec4(p, 1.0);
    vWorldPos = wp.xyz;
    vNormal = normalize(mat3(uModel) * localN);
    vUv = aUv;
    gl_Position = uViewProj * wp;
}
"""

    const val FLAG_FRAG = """#version 300 es
precision highp float;
in vec3 vWorldPos;
in vec3 vNormal;
in vec2 vUv;

uniform vec3 uCamPos;
uniform vec3 uSunDir;
uniform float uFogDensity;
uniform float uFogBoost;
uniform vec3 uFogColor;
uniform vec3 uFlagColor;

out vec4 fragColor;

$PBR_COMMON

void main() {
    // Organic shredded trailing edge
    float jag = 0.09 * sin(vUv.y * 29.0) + 0.07 * cos(vUv.y * 16.5 + 1.2) + 0.04 * sin(vUv.y * 47.0);
    float rip1 = smoothstep(0.08, 0.0, abs(vUv.y - 0.18)) * 0.22;
    float rip2 = smoothstep(0.07, 0.0, abs(vUv.y - 0.72)) * 0.16;
    float tearCut = 0.90 - jag - rip1 - rip2;
    if (vUv.x > tearCut) discard;

    // Bullet / wind-tear holes matching reference
    float h1 = length((vUv - vec2(0.36, 0.62)) * vec2(1.0, 0.72));
    float h2 = length((vUv - vec2(0.54, 0.34)) * vec2(1.0, 0.85));
    if (h1 < 0.068 || h2 < 0.036) discard;

    vec3 N = normalize(vNormal);
    if (!gl_FrontFacing) N = -N;

    vec3 L = normalize(uSunDir);
    vec3 V = normalize(uCamPos - vWorldPos);
    vec3 baseCol = toLinear(uFlagColor);

    float ndl = max(dot(N, L), 0.0);

    // Rich translucent cloth Subsurface Scattering (SSS) glowing bright fiery crimson-orange!
    vec3 backDir = normalize(L + N * 0.42);
    float sss = pow(clamp(dot(V, -backDir), 0.0, 1.0), 2.5);
    float thin = mix(0.60, 1.45, vUv.x);
    float edgeGlow = smoothstep(0.08, 0.0, abs(vUv.x - tearCut));
    vec3 sssCol = vec3(2.2, 0.34, 0.06) * (sss * thin + edgeGlow * 0.45);

    vec3 col = baseCol * (vec3(0.28, 0.18, 0.12) + vec3(2.4, 1.75, 1.05) * ndl) + sssCol;

    // Woven fabric micro-texture + dirt along bottom edge
    float weave = 0.88 + 0.12 * sin(vUv.x * 110.0) * sin(vUv.y * 80.0);
    float dirt = smoothstep(0.35, 0.0, vUv.y) * 0.35;
    col = mix(col * weave, toLinear(vec3(0.32, 0.16, 0.09)), dirt);

    float dist = length(vWorldPos - uCamPos);
    float fogDist = max(dist - 115.0, 0.0);
    float fogFactor = clamp(1.0 - exp(-fogDist * uFogDensity * (1.0 + 0.30 * uFogBoost)), 0.0, 0.36);
    col = mix(col, uFogColor, fogFactor);

    fragColor = vec4(col, 1.0);
}
"""

    /**
     * 6. Sun-lit Volumetric Dust, Water Splash & Nitro Exhaust Particles
     */
    const val PARTICLE_VERT = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
layout(location = 1) in float aSize;
layout(location = 2) in vec4 aColor;

uniform mat4 uViewProj;
uniform float uScreenScale;

out vec4 vColor;
out vec3 vWorldPos;

void main() {
    vWorldPos = aPos;
    gl_Position = uViewProj * vec4(aPos, 1.0);
    gl_PointSize = clamp(aSize * uScreenScale / max(gl_Position.w, 0.4), 2.0, 160.0);
    vColor = aColor;
}
"""

    const val PARTICLE_FRAG = """#version 300 es
precision highp float;
in vec4 vColor;
in vec3 vWorldPos;
uniform vec3 uCamPos;
uniform vec3 uSunDir;
out vec4 fragColor;

void main() {
    vec2 c = gl_PointCoord - vec2(0.5);
    float d = length(c) * 2.0;
    if (d > 1.0) discard;
    float soft = pow(1.0 - d, 2.2);

    // Subtle directional forward sun scattering inside dust plumes (no hazy washout)
    vec3 V = normalize(vWorldPos - uCamPos);
    float forwardScatter = pow(max(dot(V, normalize(uSunDir)), 0.0), 6.0);
    vec3 col = vColor.rgb + vec3(0.28, 0.22, 0.12) * forwardScatter * 0.20;
    fragColor = vec4(col, vColor.a * soft);
}
"""

    /**
     * 7. Full-Screen Cinematic Post-Process Pass:
     *    - High-threshold HDR bloom ONLY on true emissives/sparkles (zero haze on sky/sand/snow!)
     *    - Subtle micro-clarity unsharp mask for razor-sharp terrain, rocks, trees & plate detail
     *    - ACES Filmic Tone Mapping + natural vibrance boost + linear-to-sRGB gamma
     */
    const val POST_VERT = """#version 300 es
precision highp float;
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
uniform vec2 uTexelSize;
uniform float uBoostAmt;
uniform float uSpeedNorm;
out vec4 fragColor;

$PBR_COMMON

vec3 sampleBloom(vec2 uv) {
    vec3 sum = vec3(0.0);
    vec2 offsets[8] = vec2[](
        vec2( 2.0,  0.0), vec2(-2.0,  0.0), vec2( 0.0,  2.0), vec2( 0.0, -2.0),
        vec2( 4.0,  3.0), vec2(-4.0,  3.0), vec2( 4.0, -3.0), vec2(-4.0, -3.0)
    );
    for (int i = 0; i < 8; i++) {
        vec3 s = texture(uSceneTex, uv + offsets[i] * uTexelSize * 1.5).rgb;
        float lum = dot(s, vec3(0.2126, 0.7152, 0.0722));
        // Only bloom true HDR lights, sun disc, taillights, nitro flames & sparkling diamonds!
        float weight = smoothstep(1.55, 3.4, lum);
        sum += s * weight;
    }
    return sum / 8.0;
}

void main() {
    // Subtle radial speed chromatic shift only when boosting hard
    vec2 centered = vUv - vec2(0.5);
    float rDist = length(centered);
    float ca = uBoostAmt * rDist * 0.0038;
    vec3 col;
    if (ca > 0.0002) {
        col.r = texture(uSceneTex, vUv + centered * ca).r;
        col.g = texture(uSceneTex, vUv).g;
        col.b = texture(uSceneTex, vUv - centered * ca).b;
    } else {
        col = texture(uSceneTex, vUv).rgb;
    }

    // Crisp unsharp-mask micro-clarity filter so foliage, rocks, ruts & plates pop sharply!
    vec3 blur4 = (
        texture(uSceneTex, vUv + vec2( uTexelSize.x, 0.0)).rgb +
        texture(uSceneTex, vUv + vec2(-uTexelSize.x, 0.0)).rgb +
        texture(uSceneTex, vUv + vec2(0.0,  uTexelSize.y)).rgb +
        texture(uSceneTex, vUv + vec2(0.0, -uTexelSize.y)).rgb
    ) * 0.25;
    col = max(col + (col - blur4) * 0.26, vec3(0.0));

    // Restrained crisp HDR bloom
    vec3 bloom = sampleBloom(vUv);
    col += bloom * (0.15 + 0.12 * uBoostAmt);

    // Clean daylight exposure + ACES Filmic curve
    col *= 1.06;
    col = acesToneMap(col);

    // Subtle natural vibrance boost so real greens, blues, ochres & reds feel crisp and alive
    float luma = dot(col, vec3(0.2126, 0.7152, 0.0722));
    col = clamp(mix(vec3(luma), col, 1.16), 0.0, 1.0);

    // Light subtle cinema vignette (keeps bright clear edges)
    float vig = 1.0 - smoothstep(0.58, 1.24, rDist * (1.0 + uSpeedNorm * 0.08));
    col *= mix(0.88, 1.0, vig);

    // Linear-to-sRGB gamma correction
    col = pow(max(col, vec3(0.0)), vec3(1.0 / 2.2));
    fragColor = vec4(col, 1.0);
}
"""

    /**
     * 8. Textured PBR License Plate Shader (2234-A-9) with realistic sun lighting, shadow & fog.
     */
    const val PLATE_VERT = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aUv;

uniform mat4 uModel;
uniform mat4 uViewProj;
uniform mat4 uLightSpaceMatrix;

out vec3 vWorldPos;
out vec3 vWorldNormal;
out vec2 vUv;
out vec4 vLightSpacePos;

void main() {
    vec4 wp = uModel * vec4(aPos, 1.0);
    vWorldPos = wp.xyz;
    vWorldNormal = normalize(mat3(uModel) * aNormal);
    vUv = aUv;
    vLightSpacePos = uLightSpaceMatrix * wp;
    gl_Position = uViewProj * wp;
}
"""

    const val PLATE_FRAG = """#version 300 es
precision highp float;
in vec3 vWorldPos;
in vec3 vWorldNormal;
in vec2 vUv;
in vec4 vLightSpacePos;

uniform sampler2D uPlateTex;
uniform sampler2D uShadowMap;
uniform vec3 uCamPos;
uniform vec3 uSunDir;
uniform float uFogDensity;
uniform float uFogBoost;
uniform vec3 uFogColor;

out vec4 fragColor;

$PBR_COMMON

void main() {
    vec3 N = normalize(vWorldNormal);
    vec3 V = normalize(uCamPos - vWorldPos);
    vec3 L = normalize(uSunDir);

    vec3 albedo = toLinear(texture(uPlateTex, vUv).rgb);
    float shadow = mix(0.62, 1.0, sampleShadowPCF(uShadowMap, vLightSpacePos, N, L));

    // Crisp daylight fill so 2234-A-9 stays sharp and legible in every biome
    vec3 direct = cookTorrance(N, V, L, albedo, 0.10, 0.42, vec3(2.4, 2.3, 2.1)) * shadow;
    vec3 amb = albedo * vec3(0.56, 0.56, 0.54);
    vec3 col = amb + direct;

    float dist = length(vWorldPos - uCamPos);
    float fogDist = max(dist - 120.0, 0.0);
    float fogFactor = clamp(1.0 - exp(-fogDist * uFogDensity * (1.0 + 0.25 * uFogBoost)), 0.0, 0.32);
    col = mix(col, uFogColor, fogFactor);

    fragColor = vec4(col, 1.0);
}
"""

    /**
     * 9. Brilliant-cut 3D Diamond Shader: crisp flat facets, sky reflection, Fresnel rainbow edge & HDR bloom sparkle.
     */
    const val DIAMOND_VERT = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;

uniform mat4 uModel;
uniform mat4 uViewProj;

out vec3 vWorldPos;
out vec3 vWorldNormal;

void main() {
    vec4 wp = uModel * vec4(aPos, 1.0);
    vWorldPos = wp.xyz;
    vWorldNormal = normalize(mat3(uModel) * aNormal);
    gl_Position = uViewProj * wp;
}
"""

    const val DIAMOND_FRAG = """#version 300 es
precision highp float;
in vec3 vWorldPos;
in vec3 vWorldNormal;

uniform vec3 uCamPos;
uniform vec3 uSunDir;
uniform vec3 uSkyHorizon;
uniform vec3 uSkyZenith;
uniform vec3 uGemColor;
uniform float uGlow;
uniform float uTime;
uniform vec3 uFogColor;
uniform float uFogDensity;
uniform float uFogBoost;

out vec4 fragColor;

$PBR_COMMON

void main() {
    vec3 N = normalize(vWorldNormal);
    vec3 V = normalize(uCamPos - vWorldPos);
    vec3 L = normalize(uSunDir);

    vec3 baseCol = toLinear(uGemColor);
    float ndv = max(dot(N, V), 0.0);
    float fresnel = pow(1.0 - ndv, 2.6);

    // Sharp crystal facet specular & secondary opposing fill glint
    vec3 H = normalize(L + V);
    float spec = pow(max(dot(N, H), 0.0), 96.0);
    float fillSpec = pow(max(dot(N, normalize(vec3(-L.x, 0.75, -L.z) + V)), 0.0), 38.0);

    vec3 R = reflect(-V, N);
    vec3 envRefl = envSkyColor(R, L, uSkyHorizon, uSkyZenith) * (0.45 + 0.95 * fresnel);

    // Crisp internal shimmer & pulsing HDR radiance so rarer gems sparkle clearly!
    float shimmer = 0.85 + 0.25 * sin(uTime * 5.2 + vWorldPos.x * 2.1 + vWorldPos.z * 1.7);
    float coreLight = 0.55 + 0.70 * max(dot(N, L), 0.0);
    vec3 col = baseCol * coreLight * (1.05 + uGlow * 0.62) * shimmer;
    col += mix(baseCol, vec3(1.0), 0.68) * (spec * 3.8 + fillSpec * 1.15);
    col += envRefl * mix(baseCol, vec3(1.0), 0.45) * 0.82;
    col += mix(baseCol, vec3(1.0), 0.50) * fresnel * (0.85 + uGlow * 0.70);

    float dist = length(vWorldPos - uCamPos);
    float fogDist = max(dist - 125.0, 0.0);
    float fogFactor = clamp(1.0 - exp(-fogDist * uFogDensity * 0.5 * (1.0 + 0.25 * uFogBoost)), 0.0, 0.28);
    col = mix(col, uFogColor, fogFactor);

    fragColor = vec4(col, 1.0);
}
"""
}
