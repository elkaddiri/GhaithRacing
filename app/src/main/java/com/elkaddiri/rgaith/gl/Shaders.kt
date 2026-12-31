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

    fun setVec3Array(name: String, count: Int, data: FloatArray) {
        var l = loc(name)
        if (l < 0) l = loc("$name[0]")
        if (l >= 0) GLES30.glUniform3fv(l, count, data, 0)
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
    return F0 + (1.0 - F0) * pow(clamp(1.0 - cosTheta, 0.0001, 1.0), 5.0);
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
    float bias = max(0.0020 * (1.0 - max(dot(N, L), 0.0)), 0.00060);
    vec2 texel = (vec2(1.0) / vec2(textureSize(shadowMap, 0))) * 1.25;
    float cur = proj.z - bias;
    float shadow = (cur > texture(shadowMap, proj.xy).r ? 0.0 : 1.0) +
                   (cur > texture(shadowMap, proj.xy + vec2( texel.x,  texel.y * 0.6)).r ? 0.0 : 1.0) +
                   (cur > texture(shadowMap, proj.xy + vec2(-texel.x, -texel.y * 0.6)).r ? 0.0 : 1.0) +
                   (cur > texture(shadowMap, proj.xy + vec2(-texel.x * 0.6,  texel.y)).r ? 0.0 : 1.0) +
                   (cur > texture(shadowMap, proj.xy + vec2( texel.x * 0.6, -texel.y)).r ? 0.0 : 1.0);
    return shadow * 0.2;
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
     * 1. Photorealistic Rayleigh Sky Dome with Domain-Warped Cumulus, Cirrus & Far Mountain Horizon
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
uniform float uNightFactor;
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

float fbm4(vec2 p) {
    float sum = 0.0;
    float amp = 0.52;
    for (int i = 0; i < 4; i++) {
        sum += noise(p) * amp;
        p = p * 2.18 + vec2(13.7, -9.2);
        amp *= 0.48;
    }
    return sum;
}

void main() {
    vec3 dir = normalize(vDir);
    vec3 sunDir = normalize(uSunDir);
    float elev = clamp(dir.y, 0.0, 1.0);

    // Clear-sky Rayleigh atmosphere
    vec3 horizon = uSkyHorizon;
    vec3 midSky  = uSkyMid;
    vec3 zenith  = uSkyZenith;

    vec3 col = mix(horizon, midSky, smoothstep(0.0, 0.25, elev));
    col = mix(col, zenith, smoothstep(0.18, 0.82, elev));

    // Crisp night starfield fading in smoothly with uNightFactor
    if (uNightFactor > 0.02 && elev > 0.03) {
        vec2 starUv = (dir.xz / (elev + 0.35)) * 125.0;
        vec2 starCell = floor(starUv);
        vec2 starF = fract(starUv) - 0.5;
        float rnd = hash21(starCell);
        if (rnd > 0.968) {
            float dStar = length(starF);
            float twinkle = 0.65 + 0.35 * sin(uTime * (2.5 + rnd * 5.0) + rnd * 40.0);
            float starGlow = smoothstep(0.24, 0.02, dStar) * twinkle * smoothstep(0.03, 0.22, elev) * uNightFactor;
            col += mix(vec3(0.85, 0.92, 1.0), vec3(1.0, 0.94, 0.82), fract(rnd * 17.3)) * starGlow * 1.45;
        }
    }

    // High-altitude wispy cirrus streaks
    if (elev > 0.07) {
        vec2 ciUv = dir.xz / (elev + 0.30) * 1.9 + vec2(uTime * 0.003, 0.002 * uTime);
        float cirrus = fbm4(ciUv * vec2(1.0, 2.8));
        float ciMask = smoothstep(0.58, 0.84, cirrus) * smoothstep(0.07, 0.28, elev) * (1.0 - smoothstep(0.65, 0.96, elev));
        vec3 cirrusCol = mix(vec3(1.05, 1.04, 1.02), midSky * 0.85 + vec3(0.18, 0.22, 0.30), uNightFactor * 0.82);
        col = mix(col, cirrusCol, ciMask * 0.26 * (1.0 - uNightFactor * 0.45));
    }

    // Domain-warped volumetric-feel sunlit cumulus clouds with silver lining & cool undersides
    if (elev > 0.04) {
        vec2 cuv = dir.xz / (elev + 0.19) * 1.15 + vec2(uTime * 0.0055, -uTime * 0.0038);
        vec2 warp = vec2(fbm4(cuv * 0.85), fbm4(cuv * 0.85 + vec2(5.2, 1.3)));
        float c = fbm4(cuv + warp * 0.36);
        float cloudMask = smoothstep(0.50, 0.78, c) * smoothstep(0.04, 0.18, elev) * (1.0 - smoothstep(0.58, 0.94, elev));
        float sunEdge = fbm4(cuv + warp * 0.36 + sunDir.xz * 0.085);
        float lit = clamp(0.54 + (c - sunEdge) * 2.6, 0.18, 1.0);
        float silverLining = pow(max(dot(dir, sunDir), 0.0), 8.0) * (1.0 - c) * 1.4;
        vec3 dayShade = mix(midSky * 0.68 + vec3(0.20, 0.23, 0.28), horizon * 0.92, 0.28);
        vec3 dayTop = vec3(1.16, 1.14, 1.10) + horizon * (0.18 + silverLining);
        vec3 cloudShade = mix(dayShade, zenith * 0.85 + vec3(0.05, 0.07, 0.11), uNightFactor * 0.88);
        vec3 cloudTop = mix(dayTop, midSky * 0.78 + vec3(0.14, 0.18, 0.26), uNightFactor * 0.86);
        vec3 cloudCol = mix(cloudShade, cloudTop, lit);
        col = mix(col, cloudCol, cloudMask * 0.82);
    }

    // Crisp sun glow + solar disc (attenuated at night)
    float dayVis = 1.0 - smoothstep(0.25, 0.85, uNightFactor);
    float mu = max(dot(dir, sunDir), 0.0);
    float mieBroad = pow(mu, 18.0) * 0.20 * dayVis;
    float mieTight = pow(mu, 96.0) * 0.62 * dayVis;
    float disc = smoothstep(0.9970, 0.9989, mu) * 3.6 * dayVis;
    col += horizon * mieBroad + vec3(1.22, 1.14, 0.96) * mieTight + vec3(2.9, 2.8, 2.5) * disc;

    // Distant horizon mountain ridge silhouette band for realistic open-world depth!
    float az = atan(dir.z, dir.x);
    float ridgeH = 0.012 + 0.022 * fbm4(vec2(az * 3.6 + 1.4, 2.7)) + 0.010 * sin(az * 9.0);
    if (dir.y > -0.04 && dir.y < ridgeH) {
        float ridgeAlpha = smoothstep(-0.02, 0.005, dir.y) * (1.0 - smoothstep(ridgeH - 0.006, ridgeH, dir.y));
        vec3 farRange = mix(midSky * 0.56 + horizon * 0.34, horizon * 0.92, smoothstep(0.0, ridgeH, dir.y));
        col = mix(col, farRange, ridgeAlpha * 0.72);
    }

    // Delicate atmospheric horizon veil
    float dustBand = exp(-elev * 22.0);
    col = mix(col, horizon, dustBand * (0.10 + 0.08 * uFogBoost));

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
uniform sampler2D uDetailAlbedo;
uniform sampler2D uDetailNormal;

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
uniform float uGrassAmount;
uniform float uSandRipple;
uniform vec3 uCarPositions[12];
uniform float uTime;
uniform float uWaterY;
uniform float uFogDensity;
uniform float uFogBoost;
uniform float uNightFactor;
uniform float uRainWetness;
uniform vec3 uHeadlightPos;
uniform vec3 uHeadlightDir;
uniform float uHeadlightPower;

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

// World-space triplanar sampling eliminates UV stretching on vertical canyon walls and mountains!
vec3 sampleTriplanar(sampler2D tex, vec3 p, vec3 N, float scale) {
    vec3 w = pow(abs(N), vec3(4.0));
    w /= max(w.x + w.y + w.z, 0.0001);
    if (w.y > 0.92) {
        return texture(tex, p.xz * scale).rgb;
    }
    return texture(tex, p.zy * scale).rgb * w.x +
           texture(tex, p.xz * scale).rgb * w.y +
           texture(tex, p.xy * scale).rgb * w.z;
}

vec3 sampleTriplanarNormal(sampler2D tex, vec3 p, vec3 N, float scale, float strength) {
    vec3 w = pow(abs(N), vec3(4.0));
    w /= max(w.x + w.y + w.z, 0.0001);
    if (w.y > 0.92) {
        vec3 tnY = texture(tex, p.xz * scale).xyz * 2.0 - 1.0;
        tnY.xy *= strength;
        return normalize(vec3(tnY.x, N.y, tnY.y));
    }
    vec3 tnX = texture(tex, p.zy * scale).xyz * 2.0 - 1.0;
    vec3 tnY = texture(tex, p.xz * scale).xyz * 2.0 - 1.0;
    vec3 tnZ = texture(tex, p.xy * scale).xyz * 2.0 - 1.0;
    tnX.xy *= strength; tnY.xy *= strength; tnZ.xy *= strength;
    vec3 nx = vec3(N.x, tnX.y, tnX.x);
    vec3 ny = vec3(tnY.x, N.y, tnY.y);
    vec3 nz = vec3(tnZ.x, tnZ.y, N.z);
    return normalize(nx * w.x + ny * w.y + nz * w.z);
}

void main() {
    vec3 baseN = normalize(vWorldNormal);
    vec3 V = normalize(uCamPos - vWorldPos);
    vec3 L = normalize(uSunDir);

    // vColor.a encodes material:
    //  < -0.5  : natural botanical foliage / bark / rally arch / timber props
    //  0.0..1.0: terrain road-to-rock blend factor
    bool isProp = (vColor.a < -0.5);
    float rockMask = clamp(vColor.a, 0.0, 1.0);

    vec3 albedo;
    vec3 N;
    float roughness;
    float metallic = 0.0;
    float snowMask = 0.0;

    float dist = length(vWorldPos - uCamPos);

    if (isProp) {
        // Photorealistic botanical foliage variation & bark texture noise
        float micro = (dist < 140.0) ? (0.84 + 0.32 * detailNoise(vWorldPos.xz * 3.4 + vWorldPos.y * 2.6)) : 1.0;
        float branchAO = 0.88 + 0.16 * detailNoise(vWorldPos.xz * 0.9 - vWorldPos.y * 1.1);
        albedo = toLinear(vColor.rgb) * micro * branchAO;
        N = baseN;
        roughness = 0.84;
        metallic = 0.0;
    } else {
        // Faster longitudinal UV tiling gives razor-crisp close-range road speed cues
        vec2 roadUv = vUv * vec2(1.0, 0.92);
        vec2 detUv = vWorldPos.xz * 0.14;
        vec3 Q1 = dFdx(vWorldPos);
        vec3 Q2 = dFdy(vWorldPos);
        vec2 st1 = dFdx(roadUv);
        vec2 st2 = dFdy(roadUv);

        // Multi-scale macro + close-up micro variation breaks up any tiling
        float macroVar = detailNoise(vWorldPos.xz * 0.065) * 0.62 + detailNoise(vWorldPos.xz * 0.24) * 0.38;
        float microGrain = (dist < 42.0)
            ? mix(1.0, 0.86 + 0.28 * detailNoise(vWorldPos.xz * 6.8), 1.0 - smoothstep(10.0, 42.0, dist))
            : 1.0;

        float roadOrganic = smoothstep(0.05, 0.42, rockMask + (macroVar - 0.5) * 0.16);
        float flatness = smoothstep(0.62, 0.90, baseN.y);
        float openFlatMask = flatness * smoothstep(0.05, 0.55, rockMask);
        float openMix = clamp(max(uGrassAmount, uSandRipple) * openFlatMask, 0.0, 0.94);

        // Layer 1: Road surface (gravel, aggregate & twin tire ruts)
        vec3 roadAlb = vec3(0.0);
        vec3 Nroad = baseN;
        float roadRgh = 0.86;
        float trackWear = 0.0;
        if (roadOrganic < 0.985) {
            vec3 roadTex = texture(uRoadAlbedo, roadUv).rgb;
            vec3 roadNrm = texture(uRoadNormal, roadUv).rgb;
            roadRgh = texture(uRoadRough, roadUv).r;
            float rutL = smoothstep(0.11, 0.02, abs(vUv.x - 0.34));
            float rutR = smoothstep(0.11, 0.02, abs(vUv.x - 0.66));
            trackWear = max(rutL, rutR) * (1.0 - rockMask);
            roadAlb = toLinear(roadTex) * toLinear(vColor.rgb) * (1.36 * (0.86 + 0.28 * macroVar)) * mix(1.0, 0.82, trackWear * 0.50);
            float det = st1.x * st2.y - st1.y * st2.x;
            vec3 rawT = (abs(det) < 1e-6) ? vec3(1.0, 0.0, 0.0) : (det >= 0.0 ? (Q1 * st2.y - Q2 * st1.y) : (Q2 * st1.y - Q1 * st2.y));
            vec3 projT = rawT - baseN * dot(baseN, rawT);
            if (dot(projT, projT) < 1e-8) {
                vec3 fallback = (abs(baseN.y) < 0.99) ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
                projT = cross(fallback, baseN);
            }
            vec3 T = normalize(projT);
            vec3 B = cross(baseN, T);
            vec3 tbnN = roadNrm * 2.0 - 1.0;
            tbnN.xy *= 2.05;
            Nroad = normalize(T * tbnN.x + B * tbnN.y + baseN * max(tbnN.z, 0.12));
        }

        // Layer 2: Organic Open-World Ground Detail (Grass turf vs Wind-Rippled Sand)
        vec3 openAlb = vec3(0.0);
        vec3 Ndet = baseN;
        if (openMix > 0.015) {
            vec4 detSample = texture(uDetailAlbedo, detUv);
            vec3 detNrm = texture(uDetailNormal, detUv).rgb * 2.0 - 1.0;
            detNrm.xy *= 1.55;
            vec3 detT = normalize(vec3(1.0, 0.0, 0.0) - baseN * baseN.x);
            vec3 detB = cross(baseN, detT);
            Ndet = normalize(detT * detNrm.x + detB * detNrm.y + baseN * max(detNrm.z, 0.12));

            float rippleMod = 0.82 + 0.36 * detSample.a;
            vec3 sandAlb = mix(toLinear(uRockTintLow), toLinear(uRockTintHigh), 0.55) * rippleMod * (0.88 + 0.24 * macroVar);
            vec3 turfTint = mix(detSample.rgb, uLedgeDustColor * (0.85 + 0.35 * detSample.g), 0.42);
            vec3 grassAlb = toLinear(turfTint) * (0.84 + 0.32 * macroVar);
            openAlb = mix(sandAlb, grassAlb, clamp(uGrassAmount * (0.72 + 0.38 * macroVar), 0.0, 1.0));
        }

        // Layer 3: Triplanar Stratified Geological Cliff Rock (zero vertical stretching!)
        vec3 rockAlb = vec3(0.0);
        vec3 Nrock = baseN;
        if (roadOrganic > 0.015 && openMix < 0.985) {
            vec3 rockTriAlb = sampleTriplanar(uRockAlbedo, vWorldPos, baseN, 0.052);
            float rockLum = dot(rockTriAlb, vec3(0.30, 0.59, 0.11));
            vec3 biomeRock = mix(uRockTintLow, uRockTintHigh, clamp(rockLum * 1.28, 0.0, 1.0));
            rockAlb = toLinear(biomeRock) * (0.60 + 0.78 * rockLum) * (0.88 + 0.24 * macroVar);
            Nrock = sampleTriplanarNormal(uRockNormal, vWorldPos, baseN, 0.052, 1.35);
        }

        // Blend Road -> Cliff -> Open Grass/Sand seamlessly
        vec3 terrainAlb = mix(roadAlb, rockAlb, roadOrganic);
        terrainAlb = mix(terrainAlb, openAlb, openMix);

        // Darken narrow road shoulder crease subtly
        float edgeWear = smoothstep(0.18, 0.50, rockMask) * (1.0 - smoothstep(0.50, 0.85, rockMask));
        terrainAlb *= (1.0 - edgeWear * 0.10);

        albedo = terrainAlb * microGrain;

        vec3 Nground = mix(Nroad, Nrock, roadOrganic);
        N = normalize(mix(Nground, Ndet, openMix));
        roughness = mix(clamp(roadRgh - trackWear * 0.12, 0.42, 0.96), mix(0.88, 0.92, openMix), roadOrganic);

        // Natural moss/sand dusting on exposed rock ledges
        float ledgeDust = smoothstep(0.68, 0.94, baseN.y) * roadOrganic * (1.0 - openMix) * (0.45 + 0.55 * macroVar);
        albedo = mix(albedo, toLinear(uLedgeDustColor) * (0.86 + 0.28 * macroVar), ledgeDust * 0.30);

        // Crisp high-altitude Alpine snow caps (with subtle crystalline sparkle)
        if (uSnowCap > 0.01) {
            float snowH = smoothstep(13.0, 28.0, vWorldPos.y);
            float snowSlope = smoothstep(0.32, 0.72, baseN.y);
            snowMask = snowH * snowSlope * rockMask * uSnowCap;
            albedo = mix(albedo, toLinear(vec3(0.95, 0.97, 1.0)), snowMask);
            roughness = mix(roughness, 0.42, snowMask);
        }
    }

    // Wet shoreline darkening + rain puddle specular sheen
    float waterDepth = max(uWaterY - vWorldPos.y, 0.0);
    float shoreWet = 1.0 - smoothstep(-0.05, 1.05, vWorldPos.y - uWaterY);
    float rainPuddle = (!isProp)
        ? uRainWetness * (0.42 + 0.42 * smoothstep(0.35, 0.78, detailNoise(vWorldPos.xz * 0.34)))
        : uRainWetness * 0.30;
    if (!isProp) {
        albedo *= mix(1.0, 0.44, shoreWet) * mix(1.0, 0.72, rainPuddle);
        roughness = mix(roughness, 0.12, max(shoreWet, rainPuddle * 0.88));
    } else {
        roughness = mix(roughness, roughness * 0.55, rainPuddle);
    }

    float shadow = (dist < 42.0) ? sampleShadowPCF(uShadowMap, vLightSpacePos, baseN, L) : 1.0;

    // Real-time soft ground contact shadow AO beneath all 12 vehicles (anchors every car solidly!)
    float contactAO = 1.0;
    if (!isProp && dist < 130.0 && rockMask < 0.85) {
        for (int ci = 0; ci < 12; ci++) {
            vec3 d = vWorldPos - uCarPositions[ci];
            if (abs(d.y) < 1.35) {
                float r2 = (d.x * d.x + d.z * d.z) * 0.21;
                contactAO = min(contactAO, smoothstep(0.42, 1.75, r2));
            }
        }
    }
    shadow *= mix(0.28, 1.0, contactAO);

    vec3 sunRadiance = uSunColor * 3.10;
    vec3 direct = cookTorrance(N, V, L, albedo, metallic, roughness, sunRadiance) * shadow;

    // Subtle warm sun translucency for trees & green foliage
    if (isProp) {
        float wrap = clamp((dot(baseN, L) + 0.40) / 1.40, 0.0, 1.0);
        direct += albedo * uSunColor * wrap * 0.26 * shadow;
    }

    // Natural sky-dome hemisphere ambient (dims smoothly under starry moonlight)
    float hemi = 0.5 + 0.5 * N.y;
    float dayFill = 1.0 - uNightFactor * 0.84;
    vec3 skyBounce = mix(uSkyHorizon * 0.34, uSkyZenith * 0.62 + vec3(0.26, 0.30, 0.36) * dayFill, hemi);
    vec3 groundBounce = uSkyHorizon * 0.20 + vec3(0.08, 0.07, 0.06) * dayFill;
    vec3 ambientSky = mix(groundBounce, skyBounce, hemi);
    if (snowMask > 0.01) {
        ambientSky = mix(ambientSky, uSkyZenith * 0.68 + vec3(0.30, 0.40, 0.56) * dayFill, snowMask * 0.65);
    }
    vec3 ambient = albedo * ambientSky * (0.76 + 0.24 * shadow) * mix(0.42, 1.0, contactAO);

    vec3 R = reflect(-V, N);
    float fresnel = pow(1.0 - max(dot(N, V), 0.0), 4.0);
    vec3 envRefl = envSkyColor(R, L, uSkyHorizon, uSkyZenith) * fresnel * (1.0 - roughness) * 0.42;

    // Defender 110 dual halogen/LED headlight beam illumination at night/dusk
    vec3 headLightContrib = vec3(0.0);
    if (uHeadlightPower > 0.01) {
        vec3 hFwd = normalize(uHeadlightDir);
        vec3 hRight = normalize(cross(hFwd, vec3(0.0, 1.0, 0.0)));
        vec3 toFrag = vWorldPos - uHeadlightPos;
        float dH = length(toFrag);
        if (dH < 72.0 && dH > 0.2) {
            vec3 dNorm = toFrag / dH;
            float cosCone = dot(dNorm, hFwd);
            float cone = smoothstep(0.75, 0.96, cosCone);
            float lat = abs(dot(toFrag, hRight));
            float dualBoost = 0.80 + 0.38 * exp(-pow((lat - 0.90) / 1.4, 2.0));
            float atten = 1.0 / (1.0 + 0.020 * dH + 0.0022 * dH * dH);
            float ndlH = max(dot(N, -dNorm), 0.14);
            vec3 beamCol = vec3(1.0, 0.94, 0.80) * uHeadlightPower * 4.2 * cone * atten * dualBoost;
            headLightContrib = albedo * beamCol * ndlH;
            vec3 Hh = normalize(V - dNorm);
            float specH = pow(max(dot(N, Hh), 0.0), mix(16.0, 92.0, 1.0 - roughness));
            headLightContrib += beamCol * specH * (0.28 + 0.90 * (1.0 - roughness));
        }
    }

    vec3 col = ambient + direct + envRefl + headLightContrib;

    // Projected animated Voronoi water caustics onto submerged riverbed & boulders
    if (waterDepth > 0.005 && !isProp) {
        vec2 cuv = vWorldPos.xz * 0.65;
        float c1 = causticPattern(cuv + vec2(uTime * 0.20, uTime * 0.12), uTime);
        float c2 = causticPattern(cuv * 1.48 - vec2(uTime * 0.16, -uTime * 0.22), uTime * 1.18);
        float caustic = clamp((c1 + c2) * 1.65, 0.0, 1.4);
        float fade = smoothstep(0.0, 0.10, waterDepth) * (1.0 - smoothstep(1.3, 3.2, waterDepth));
        col += vec3(1.15, 1.32, 1.25) * caustic * fade * (0.45 + 0.55 * shadow);
        col = mix(col, vec3(0.06, 0.18, 0.22), clamp(waterDepth * 0.26, 0.0, 0.45));
    }

    // Crystal-clear foreground & midground (zero fog up to 105m!), subtle atmospheric aerial perspective beyond
    float fogDist = max(dist - 105.0, 0.0);
    float fogFactor = 1.0 - exp(-fogDist * uFogDensity * (1.0 + 0.30 * uFogBoost));
    fogFactor = clamp(fogFactor, 0.0, 0.42);

    vec3 viewDir = normalize(vWorldPos - uCamPos);
    float sunScatter = pow(max(dot(viewDir, L), 0.0), 8.0);
    vec3 fogColor = mix(uFogColor, uFogSunColor, sunScatter * 0.35);
    col = mix(col, fogColor, fogFactor);

    fragColor = vec4(col, 1.0);
}
"""

    /**
     * 3. Photorealistic 5-Wave Water Surface: crisp Fresnel sky/cloud reflection, sparkling sun glints,
     *    Voronoi shallow caustics & organic coastal surf foam.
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
    p.y += sin(p.x * 0.65 + uTime * 2.4) * 0.042 + cos(p.z * 0.58 - uTime * 1.9) * 0.035;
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
uniform float uNightFactor;
uniform vec3 uHeadlightPos;
uniform vec3 uHeadlightDir;
uniform float uHeadlightPower;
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

    // 5-octave multi-directional Gerstner-like wave normal ripples
    float x = vWorldPos.x;
    float z = vWorldPos.z;
    float nx = cos(x * 0.85 + uTime * 2.2) * 0.068 +
               sin(z * 1.45 - uTime * 1.8) * 0.048 +
               cos((x - z) * 2.7 + uTime * 3.0) * 0.028 +
               sin((x * 1.8 + z * 2.4) - uTime * 3.6) * 0.018 +
               cos((x * 4.2 - z * 3.5) + uTime * 4.5) * 0.010;
    float nz = sin(z * 0.80 - uTime * 2.4) * 0.068 +
               cos(x * 1.30 + uTime * 1.7) * 0.048 +
               sin((x + z) * 2.4 - uTime * 2.8) * 0.028 +
               cos((z * 1.9 - x * 2.2) + uTime * 3.4) * 0.018 +
               sin((z * 4.0 + x * 3.3) - uTime * 4.2) * 0.010;
    vec3 N = normalize(vec3(nx, 1.0, nz));

    float cosTheta = max(dot(N, V), 0.0);
    float fresnel = clamp(0.02 + 0.98 * pow(1.0 - cosTheta, 5.0) + 0.05, 0.05, 0.92);

    vec3 R = reflect(-V, N);
    vec3 reflSky = envSkyColor(R, L, uSkyHorizon, uSkyZenith);
    // Razor-sharp sun/moon sparkles across wave crests!
    float specMain = pow(max(dot(R, L), 0.0), 340.0) * 5.6 * (1.0 - uNightFactor * 0.65);
    float specSparkle = pow(max(dot(R, L), 0.0), 48.0) * 0.45 * (1.0 - uNightFactor * 0.55);

    float c = caustic(vWorldPos.xz * 0.62 + vec2(uTime * 0.16, -uTime * 0.13), uTime);
    vec3 causticTint = mix(vec3(0.95, 1.18, 1.22), uWaterTint * 2.6 + vec3(0.3), 0.32);
    float causticVis = mix(0.58, 0.16, uNightFactor);
    vec3 waterBase = uWaterTint * (1.0 - uNightFactor * 0.62);
    vec3 col = mix(waterBase, reflSky, fresnel) + causticTint * (c * causticVis) + vec3(2.4, 2.3, 2.0) * (specMain + specSparkle);

    if (uHeadlightPower > 0.01) {
        vec3 toFrag = vWorldPos - uHeadlightPos;
        float dH = length(toFrag);
        if (dH < 64.0 && dH > 0.3) {
            vec3 dNorm = toFrag / dH;
            float cone = smoothstep(0.75, 0.96, dot(dNorm, normalize(uHeadlightDir)));
            float atten = 1.0 / (1.0 + 0.025 * dH + 0.0025 * dH * dH);
            vec3 Hh = normalize(V - dNorm);
            float glint = pow(max(dot(N, Hh), 0.0), 110.0);
            col += vec3(1.0, 0.95, 0.82) * uHeadlightPower * cone * atten * (0.45 + 3.2 * glint);
        }
    }

    float edgeDist = min(vUv.x, 1.0 - vUv.x);
    float edgeFade = smoothstep(0.0, 0.10, edgeDist);
    float foamNoise = 0.5 + 0.5 * sin(vWorldPos.z * 2.4 + uTime * 2.2) * cos(vWorldPos.x * 1.8 - uTime * 1.5);
    float foam = (1.0 - smoothstep(0.03, 0.15, edgeDist)) * foamNoise;
    vec3 foamCol = mix(vec3(0.96, 0.98, 1.0), uSkyHorizon + vec3(0.28, 0.32, 0.38), uNightFactor * 0.72);
    col = mix(col, foamCol, clamp(foam * 0.52, 0.0, 0.52));

    float dist = length(vWorldPos - uCamPos);
    float fogDist = max(dist - 105.0, 0.0);
    float fogFactor = clamp(1.0 - exp(-fogDist * uFogDensity * (1.0 + 0.30 * uFogBoost)), 0.0, 0.40);
    col = mix(col, uFogColor, fogFactor);

    float alpha = clamp(0.46 + fresnel * 0.44 + c * 0.16 + foam * 0.25, 0.0, 0.94) * edgeFade;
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
uniform float uNightFactor;
uniform float uRainWetness;
uniform float uUseBodyTint;
uniform vec3 uBodyTint;
uniform float uGhostMode;

out vec4 fragColor;

$PBR_COMMON

void main() {
    vec3 N = normalize(vWorldNormal);
    vec3 V = normalize(uCamPos - vWorldPos);
    vec3 L = normalize(uSunDir);

    // vColor.a encodes material:
    //  0.00 = glowing lamp / roof LED / taillight cluster
    //  0.20 = vulcanized rubber off-road tire
    //  0.48 = dark matte ABS trim / louver / chassis / bumper
    //  0.68 = brushed steel / anodized alloy rim / beadlock / caliper
    //  0.75 = tinted automotive sky-mirror glass
    //  0.85+ = metallic dual-lobe clearcoat body paint (0.92..0.95 primary livery panels)
    float mat = vColor.a;
    vec3 baseCol = toLinear(vColor.rgb);

    if (uGhostMode > 0.5) {
        float fres = pow(1.0 - max(dot(N, V), 0.0), 2.0);
        float scan = 0.84 + 0.16 * sin(vLocalPos.y * 18.0 + vWorldPos.z * 2.5);
        vec3 ghostCol = vec3(0.18, 0.90, 1.0) * (0.48 + 1.35 * fres) * scan;
        fragColor = vec4(ghostCol, 0.44);
        return;
    }

    if (uUseBodyTint > 0.5 && mat > 0.915) {
        float shade = (mat > 0.935) ? 1.0 : 0.74;
        baseCol = toLinear(uBodyTint * shade);
    }

    // Seamless local weathering sample for metallic micro-flake & wheel-arch dust
    vec2 wUv = vLocalPos.xz * 0.48 + vLocalPos.xy * 0.36;
    vec3 wTex = texture(uWeatherTex, wUv).rgb;
    float scratch = wTex.g;
    float dustMask = wTex.b;

    if (mat < 0.08) {
        float isBrake = (baseCol.r > 0.25 && baseCol.g < 0.20) ? 1.0 : 0.0;
        float isAmber = (baseCol.r > 0.25 && baseCol.g >= 0.20 && baseCol.b < 0.12) ? 1.0 : 0.0;
        float isLed   = 1.0 - max(isBrake, isAmber);
        float pulse = mix(1.0, 2.0 + uBrakeGlow * 4.4, isBrake);
        pulse = mix(pulse, 1.45, isAmber);
        pulse += isLed * (1.15 + uNightFactor * 2.55);
        fragColor = vec4(baseCol * pulse, 1.0);
        return;
    }

    float metallic = 0.08;
    float roughness = 0.78;
    float isPaint = 0.0;
    float isGlass = 0.0;
    float coatWeight = 0.0;

    if (mat > 0.80) {
        // AAA Metallic dual-lobe clearcoat bodywork with realistic lower wheel-arch dust only
        float lowerDirt = (1.0 - smoothstep(0.14, 0.36, vLocalPos.y)) * (0.28 + 0.72 * dustMask);
        vec3 flakePaint = baseCol * (0.96 + 0.09 * scratch);
        baseCol = mix(flakePaint, toLinear(vec3(0.46, 0.34, 0.23)), lowerDirt * 0.24);
        metallic = mix(0.68, 0.14, lowerDirt * 0.75);
        roughness = mix(0.20, 0.74, lowerDirt);
        roughness = clamp(roughness + (scratch - 0.5) * 0.04, 0.14, 0.82);
        isPaint = 1.0;
        coatWeight = mix(1.0, 0.20, lowerDirt);
    } else if (mat > 0.73) {
        // Deep tinted obsidian glass with mirror-crisp sky & horizon reflection
        baseCol = mix(baseCol, toLinear(vec3(0.03, 0.055, 0.065)), 0.78);
        metallic = 0.12;
        roughness = 0.04;
        isGlass = 1.0;
    } else if (mat > 0.60) {
        // Crisp brushed steel / alloy wheel rim / beadlock ring / caliper
        baseCol = baseCol * (0.96 + 0.06 * scratch);
        metallic = 0.90;
        roughness = 0.17 + (scratch - 0.5) * 0.05;
    } else if (mat > 0.35) {
        // Satin dark ABS trim, louvers, bull-bar, chassis
        metallic = 0.26;
        roughness = 0.56;
    } else {
        // Deep vulcanized off-road tire rubber with subtle tread dust
        float treadDust = (0.22 + 0.55 * dustMask) * 0.22;
        baseCol = mix(baseCol, toLinear(vec3(0.42, 0.30, 0.20)), treadDust);
        metallic = 0.0;
        roughness = 0.84;
    }

    // Wetness sheen from oasis/coastal water and active rain
    float totalWet = max(uWetness, uRainWetness * 0.78);
    roughness = mix(roughness, roughness * 0.34, totalWet);
    coatWeight = mix(coatWeight, 1.0, totalWet * isPaint);

    float shadow = mix(0.42, 1.0, sampleShadowPCF(uShadowMap, vLightSpacePos, N, L));
    vec3 sunRadiance = uSunColor * 3.15;
    vec3 direct = cookTorrance(N, V, L, baseCol, metallic, roughness, sunRadiance) * shadow;

    // Image-Based Sky/Horizon Specular Reflection
    vec3 R = reflect(-V, N);
    vec3 F0 = mix(vec3(isGlass > 0.5 ? 0.095 : 0.04), baseCol, metallic);
    vec3 F = fresnelSchlick(max(dot(N, V), 0.0), F0);
    float reflBoost = mix(1.0 - roughness * 0.68, 1.55, isGlass);
    vec3 envRefl = envSkyColor(R, L, uSkyHorizon, uSkyZenith) * F * reflBoost;

    // Second clearcoat / glass mirror specular lobe
    if (isPaint > 0.5 || isGlass > 0.5) {
        vec3 H = normalize(V + L);
        float NdotL = max(dot(N, L), 0.0);
        float coatRough = isGlass > 0.5 ? 0.035 : 0.075;
        float Dcc = distributionGGX(N, H, coatRough);
        vec3 Fcc = fresnelSchlick(max(dot(H, V), 0.0), vec3(isGlass > 0.5 ? 0.09 : 0.045));
        float ccW = isGlass > 0.5 ? 1.35 : coatWeight;
        direct += Dcc * Fcc * sunRadiance * NdotL * 0.28 * shadow * ccW;
        vec3 FccEnv = fresnelSchlick(max(dot(N, V), 0.0), vec3(isGlass > 0.5 ? 0.09 : 0.045));
        envRefl += envSkyColor(R, L, uSkyHorizon, uSkyZenith) * FccEnv * 0.72 * ccW;
    }

    // Hemisphere ambient occlusion (darker under chassis, dims smoothly under night skies)
    float bodyAO = smoothstep(0.08, 0.92, vLocalPos.y);
    float hemi = 0.5 + 0.5 * N.y;
    float dayFill = 1.0 - uNightFactor * 0.80;
    vec3 skyAmb = uSkyZenith * 0.52 + vec3(0.28, 0.32, 0.36) * dayFill;
    vec3 groundAmb = uSkyHorizon * 0.20 + vec3(0.09, 0.08, 0.07) * dayFill;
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

float rgbLuma(vec3 c) {
    return dot(c, vec3(0.299, 0.587, 0.114));
}

vec3 sampleSceneFXAA(vec2 uv) {
    vec2 t = uTexelSize;
    vec3 rgbM  = texture(uSceneTex, uv).rgb;
    vec3 rgbNW = texture(uSceneTex, uv + vec2(-t.x, -t.y)).rgb;
    vec3 rgbNE = texture(uSceneTex, uv + vec2( t.x, -t.y)).rgb;
    vec3 rgbSW = texture(uSceneTex, uv + vec2(-t.x,  t.y)).rgb;
    vec3 rgbSE = texture(uSceneTex, uv + vec2( t.x,  t.y)).rgb;

    float lumaM  = rgbLuma(acesToneMap(rgbM));
    float lumaNW = rgbLuma(acesToneMap(rgbNW));
    float lumaNE = rgbLuma(acesToneMap(rgbNE));
    float lumaSW = rgbLuma(acesToneMap(rgbSW));
    float lumaSE = rgbLuma(acesToneMap(rgbSE));

    float lumaMin = min(lumaM, min(min(lumaNW, lumaNE), min(lumaSW, lumaSE)));
    float lumaMax = max(lumaM, max(max(lumaNW, lumaNE), max(lumaSW, lumaSE)));
    if ((lumaMax - lumaMin) < max(0.035, lumaMax * 0.12)) {
        return rgbM;
    }

    vec2 dir;
    dir.x = -((lumaNW + lumaNE) - (lumaSW + lumaSE));
    dir.y =  ((lumaNW + lumaSW) - (lumaNE + lumaSE));
    float dirReduce = max((lumaNW + lumaNE + lumaSW + lumaSE) * 0.03125, 0.0078125);
    float rcpDirMin = 1.0 / (min(abs(dir.x), abs(dir.y)) + dirReduce);
    dir = clamp(dir * rcpDirMin, vec2(-6.0), vec2(6.0)) * t;

    vec3 rgbA = 0.5 * (
        texture(uSceneTex, uv + dir * (1.0 / 3.0 - 0.5)).rgb +
        texture(uSceneTex, uv + dir * (2.0 / 3.0 - 0.5)).rgb
    );
    vec3 rgbB = rgbA * 0.5 + 0.25 * (
        texture(uSceneTex, uv + dir * -0.5).rgb +
        texture(uSceneTex, uv + dir *  0.5).rgb
    );

    float lumaB = rgbLuma(acesToneMap(rgbB));
    return (lumaB < lumaMin || lumaB > lumaMax) ? rgbA : rgbB;
}

vec3 sampleBloom(vec2 uv) {
    vec3 sum = vec3(0.0);
    const vec2 offsets[8] = vec2[8](
        vec2( 1.8,  0.0), vec2(-1.8,  0.0), vec2( 0.0,  1.8), vec2( 0.0, -1.8),
        vec2( 3.2,  3.2), vec2(-3.2,  3.2), vec2( 3.2, -3.2), vec2(-3.2, -3.2)
    );
    for (int i = 0; i < 8; i++) {
        vec3 s = texture(uSceneTex, uv + offsets[i] * uTexelSize * 1.45).rgb;
        float lum = dot(s, vec3(0.2126, 0.7152, 0.0722));
        float weight = smoothstep(1.48, 3.25, lum);
        sum += s * weight;
    }
    return sum * 0.125;
}

void main() {
    // Anti-aliased scene sample via luma-guided FXAA (run once, never 3x!)
    vec2 centered = vUv - vec2(0.5);
    float rDist = length(centered);
    vec3 col = sampleSceneFXAA(vUv);

    float ca = uBoostAmt * rDist * 0.0036;
    if (ca > 0.0002) {
        col.r = mix(col.r, texture(uSceneTex, vUv + centered * ca).r, 0.85);
        col.b = mix(col.b, texture(uSceneTex, vUv - centered * ca).b, 0.85);
    }

    // High-speed peripheral radial motion blur while keeping center road & vehicle razor crisp
    float edgeBlurAmt = smoothstep(0.32, 0.80, rDist) * clamp(max(uSpeedNorm - 0.52, 0.0) * 0.42 + uBoostAmt * 0.35, 0.0, 0.38);
    if (edgeBlurAmt > 0.01) {
        vec3 streak = (
            texture(uSceneTex, vUv - centered * (edgeBlurAmt * 0.045)).rgb +
            texture(uSceneTex, vUv - centered * (edgeBlurAmt * 0.090)).rgb
        ) * 0.5;
        col = mix(col, streak, edgeBlurAmt * 0.75);
    }

    // Crisp unsharp-mask micro-clarity filter (0.22 preserves FXAA smooth silhouettes)
    vec3 blur4 = (
        texture(uSceneTex, vUv + vec2( uTexelSize.x, 0.0)).rgb +
        texture(uSceneTex, vUv + vec2(-uTexelSize.x, 0.0)).rgb +
        texture(uSceneTex, vUv + vec2(0.0,  uTexelSize.y)).rgb +
        texture(uSceneTex, vUv + vec2(0.0, -uTexelSize.y)).rgb
    ) * 0.25;
    col = max(col + (col - blur4) * 0.22, vec3(0.0));

    // Smooth 8-tap HDR bloom
    vec3 bloom = sampleBloom(vUv);
    col += bloom * (0.14 + 0.12 * uBoostAmt);

    // Clean daylight exposure + ACES Filmic curve
    col *= 1.06;
    col = acesToneMap(col);

    // Natural vibrance boost so foliage greens, skies, ochres & bodywork feel crisp and alive
    float luma = dot(col, vec3(0.2126, 0.7152, 0.0722));
    col = clamp(mix(vec3(luma), col, 1.16), 0.0, 1.0);

    // Subtle optical vignette
    float vig = 1.0 - smoothstep(0.58, 1.24, rDist * (1.0 + uSpeedNorm * 0.09));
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
