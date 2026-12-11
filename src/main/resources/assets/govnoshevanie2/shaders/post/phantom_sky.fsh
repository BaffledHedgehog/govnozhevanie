#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;
uniform sampler2D CelestialAtlasSampler;
uniform sampler2D PhantomStateSampler;
layout(location = 0) out vec4 fragColor;

const int CONTROL_RED = 231;
const int DAY_SKY_RED = 229;
const int NIGHT_SKY_RED = 230;
bool bodyDepth(float depth) { return (floatBitsToUint(depth) & 0xfffe0000u) == 0x33d60000u; }

int redTag(vec4 color) { return int(round(color.r * 255.0)); }
int alphaByte(vec4 color) { return int(round(color.a * 255.0)); }

int controlValue(int slot, vec4 state0, vec4 state1) {
    if (state1.a <= 0.5) return 0;
    if (slot < 4) return int(round(state0[clamp(slot, 0, 3)] * 255.0));
    if (slot < 7) return int(round(state1[clamp(slot - 4, 0, 2)] * 255.0));
    return 0;
}

bool controlRowValid(vec4 state1) {
    return state1.a > 0.5;
}

bool outlineActive() { return texelFetch(PhantomStateSampler, ivec2(2, 0), 0).a > 0.5; }
bool inOutlineRow(ivec2 pixel, ivec2 size) {
    vec2 uv = (vec2(pixel) + 0.5) / vec2(size);
    if (abs(uv.y - 0.030) > 0.0051) return false;
    for (int slot = 0; slot < 9; ++slot)
        if (abs(uv.x - (0.012 + float(slot) * 0.016)) <= 0.0051) return true;
    return false;
}
vec2 proxyCorner(int index, ivec2 size) {
    uvec3 data = uvec3(round(texelFetch(PhantomStateSampler, ivec2(index + 2, 0), 0).rgb * 255.0));
    return vec2((data.r << 4) | (data.g >> 4), ((data.g & 15u) << 8) | data.b) / 4095.0 * vec2(size);
}
bool proxyOutline(ivec2 pixel, ivec2 size) {
    vec2 p = vec2(pixel) + 0.5;
    for (int a = 0; a < 8; ++a) {
        vec2 start = proxyCorner(a, size);
        for (int axis = 0; axis < 3; ++axis) {
            int b = a ^ (1 << axis);
            if (b < a) continue;
            vec2 delta = proxyCorner(b, size) - start;
            float t = clamp(dot(p - start, delta) / max(dot(delta, delta), 0.001), 0.0, 1.0);
            if (length(p - start - t * delta) < 2.5) return true;
        }
    }
    return false;
}

bool inControlRow(ivec2 pixel, ivec2 size) {
    vec2 uv = (vec2(pixel) + vec2(0.5)) / vec2(size);
    if (abs(uv.y - 0.012) > 0.0051) return false;
    for (int slot = 0; slot < 7; ++slot) {
        if (abs(uv.x - (0.012 + float(slot) * 0.016)) <= 0.0051) return true;
    }
    return false;
}

bool privateMarker(vec4 color, ivec2 pixel, ivec2 size, bool validRow) {
    int tag = redTag(color);
    if (tag == CONTROL_RED && validRow && inControlRow(pixel, size)
            && int(round(color.g * 255.0)) < 7) return true;
    if (validRow && outlineActive() && inOutlineRow(pixel, size)) return true;
    if (bodyDepth(texelFetch(DepthSampler, pixel, 0).r)) return true;
    return (tag == DAY_SKY_RED || tag == NIGHT_SKY_RED) && alphaByte(color) == 253;
}

vec3 fallbackSky(float dayPhase, float elevation) {
    elevation = clamp(elevation, 0.0, 1.0);
    if (dayPhase < 0.5) {
        return mix(vec3(0.60, 0.74, 0.91), vec3(0.20, 0.40, 0.78), elevation);
    }
    return mix(vec3(0.010, 0.016, 0.040), vec3(0.025, 0.045, 0.13), elevation);
}

vec3 skyBackground(ivec2 pixel, ivec2 size, bool validRow, float dayPhase) {
    // Sample the same screen row, where the vanilla sky gradient has the same
    // vertical elevation. This retains the horizon/zenith tint while avoiding
    // the celestial quad being replaced and bright stars/sun pixels.
    vec3 sum = vec3(0.0);
    float totalWeight = 0.0;
    vec4 leftNear = vec4(0.0, 0.0, 0.0, -1.0), leftFar = leftNear;
    vec4 rightNear = leftNear, rightFar = leftNear;
    for (int i = 0; i < 32; ++i) {
        int x = clamp((i * 2 + 1) * size.x / 64, 0, size.x - 1);
        ivec2 p = ivec2(x, pixel.y);
        if (texelFetch(DepthSampler, p, 0).r > 0.0) continue;
        vec4 sampleColor = texelFetch(SceneSampler, p, 0);
        if (privateMarker(sampleColor, p, size, validRow)) continue;
        float luma = dot(sampleColor.rgb, vec3(0.2126, 0.7152, 0.0722));
        if (luma > 0.82) continue;
        vec3 cleanColor = sampleColor.rgb;
        for (int side = -1; side <= 1; side += 2) {
            ivec2 neighbor = clamp(p + ivec2(side, 0), ivec2(0), size - ivec2(1));
            vec4 value = texelFetch(SceneSampler, neighbor, 0);
            if (texelFetch(DepthSampler, neighbor, 0).r == 0.0 && !privateMarker(value, neighbor, size, validRow))
                cleanColor = min(cleanColor, value.rgb);
        }
        float weight = 1.0 / pow(1.0 + abs(float(x - pixel.x)) / 24.0, 4.0);
        sum += cleanColor * weight;
        totalWeight += weight;
        vec4 candidate = vec4(cleanColor, float(x));
        if (x < pixel.x) {
            if (leftNear.w < 0.0 || float(x) > leftNear.w) { leftFar = leftNear; leftNear = candidate; }
            else if (leftFar.w < 0.0 || float(x) > leftFar.w) leftFar = candidate;
        } else {
            if (rightNear.w < 0.0 || float(x) < rightNear.w) { rightFar = rightNear; rightNear = candidate; }
            else if (rightFar.w < 0.0 || float(x) < rightFar.w) rightFar = candidate;
        }
    }
    if (leftFar.w >= 0.0 && rightFar.w >= 0.0) {
        vec4 samples[4] = vec4[4](leftFar, leftNear, rightNear, rightFar);
        vec3 curve = vec3(0.0);
        for (int i = 0; i < 4; ++i) {
            float coefficient = 1.0;
            for (int j = 0; j < 4; ++j) if (j != i)
                coefficient *= (float(pixel.x) - samples[clamp(j,0,3)].w)
                    / (samples[clamp(i,0,3)].w - samples[clamp(j,0,3)].w);
            curve += samples[clamp(i,0,3)].rgb * coefficient;
        }
        return clamp(curve, vec3(0.0), vec3(1.0));
    }
    if (totalWeight > 0.0) return sum / totalWeight;
    for (int radius = 1; radius <= size.x / 2; radius *= 2) {
        for (int side = -1; side <= 1; side += 2) {
            ivec2 p = ivec2(clamp(pixel.x + radius * side, 0, size.x - 1), pixel.y);
            if (texelFetch(DepthSampler, p, 0).r == 0.0) {
                vec4 sampleColor = texelFetch(SceneSampler, p, 0);
                if (!privateMarker(sampleColor, p, size, validRow)) return sampleColor.rgb;
            }
        }
    }
    // Closed rooms contain no depth-zero sky pixels; never leak the sentinel
    // marker color into the output in that case.
    return fallbackSky(dayPhase, float(pixel.y) / float(size.y));
}

vec4 atlasTexel(int row, vec2 uv) {
    ivec2 pixel = ivec2(clamp(uv, vec2(0.0), vec2(0.99999)) * 32.0);
    return texelFetch(CelestialAtlasSampler, ivec2(pixel.x, row * 32 + pixel.y), 0);
}

vec3 nearbyWorldColor(ivec2 pixel, float depth, ivec2 size, bool validRow) {
    const ivec2 directions[8] = ivec2[8](ivec2(-1, 0), ivec2(1, 0), ivec2(0, -1), ivec2(0, 1),
        ivec2(-1, -1), ivec2(-1, 1), ivec2(1, -1), ivec2(1, 1));
    for (int radius = 1; radius <= 8; radius *= 2) {
        vec3 sum = vec3(0.0);
        int count = 0;
        for (int i = 0; i < 8; ++i) {
            ivec2 p = clamp(pixel + directions[i] * radius, ivec2(0), size - ivec2(1));
            vec4 color = texelFetch(SceneSampler, p, 0);
            float candidateDepth = texelFetch(DepthSampler, p, 0).r;
            if (privateMarker(color, p, size, validRow) || abs(candidateDepth - depth) > 0.0005) continue;
            sum += color.rgb;
            count++;
        }
        if (count > 0) return sum / float(count);
    }
    return texelFetch(SceneSampler, pixel, 0).rgb;
}

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

vec3 proceduralSkyCube(bool night, vec2 uv, float dayPhase, int moonPhase, vec3 currentSky, bool overworld) {
    if (overworld && ((night && dayPhase >= 0.5) || (!night && dayPhase < 0.5))) return currentSky;

    float elevation = clamp(uv.y, 0.0, 1.0);
    vec3 sky;
    if (!night) {
        vec3 horizon = vec3(0.57, 0.73, 0.94);
        vec3 zenith = vec3(0.20, 0.40, 0.78);
        sky = mix(horizon, zenith, smoothstep(0.0, 1.0, elevation));
        vec2 sunCenter = vec2(0.5 + 0.32 * cos(dayPhase * 6.2831853),
                              0.50 + 0.24 * sin(dayPhase * 6.2831853));
        vec2 delta = uv - sunCenter;
        vec4 sun = atlasTexel(0, delta / 0.17 + vec2(0.5));
        if (max(abs(delta.x), abs(delta.y)) <= 0.085) sky = clamp(sky + sun.rgb * sun.a, 0.0, 1.0);
    } else {
        sky = mix(vec3(0.012, 0.018, 0.045), vec3(0.025, 0.045, 0.13), elevation);
        vec2 cell = floor(uv * vec2(384.0, 192.0));
        float star = step(0.996, hash21(cell));
        sky += vec3(star * 0.75);
        vec2 moonCenter = vec2(0.5 + 0.32 * cos(dayPhase * 6.2831853 + 3.14159265),
                               0.50 + 0.24 * sin(dayPhase * 6.2831853 + 3.14159265));
        vec2 delta = uv - moonCenter;
        vec4 moon = atlasTexel(1 + moonPhase, delta / 0.12 + vec2(0.5));
        if (max(abs(delta.x), abs(delta.y)) <= 0.06) sky = clamp(sky + moon.rgb * moon.a, 0.0, 1.0);
    }
    return sky;
}

void main() {
    ivec2 size = textureSize(SceneSampler, 0);
    ivec2 pixel = clamp(ivec2(gl_FragCoord.xy), ivec2(0), size - ivec2(1));
    vec4 scene = texelFetch(SceneSampler, pixel, 0);
    float recoveredBodyDepth = -1.0;
    int tag = redTag(scene);
    vec4 state0 = texelFetch(PhantomStateSampler, ivec2(0, 0), 0);
    vec4 state1 = texelFetch(PhantomStateSampler, ivec2(1, 0), 0);
    bool validRow = controlRowValid(state1);
    int sunHidden = controlValue(0, state0, state1);
    int moonHidden = controlValue(1, state0, state1);
    int minedKind = controlValue(2, state0, state1);
    int stage = clamp(controlValue(3, state0, state1), 0, 9);
    int timeHi = controlValue(4, state0, state1);
    int timeLo = controlValue(5, state0, state1);
    float dayPhase = float(timeHi * 256 + timeLo) / 65536.0;
    int moonData = controlValue(6, state0, state1);
    int moonPhase = moonData & 7;

    bool outline = validRow && outlineActive();
    bool maskedOutline = outline && (inOutlineRow(pixel, size) || proxyOutline(pixel, size));
    if (maskedOutline && bodyDepth(texelFetch(DepthSampler, pixel, 0).r)) {
        // The native selection line does not write depth. Recover the celestial
        // payload beneath it and let the normal body/crack branch render it.
        scene.rgb = vec3(1.0, 2.0, 3.0) / 255.0;
    } else if (maskedOutline) {
        float currentDepth = texelFetch(DepthSampler, pixel, 0).r;
        if (currentDepth == 0.0) fragColor = vec4(skyBackground(pixel, size, validRow, dayPhase), scene.a);
        else {
            // Only reconstruct the narrow edges of the private, collision-free
            // mining target. Never suppress outlines on real blocks.
            vec3 sum = vec3(0.0); float count = 0.0;
            vec2 bodyUvSum = vec2(0.0); float bodyCount = 0.0; uint bodyKind = 0u;
            for (int y = -4; y <= 4; y += 4) for (int x = -4; x <= 4; x += 4) {
                ivec2 p = clamp(pixel + ivec2(x, y), ivec2(0), size - 1);
                vec4 value = texelFetch(SceneSampler, p, 0);
                float candidateDepth = texelFetch(DepthSampler, p, 0).r;
                if (bodyDepth(candidateDepth)) {
                    uint packed = floatBitsToUint(candidateDepth);
                    bodyUvSum += vec2(float((packed >> 9) & 255u), float((packed >> 1) & 255u));
                    bodyKind = packed & 1u; bodyCount += 1.0;
                    continue;
                }
                if (proxyOutline(p, size) || privateMarker(value, p, size, validRow)) continue;
                sum += value.rgb; count += 1.0;
            }
            if (bodyCount > 0.0) {
                uvec2 uv = uvec2(round(bodyUvSum / bodyCount));
                recoveredBodyDepth = uintBitsToFloat(0x33d60000u | (uv.x << 9) | (uv.y << 1) | bodyKind);
                scene.rgb = vec3(1.0, 2.0, 3.0) / 255.0;
            } else {
                fragColor = vec4(count > 0.0 ? sum / count : scene.rgb, scene.a);
                return;
            }
        }
        if (currentDepth == 0.0) return;
    }

    if (tag == CONTROL_RED && validRow && inControlRow(pixel, size)
            && int(round(scene.g * 255.0)) < 7) {
        float depth = texelFetch(DepthSampler, pixel, 0).r;
        fragColor = vec4(nearbyWorldColor(pixel, depth, size, validRow), scene.a);
        return;
    }

    if ((tag == DAY_SKY_RED || tag == NIGHT_SKY_RED) && alphaByte(scene) == 253) {
        vec3 currentSky = skyBackground(pixel, size, validRow, dayPhase);
        fragColor = vec4(proceduralSkyCube(tag == NIGHT_SKY_RED, scene.gb, dayPhase, moonPhase, currentSky, (moonData & 8) == 0), 1.0);
        return;
    }

    float depth = recoveredBodyDepth >= 0.0 ? recoveredBodyDepth : texelFetch(DepthSampler, pixel, 0).r;
    bool bodyMarker = bodyDepth(depth)
            && all(lessThan(abs(scene.rgb - vec3(1.0, 2.0, 3.0) / 255.0), vec3(0.5 / 255.0)));
    if (bodyMarker) {
        if (!validRow) {
            fragColor = scene;
            return;
        }
        uint packedBody = floatBitsToUint(depth);
        bool sun = (packedBody & 1u) == 0u;
        bool hidden = sun ? sunHidden != 0 : moonHidden != 0;
        int expectedKind = sun ? 1 : 2;
        if (!hidden && minedKind != expectedKind) {
            fragColor = scene;
            return;
        }
        vec2 uv = vec2(float((packedBody >> 9) & 255u), float((packedBody >> 1) & 255u)) / 255.0;
        vec3 background = skyBackground(pixel, size, validRow, dayPhase);
        if (hidden) {
            fragColor = vec4(background, scene.a);
            return;
        }
        int bodyRow = sun ? 0 : 1 + moonPhase;
        vec4 body = atlasTexel(bodyRow, uv);
        vec3 celestialColor = clamp(background + body.rgb * body.a, 0.0, 1.0);
        if (minedKind == expectedKind && all(greaterThanEqual(uv,vec2(0.375))) && all(lessThan(uv,vec2(0.625)))) {
            vec4 crack = atlasTexel(9 + stage, (uv-vec2(0.375))*4.0);
            if (crack.a >= 0.1) {
                float bodyOpacity = max(body.r, max(body.g, body.b)) * body.a;
                if (sun) {
                    celestialColor = mix(celestialColor, clamp(2.0 * crack.rgb * celestialColor, 0.0, 1.0), bodyOpacity);
                } else {
                    // Retain the native crack pattern, with dark veins and pale
                    // edges that stay readable over the Moon's gray craters.
                    vec3 crackColor = crack.r < 0.4 ? vec3(0.005) : vec3(0.96);
                    float coverage = smoothstep(0.015, 0.12, bodyOpacity);
                    celestialColor = mix(celestialColor, crackColor, 0.92 * coverage);
                }
            }
        }
        fragColor = vec4(celestialColor, scene.a);
        return;
    }

    // All non-marker source pixels, including laser-alpha tags, pass through
    // bit-for-bit so the existing bloom selection keeps its exact inputs.
    fragColor = scene;
}
