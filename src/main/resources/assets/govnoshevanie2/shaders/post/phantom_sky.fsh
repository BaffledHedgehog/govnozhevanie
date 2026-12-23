#version 330
#extension GL_ARB_separate_shader_objects : require
#include <govnoshevanie2:phantom_data.glsl>
#include <govnoshevanie2:sky_compat.glsl>
#ifdef GV2_SKY_COMPAT
uniform sampler2D SkyOpaqueSampler;
#endif
#ifdef GV2_SKY_NATIVE_CLOUDS
layout(std140) uniform SkyCloudSettings {
    vec4 SkyCloudCamera;
    vec4 SkyCloudParameters;
    vec4 SkyCloudColor;
    vec4 SkyCloudClock;
    vec4 SkyCloudFog;
};
#endif

uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;
uniform sampler2D CelestialAtlasSampler;
uniform sampler2D PhantomStateSampler;
uniform sampler2D StarsSampler;
uniform sampler2D EndSkySampler;
uniform sampler2D CloudsSampler;
layout(location = 0) out vec4 fragColor;

const int CONTROL_RED = 231;
const int DAY_SKY_RED = 229;
const int NIGHT_SKY_RED = 230;
const int END_SKY_RED = 228;
const int CURRENT_SKY_RED = 227;
const float MAX_NATIVE_CLOUD_RANGE = 2048.0; // CloudRenderer's maximum 128-chunk range.
bool bodyDepth(float depth) { return (floatBitsToUint(depth) & 0xfffe0000u) == 0x33d60000u; }
vec4 atlasTexel(int row, vec2 uv);
vec3 nativeSkyCube(bool night, ivec2 pixel, ivec2 size, float phase, bool celestialBodies);
vec3 nativeEndSkyCube(ivec2 pixel, ivec2 size);

float bodyContribution(float depth) {
    uint payload = floatBitsToUint(depth);
    vec2 uv = vec2(float((payload >> 9) & 255u),float((payload >> 1) & 255u))/255.0;
    int moonPhase = int(round(texelFetch(PhantomStateSampler,ivec2(1,0),0).b*255.0)) & 7;
    vec4 body = atlasTexel((payload & 1u)==0u ? 0 : 1+moonPhase,uv);
    return max(body.r,max(body.g,body.b))*body.a;
}

int redTag(vec4 color) { return int(round(color.r * 255.0)); }
int alphaByte(vec4 color) { return int(round(color.a * 255.0)); }
bool skyMarker(vec4 color) {
    int tag = redTag(color);
    return tag >= CURRENT_SKY_RED && tag <= NIGHT_SKY_RED && alphaByte(color) == 253
            && all(equal(ivec2(round(color.gb * 255.0)), ivec2(0)));
}

int controlValue(int slot, vec4 state0, vec4 state1) {
    if (state1.a <= 0.5) return 0;
    if (slot < 4) return int(round(state0[clamp(slot, 0, 3)] * 255.0));
    if (slot < 7) return int(round(state1[clamp(slot - 4, 0, 2)] * 255.0));
    return 0;
}

bool controlRowValid(vec4 state1) {
    return state1.a > 0.5;
}

bool environmentReady() { return texelFetch(PhantomStateSampler, ivec2(30, 0), 0).a > 0.5; }
bool inEnvironmentRows(ivec2 pixel, ivec2 size) {
    return phantomPacketRange(pixel, size, GV2_PHANTOM_CAMERA, 9 + 83);
}
bool isControlMarker(int tag) { return tag == CONTROL_RED || tag == 240 || tag == 244; }
bool isCameraEnvironmentMarker(int tag) {
    return tag == 236 || tag == 237 || tag == 238 || tag == 241 || tag == 242 || tag == 243
            || tag == 245 || tag == 246 || tag == 247;
}

bool outlineActive() { return texelFetch(PhantomStateSampler, ivec2(2, 0), 0).a > 0.5; }
bool inOutlineRow(ivec2 pixel, ivec2 size) {
    return phantomPacketRange(pixel, size, GV2_PHANTOM_OUTLINE, 9);
}
bool inOutlineDepthRow(ivec2 pixel, ivec2 size) {
    return phantomPacketRange(pixel, size, GV2_PHANTOM_OUTLINE_DEPTH, 8);
}
vec2 proxyCorner(int index, ivec2 size) {
    uvec3 data = uvec3(round(texelFetch(PhantomStateSampler, ivec2(index + 2, 0), 0).rgb * 255.0));
    return vec2((data.r << 4) | (data.g >> 4), ((data.g & 15u) << 8) | data.b) / 4095.0 * vec2(size);
}
// Reuse the decoded projection throughout this fragment's neighbor checks.
vec2 outlineCorners[8];
bool proxyOutline(ivec2 pixel, ivec2 size) {
    vec2 p = vec2(pixel) + 0.5;
    for (int a = 0; a < 8; ++a) {
        vec2 start = outlineCorners[a];
        for (int axis = 0; axis < 3; ++axis) {
            int b = a ^ (1 << axis);
            if (b < a) continue;
            vec2 delta = outlineCorners[b] - start;
            float t = clamp(dot(p - start, delta) / max(dot(delta, delta), 0.001), 0.0, 1.0);
            if (length(p - start - t * delta) < 2.5) return true;
        }
    }
    return false;
}

bool inControlRow(ivec2 pixel, ivec2 size) {
    return phantomPacketRange(pixel, size, GV2_PHANTOM_CONTROL, 7);
}

bool privateMarker(vec4 color, ivec2 pixel, ivec2 size, bool validRow) {
    int tag = redTag(color);
    if (isControlMarker(tag) && inControlRow(pixel, size)
            && int(round(color.g * 255.0)) < 7) return true;
    if (isCameraEnvironmentMarker(tag) && inEnvironmentRows(pixel, size)) return true;
    if (validRow && outlineActive() && (inOutlineRow(pixel, size) || inOutlineDepthRow(pixel,size))) return true;
    if (environmentReady() && inEnvironmentRows(pixel, size)) return true;
    float depth = texelFetch(DepthSampler,pixel,0).r;
    #ifdef GV2_SKY_COMPAT
    vec4 opaqueSky = texelFetch(SkyOpaqueSampler,pixel,0);
    int opaqueTag = redTag(opaqueSky);
    if (color.a < 253.5/255.0 && skyMarker(opaqueSky)) return true;
    #endif
    // The transparent glyph's blank border retains valid native sky samples,
    // even when zoom makes the glyph cover the entire screen row.
    if (bodyDepth(depth) && bodyContribution(depth) > 2.0/255.0) return true;
    return skyMarker(color);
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
        float sampleDepth = texelFetch(DepthSampler,p,0).r;
        if (sampleDepth > 0.0 && !bodyDepth(sampleDepth)) continue;
        vec4 sampleColor = texelFetch(SceneSampler, p, 0);
        if (privateMarker(sampleColor, p, size, validRow)) continue;
        float luma = dot(sampleColor.rgb, vec3(0.2126, 0.7152, 0.0722));
        if (luma > 0.82) continue;
        vec3 cleanColor = sampleColor.rgb;
        for (int side = -1; side <= 1; side += 2) {
            ivec2 neighbor = clamp(p + ivec2(side, 0), ivec2(0), size - ivec2(1));
            vec4 value = texelFetch(SceneSampler, neighbor, 0);
            float neighborDepth = texelFetch(DepthSampler,neighbor,0).r;
            if ((neighborDepth == 0.0 || bodyDepth(neighborDepth)) && !privateMarker(value, neighbor, size, validRow))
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
    if (leftNear.w >= 0.0 && rightNear.w >= 0.0) {
        // Convex interpolation cannot overshoot into black during zoom or
        // while the body crosses a sunrise/cloud boundary.
        float t = clamp((float(pixel.x)-leftNear.w)/max(rightNear.w-leftNear.w,1.0),0.0,1.0);
        return mix(leftNear.rgb,rightNear.rgb,t);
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
    // At strong zoom the body can cover every row sample. Use the actual
    // native environment and camera ray, rather than a generic night gradient.
    return environmentReady() ? nativeSkyCube(dayPhase>=0.5,pixel,size,dayPhase,false)
            : fallbackSky(dayPhase,float(pixel.y)/float(size.y));
}

vec3 localOutlineScene(ivec2 pixel, ivec2 size, bool validRow, float dayPhase, out float minimumLuma) {
    // The target outline covers only a narrow line. Recover it from nearby
    // unmasked scene pixels, retaining native weather and celestial glow rather
    // than painting a distant-row sky estimate across the proxy's box edges.
    const ivec2 directions[8] = ivec2[8](ivec2(-1,0),ivec2(1,0),ivec2(0,-1),ivec2(0,1),
            ivec2(-1,-1),ivec2(1,-1),ivec2(-1,1),ivec2(1,1));
    float sourceDepth = texelFetch(DepthSampler,pixel,0).r;
    bool sky = sourceDepth == 0.0 || bodyDepth(sourceDepth);
    minimumLuma = 1.0;
    for (int radius = 3; radius <= 9; radius += 2) {
        vec3 sum = vec3(0); float weight = 0.0;
        for (int index = 0; index < 8; ++index) {
            ivec2 p = clamp(pixel + directions[index] * radius, ivec2(0), size - 1);
            if (proxyOutline(p,size) || inControlRow(p,size) || inOutlineRow(p,size) || inOutlineDepthRow(p,size)
                    || inEnvironmentRows(p,size)) continue;
            float depth = texelFetch(DepthSampler,p,0).r;
            // The native non-OIT outline pipeline writes the near proxy's
            // depth. Its unobscured background is farther away (smaller
            // reversed depth), rather than at the line's own depth. Still
            // reject nearer occluders and require a real dark stripe below.
            if (sky ? depth != 0.0 && !bodyDepth(depth)
                    : depth > sourceDepth + max(0.00001,sourceDepth*0.2)) continue;
            float w = index < 4 ? 1.0 : 0.70710678;
            vec3 neighbor = texelFetch(SceneSampler,p,0).rgb;
            minimumLuma = min(minimumLuma,dot(neighbor,vec3(0.2126,0.7152,0.0722)));
            sum += neighbor * w; weight += w;
        }
        if (weight > 0.0) return sum / weight;
    }
    vec3 fallback = sky ? skyBackground(pixel,size,validRow,dayPhase) : texelFetch(SceneSampler,pixel,0).rgb;
    minimumLuma = dot(fallback,vec3(0.2126,0.7152,0.0722));
    return fallback;
}

vec3 localOutlineScene(ivec2 pixel, ivec2 size, bool validRow, float dayPhase) {
    float minimumLuma;
    return localOutlineScene(pixel,size,validRow,dayPhase,minimumLuma);
}

bool nativeOutlinePixel(ivec2 pixel, ivec2 size, vec3 original, vec3 restored, float minimumLuma) {
    float expected = dot(restored,vec3(0.2126,0.7152,0.0722));
    float actual = dot(original,vec3(0.2126,0.7152,0.0722));
    float ratio = actual / max(expected,0.0001);
    // A stale proxy projection alone is never permission to paint the scene.
    // Require the native translucent black line's actual darkening as well.
    if (ratio >= 0.9) return false;
    // A close match to this frame's projected proxy edge proves that the
    // native depth-writing outline produced this pixel. Keep actual darkening;
    // unmatched depths retain the stricter color and stripe-neighbor checks.
    vec2 p = vec2(pixel) + 0.5;
    float bestDistance = 1.0e20;
    float expectedDepth = 0.0;
    bool bestValid = false;
    for (int a = 0; a < 8; ++a) for (int axis = 0; axis < 3; ++axis) {
        int b = a ^ (1 << axis);
        if (b < a) continue;
        vec2 delta = outlineCorners[b] - outlineCorners[a];
        float t = clamp(dot(p-outlineCorners[a],delta)/max(dot(delta,delta),0.001),0.0,1.0);
        vec2 nearest = outlineCorners[a] + t*delta;
        float distanceSquared = dot(p-nearest,p-nearest);
        if (distanceSquared < bestDistance) {
            vec4 da = texelFetch(PhantomStateSampler,ivec2(31+a,0),0);
            vec4 db = texelFetch(PhantomStateSampler,ivec2(31+b,0),0);
            uint qa = (uint(round(da.r*255.0))<<16 | uint(round(da.g*255.0))<<8 | uint(round(da.b*255.0))) >> 3;
            uint qb = (uint(round(db.r*255.0))<<16 | uint(round(db.g*255.0))<<8 | uint(round(db.b*255.0))) >> 3;
            bestDistance = distanceSquared;
            expectedDepth = mix(float(qa),float(qb),t)/2097151.0;
            bestValid = da.a > 0.5 && db.a > 0.5;
        }
    }
    if (bestValid && expectedDepth > 0.0005 && bestDistance <= 6.25
            && abs(texelFetch(DepthSampler,pixel,0).r-expectedDepth) <= 0.00025) return true;
    if (minimumLuma-actual <= 0.004
            || any(greaterThanEqual(abs(original-restored*ratio),vec3(0.035)))) return false;
    // The Moon's smooth glow is also darker than some distant samples. A real
    // selection line is a narrow dark stripe with brighter pixels on both sides.
    const ivec2 axes[4] = ivec2[4](ivec2(1,0),ivec2(0,1),ivec2(1,1),ivec2(1,-1));
    for (int radius = 1; radius <= 2; ++radius) for (int axis = 0; axis < 4; ++axis) {
        bool stripe = true;
        ivec2 tangent = ivec2(-axes[axis].y,axes[axis].x);
        for (int along = -1; along <= 1; ++along) {
            ivec2 center = clamp(pixel+tangent*along,ivec2(0),size-1);
            vec3 c = texelFetch(SceneSampler,center,0).rgb;
            vec3 a = texelFetch(SceneSampler,clamp(center+axes[axis]*radius,ivec2(0),size-1),0).rgb;
            vec3 b = texelFetch(SceneSampler,clamp(center-axes[axis]*radius,ivec2(0),size-1),0).rgb;
            float side = min(dot(a,vec3(0.2126,0.7152,0.0722)),dot(b,vec3(0.2126,0.7152,0.0722)));
            if (side-dot(c,vec3(0.2126,0.7152,0.0722)) <= 0.004) { stripe=false; break; }
        }
        // Isolated star edges and quantized Moon-glow steps are not lines.
        if (stripe) return true;
    }
    return false;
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
    // A rain particle can leave this one data pixel at a different depth from
    // every nearby world sample. Prefer a clean adjacent color to leaking its
    // private RGB payload back onto the screen.
    for (int radius = 1; radius <= 8; ++radius) {
        ivec2 p = clamp(pixel + ivec2(0, radius), ivec2(0), size - ivec2(1));
        vec4 color = texelFetch(SceneSampler, p, 0);
        if (!privateMarker(color, p, size, validRow)) return color.rgb;
    }
    return vec3(0.0);
}

// The sky is evaluated from the camera's world ray. It never samples terrain
// behind a sky block, and never resets its coordinates at cube-face boundaries.
int skyByte(int index) {
    vec4 fields = texelFetch(PhantomStateSampler, ivec2(18 + index / 4, 0), 0);
    return int(round(fields[index % 4] * 255.0));
}
vec3 skyColor(int index) { return vec3(skyByte(index), skyByte(index+1), skyByte(index+2)) / 255.0; }
float skyAngle(int index) { return float(skyByte(index)*256 + skyByte(index+1)) * (6.28318530718 / 65536.0); }
int cloudByte(int index) {
    vec4 fields = texelFetch(PhantomStateSampler, ivec2(index / 4, 1), 0);
    return int(round(fields[index % 4] * 255.0));
}
int cloudSignedWord(int index) {
    uint value = uint(cloudByte(index)) << 24 | uint(cloudByte(index+1)) << 16
            | uint(cloudByte(index+2)) << 8 | uint(cloudByte(index+3));
    return value >= 0x80000000u ? -1 - int((~value) & 0x7fffffffu) : int(value);
}
int cloudCell(int fixedPosition) {
    return fixedPosition >= 0 ? fixedPosition / 192 : -((-fixedPosition + 191) / 192);
}
int cloudModulo(int value, int modulus) { return ((value % modulus) + modulus) % modulus; }
int cloudTimePhase(int textureWidth) {
    int period = textureWidth * 400, phase = 0;
    for (int i = 0; i < 6; ++i) phase = (phase * 256 + cloudByte(28 + i)) % period;
    return phase;
}
float nativeCloudTime(int textureWidth) {
    #ifdef GV2_SKY_NATIVE_CLOUDS
    int period = textureWidth * 400, value = 0;
    // Byte steps keep the intermediate integer below 2^31 even after years
    // of world time. The fractional tick is applied only after wrapping.
    for (int i = 2; i >= 0; --i) {
        int word = int(SkyCloudClock[i]);
        value = (value * 256 + (word >> 8)) % period;
        value = (value * 256 + (word & 255)) % period;
    }
    return float(value) + SkyCloudClock.w;
    #else
    return float(cloudTimePhase(textureWidth));
    #endif
}
float nativeClouds(vec3 ray, int skyBase, float nativeForeground, out vec3 surfaceColor) {
    surfaceColor = vec3(0.0);
    int colorOffset = skyBase == 0 ? 0 : 8;
    vec3 color = vec3(cloudByte(colorOffset), cloudByte(colorOffset+1), cloudByte(colorOffset+2)) / 255.0;
    float opacity = float(cloudByte(colorOffset+3)) / 255.0;
    int heightOffset = skyBase == 0 ? 4 : 12;
    int heightRaw = cloudByte(heightOffset) * 256 + cloudByte(heightOffset+1);
    if (heightRaw >= 32768) heightRaw -= 65536;
    float cloudHeight = float(heightRaw) / 16.0;
    int fogOffset = skyBase == 0 ? 6 : 14;
    float cloudFogEnd = float(cloudByte(fogOffset) * 256 + cloudByte(fogOffset+1));
    float cloudRange = MAX_NATIVE_CLOUD_RANGE;
    float thickness = 4.0;
    vec3 camera = vec3(cloudSignedWord(16), cloudSignedWord(20), cloudSignedWord(24)) / 16.0;
    #ifdef GV2_SKY_NATIVE_CLOUDS
    if (SkyCloudParameters.z < 0.5) return 0.0;
    cloudRange = SkyCloudParameters.y;
    cloudFogEnd = min(cloudFogEnd, cloudRange);
    thickness = SkyCloudParameters.z < 1.5 ? 0.0 : 4.0;
    camera = SkyCloudCamera.xyz;
    bool localEnvironment = (int(round(texelFetch(PhantomStateSampler,ivec2(1,0),0).b*255.0)) & 8) == 0;
    if (skyBase == 0 && localEnvironment) {
        color = SkyCloudColor.rgb;
        opacity = SkyCloudColor.a;
        cloudHeight = SkyCloudCamera.w;
        cloudFogEnd = SkyCloudFog.x;
    }
    // A client height override (e.g. Sodium Extra) also applies when rendering
    // the opposite time of day. Preserve genuine alternate environment heights
    // when no override is active, and remove packet quantization for equal heights.
    float extractedHeight = SkyCloudCamera.w - SkyCloudFog.y;
    if (localEnvironment && (abs(SkyCloudFog.y) > 0.125 || abs(cloudHeight-extractedHeight) <= 0.125))
        cloudHeight = SkyCloudCamera.w;
    if (SkyCloudColor.a <= 0.0 || abs(SkyCloudCamera.w-cloudHeight) > 0.125)
        nativeForeground = 0.0;
    #endif
    ivec2 cloudSize = textureSize(CloudsSampler, 0);
    if (opacity <= 0.0 || cloudFogEnd <= 0.0 || cloudSize.x <= 0 || cloudSize.y <= 0) return 0.0;

    float cameraY = camera.y;
    float slabTop = cloudHeight + thickness;
    float rayStart, rayEnd;
    if (abs(ray.y) < 0.000001) {
        if (cameraY < cloudHeight || cameraY > slabTop) return 0.0;
        rayStart = 0.0;
        rayEnd = min(cloudRange, cloudFogEnd);
    } else {
        float low = (cloudHeight - cameraY) / ray.y;
        float high = (slabTop - cameraY) / ray.y;
        rayStart = max(min(low, high), 0.0);
        rayEnd = min(max(low, high), min(cloudRange, cloudFogEnd));
        if (rayEnd < rayStart) return 0.0;
    }

    int cellX = int(floor(camera.x / 12.0)), cellZ = int(floor(camera.z / 12.0));
    float localX = camera.x - float(cellX) * 12.0 + ray.x * rayStart
            + nativeCloudTime(cloudSize.x) * 0.030000001;
    float localZ = camera.z - float(cellZ) * 12.0 + 3.9600000381469727 + ray.z * rayStart;
    int jumpX = int(floor(localX / 12.0)), jumpZ = int(floor(localZ / 12.0));
    cellX += jumpX; cellZ += jumpZ;
    localX -= float(jumpX) * 12.0; localZ -= float(jumpZ) * 12.0;
    int stepX = ray.x > 0.0 ? 1 : -1;
    int stepZ = ray.z > 0.0 ? 1 : -1;
    float deltaX = abs(ray.x) < 0.000001 ? 1.0e30 : 12.0 / abs(ray.x);
    float deltaZ = abs(ray.z) < 0.000001 ? 1.0e30 : 12.0 / abs(ray.z);
    float nextX = abs(ray.x) < 0.000001 ? 1.0e30
            : rayStart + (ray.x > 0.0 ? (12.0-localX)/ray.x : -localX/ray.x);
    float nextZ = abs(ray.z) < 0.000001 ? 1.0e30
            : rayStart + (ray.z > 0.0 ? (12.0-localZ)/ray.z : -localZ/ray.z);
    float distance = rayStart;
    float faceShade = thickness == 0.0 ? 1.0 : cameraY < cloudHeight ? 0.7 : cameraY > slabTop ? 1.0 : ray.y < 0.0 ? 0.7 : 1.0;
    for (int step = 0; step < 244; ++step) {
        if (distance > rayEnd) break;
        ivec2 texel = ivec2(cloudModulo(cellX, cloudSize.x), cloudModulo(cellZ, cloudSize.y));
        if (texelFetch(CloudsSampler, texel, 0).a >= 10.0 / 255.0) {
            // Native clouds in front of this sky surface have already been
            // composited. Only reconstruct clouds hidden behind its depth.
            if (distance <= nativeForeground + 0.125 && nativeForeground > 0.0) return 0.0;
            float fog = 1.0 - clamp(distance / cloudFogEnd, 0.0, 1.0);
            surfaceColor = color * faceShade;
            return opacity * fog;
        }
        if (nextX < nextZ) {
            distance = nextX; nextX += deltaX;
            cellX += stepX; faceShade = 0.9;
        } else if (nextZ < nextX) {
            distance = nextZ; nextZ += deltaZ;
            cellZ += stepZ; faceShade = 0.8;
        } else {
            distance = nextX; nextX += deltaX; nextZ += deltaZ;
            cellX += stepX; cellZ += stepZ; faceShade = 0.8;
        }
    }
    return 0.0;
}
vec3 cameraCorner(int corner) {
    uvec3 a = uvec3(round(texelFetch(PhantomStateSampler, ivec2(10 + corner*2, 0), 0).rgb * 255.0));
    uvec3 b = uvec3(round(texelFetch(PhantomStateSampler, ivec2(11 + corner*2, 0), 0).rgb * 255.0));
    return vec3((a.r<<8)|a.g, (a.b<<8)|b.r, (b.g<<8)|b.b) / 65535.0 * 2.0 - 1.0;
}
vec3 cameraRay(vec2 uv) { return normalize(mix(mix(cameraCorner(0),cameraCorner(1),uv.x),mix(cameraCorner(2),cameraCorner(3),uv.x),uv.y)); }
vec3 weatherSky(vec3 color) {
    float rain = 1.0-float(skyByte(40))/255.0, thunder = float(skyByte(42))/255.0;
    return color * vec3(1.0-rain*0.5, 1.0-rain*0.5, 1.0-rain*0.4) * (1.0-thunder*0.5);
}
vec3 rotateX(vec3 p,float a) { return vec3(p.x,cos(a)*p.y-sin(a)*p.z,sin(a)*p.y+cos(a)*p.z); }
vec3 sunriseVertex(int i, float angle, float opacity) {
    float a = float(i) * (6.28318530718/16.0);
    vec3 p = vec3(sin(a)*120.0,cos(a)*120.0,-cos(a)*40.0*opacity);
    float z = sin(angle)<0.0 ? 4.71238898038 : 1.57079632679;
    p = vec3(cos(z)*p.x-sin(z)*p.y,sin(z)*p.x+cos(z)*p.y,p.z);
    return rotateX(p,1.57079632679);
}
float sunriseCoverage(vec3 ray,float angle,float opacity) {
    float z = sin(angle)<0.0 ? 4.71238898038 : 1.57079632679;
    vec3 center = rotateX(vec3(-sin(z)*100.0,cos(z)*100.0,0),1.57079632679);
    for(int i=0;i<16;++i) {
        vec3 a=sunriseVertex(i,angle,opacity)-center,b=sunriseVertex(i+1,angle,opacity)-center;
        vec3 h=cross(ray,b); float determinant=dot(a,h);
        if(abs(determinant)<0.00001) continue;
        float inv=1.0/determinant; vec3 v=-center;
        float u=dot(v,h)*inv; vec3 q=cross(v,a);
        float w=dot(ray,q)*inv,t=dot(b,q)*inv;
        if(t>0.0 && u>=0.0 && w>=0.0 && u+w<=1.0) return 1.0-u-w;
    }
    return 0.0;
}
vec3 nativeSkyCube(bool night, ivec2 pixel, ivec2 size, float phase, bool celestialBodies, float nativeForeground) {
    if (!environmentReady()) return fallbackSky(night?0.75:0.25,float(pixel.y)/float(size.y));
    int base = (night == (phase>=0.5)) ? 0 : 20;
    vec3 ray = cameraRay((vec2(pixel)+0.5)/vec2(size));
    vec3 sky = skyColor(base), fog = skyColor(base+3);
    int atmosphere = skyByte(44);
    if ((atmosphere & 128) != 0) {
        int skybox = atmosphere & 3;
        if (skybox == 2 || skybox == 3) {
            vec3 localSky = skybox == 2 ? nativeEndSkyCube(pixel,size) : fog;
            vec3 localCloudColor;
            float localCloudOpacity = nativeClouds(ray,base,nativeForeground,localCloudColor);
            return clamp(mix(localSky,localCloudColor,localCloudOpacity),0.0,1.0);
        }
    }
    vec3 sunrise = skyColor(base+6); float sunriseAlpha=float(skyByte(base+9))/255.0;
    float sunAngle=skyAngle(base+10),moonAngle=skyAngle(base+12),starAngle=skyAngle(base+14);
    float chunks=float(skyByte(41));
    float fogEnd=min(chunks*16.0,float(skyByte(base+17)*256+skyByte(base+18)));
    if(chunks>=4.0) {
        float facing=max(cameraRay(vec2(0.5)).x*(sin(sunAngle)>0.0?-1.0:1.0),0.0);
        fog=mix(fog,sunrise,facing*sunriseAlpha);
    }
    float fogSkyMix=1.0-pow(mix(0.25,1.0,clamp(fogEnd/512.0,0.0,1.0)),0.25);
    fog=mix(fog,weatherSky(sky),fogSkyMix);
    // Native sky fan: center y=16, eight vertices at radius 512. Interpolate
    // its spherical fog distance continuously down to the horizon.
    float skyFog=1.0;
    if(ray.y>0.0) {
        vec2 hit=ray.xz*(16.0/ray.y);
        float a=atan(hit.y,hit.x);
        float edge=512.0*cos(0.3926990817)/cos(mod(a,0.7853981634)-0.3926990817);
        float ring=clamp(length(hit)/edge,0.0,1.0);
        skyFog=clamp(mix(16.0,sqrt(512.0*512.0+256.0),ring)/max(fogEnd,1.0),0.0,1.0);
    }
    vec3 result=mix(sky,fog,skyFog);
    if(sunriseAlpha>0.001) result=mix(result,sunrise,sunriseAlpha*sunriseCoverage(ray,sunAngle,sunriseAlpha));
    float rainBrightness=float(skyByte(40))/255.0;
    // Inverse of native Ry(-90)*Rx(starAngle), with the original 1500-candidate
    // star geometry baked into an angular lookup, rather than random face UVs.
    vec3 starRay=rotateX(vec3(ray.z,ray.y,-ray.x),-starAngle);
    vec2 starUv=vec2(atan(starRay.z,starRay.x)/6.28318530718+0.5,acos(clamp(starRay.y,-1.0,1.0))/3.14159265359);
    float stars=texture(StarsSampler,starUv).a;
    float brightness=float(skyByte(base+16))/255.0*rainBrightness;
    result+=vec3(stars*brightness*brightness);
    ivec2 hiddenBodies = celestialBodies && texelFetch(PhantomStateSampler,ivec2(1,0),0).a > 0.5
            ? ivec2(round(texelFetch(PhantomStateSampler,ivec2(0,0),0).rg*255.0)) : ivec2(0);
    for(int body=0;celestialBodies && body<2;++body) {
        if (hiddenBodies[body] != 0) continue;
        // The native daily orbit is eased: shifting its clock by half a day
        // does not preserve the opposite body's screen position away from noon.
        // Forced day/night swaps bodies at the current counterpart's direction;
        // atmosphere, stars, weather and clouds retain their shifted-clock data.
        float angle=base==20?skyAngle(body==0?12:10):(body==0?sunAngle:moonAngle);
        vec3 direction=vec3(-sin(angle),cos(angle),0),vertical=vec3(cos(angle),sin(angle),0);
        float facing=dot(ray,direction),radius=body==0?0.30:0.20;
        if(facing<=0.0) continue;
        vec2 uv=vec2(0.5+ray.z/(facing*radius*2.0),0.5-dot(ray,vertical)/(facing*radius*2.0));
        if(any(lessThan(uv,vec2(0)))||any(greaterThanEqual(uv,vec2(1)))) continue;
        if(body==1) uv=vec2(1)-uv;
        vec4 sprite=atlasTexel(body==0?0:1+skyByte(base+19),uv);
        result+=sprite.rgb*sprite.a*rainBrightness;
    }
    vec3 cloudColor;
    float cloudOpacity = nativeClouds(ray, base, nativeForeground, cloudColor);
    result = mix(result, cloudColor, cloudOpacity);
    return clamp(result,0.0,1.0);
}

vec3 nativeSkyCube(bool night, ivec2 pixel, ivec2 size, float phase) {
    return nativeSkyCube(night,pixel,size,phase,true,0.0);
}
vec3 nativeSkyCube(bool night, ivec2 pixel, ivec2 size, float phase, bool celestialBodies) {
    return nativeSkyCube(night,pixel,size,phase,celestialBodies,0.0);
}

float nativeForegroundDistance(ivec2 pixel, ivec2 size) {
    #ifdef GV2_SKY_NATIVE_CLOUDS
    float depth = texelFetch(DepthSampler,pixel,0).r;
    if (depth <= 0.0 || bodyDepth(depth)) return 0.0;
    #ifndef RENDERPEARL_DEPTH_IS_ZERO_TO_ONE
    depth = depth * 2.0 - 1.0;
    #endif
    vec3 ray = cameraRay((vec2(pixel)+0.5)/vec2(size));
    vec3 forward = normalize(cameraCorner(0)+cameraCorner(1)+cameraCorner(2)+cameraCorner(3));
    float viewDistance = SkyCloudParameters.w / (depth + SkyCloudParameters.x);
    return max(0.0,viewDistance / max(0.0001,dot(ray,forward)));
    #else
    return 0.0;
    #endif
}

// Match SkyRenderer.buildEndSky: six rotated y=-100 quads, UV 0..16,
// and the native 0xFF282828 vertex tint. Coordinates belong to the camera
// world ray, so turning around a cube cannot reveal a texture-face seam.
vec3 nativeEndSkyCube(ivec2 pixel, ivec2 size) {
    vec3 ray = environmentReady() ? cameraRay((vec2(pixel)+0.5)/vec2(size)) : vec3(0,-1,0);
    vec3 major = abs(ray), local;
    if (major.y >= major.x && major.y >= major.z)
        local = ray.y < 0.0 ? ray : vec3(ray.x,-ray.y,-ray.z);
    else if (major.z >= major.x)
        local = ray.z < 0.0 ? vec3(ray.x,ray.z,-ray.y) : vec3(ray.x,-ray.z,ray.y);
    else
        local = ray.x > 0.0 ? vec3(ray.y,-ray.x,ray.z) : vec3(-ray.y,ray.x,ray.z);
    vec2 uv = (local.xz / -local.y + 1.0) * 8.0;
    return texture(EndSkySampler,fract(uv)).rgb * (40.0/255.0);
}

void main() {
    ivec2 size = textureSize(SceneSampler, 0);
    ivec2 pixel = clamp(ivec2(gl_FragCoord.xy), ivec2(0), size - ivec2(1));
    vec4 scene = texelFetch(SceneSampler, pixel, 0);
    float recoveredBodyDepth = -1.0;
    bool reconstructBodyScene = false;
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
    if (outline) for (int corner = 0; corner < 8; ++corner)
        outlineCorners[corner] = proxyCorner(corner,size);
    bool dataPixel = inControlRow(pixel,size) || inOutlineRow(pixel,size) || inOutlineDepthRow(pixel,size) || inEnvironmentRows(pixel,size);
    bool projectedOutline = outline && !dataPixel && proxyOutline(pixel,size);
    float outlineMinimumLuma = 0.0;
    vec3 outlineScene = projectedOutline ? localOutlineScene(pixel,size,validRow,dayPhase,outlineMinimumLuma) : scene.rgb;
    bool maskedOutline = outline && (inOutlineRow(pixel,size) || inOutlineDepthRow(pixel,size)
            || projectedOutline && nativeOutlinePixel(pixel,size,scene.rgb,outlineScene,outlineMinimumLuma));
    if (maskedOutline && bodyDepth(texelFetch(DepthSampler, pixel, 0).r)) {
        // In the no-depth-write path, recover the celestial
        // payload beneath it and let the normal body/crack branch render it.
        reconstructBodyScene = true;
    } else if (maskedOutline) {
        float currentDepth = texelFetch(DepthSampler, pixel, 0).r;
        if (currentDepth == 0.0) fragColor = vec4(localOutlineScene(pixel, size, validRow, dayPhase), scene.a);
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
                    uint packedPayload = floatBitsToUint(candidateDepth);
                    bodyUvSum += vec2(float((packedPayload >> 9) & 255u), float((packedPayload >> 1) & 255u));
                    bodyKind = packedPayload & 1u; bodyCount += 1.0;
                    continue;
                }
                if (proxyOutline(p, size) || privateMarker(value, p, size, validRow)) continue;
                sum += value.rgb; count += 1.0;
            }
            if (bodyCount > 0.0) {
                uvec2 uv = uvec2(round(bodyUvSum / bodyCount));
                recoveredBodyDepth = uintBitsToFloat(0x33d60000u | (uv.x << 9) | (uv.y << 1) | bodyKind);
                reconstructBodyScene = true;
            } else {
                fragColor = vec4(count > 0.0 ? sum / count : scene.rgb, scene.a);
                return;
            }
        }
        if (currentDepth == 0.0) return;
    }

    if (environmentReady() && inEnvironmentRows(pixel,size)
            || isCameraEnvironmentMarker(tag) && inEnvironmentRows(pixel,size)) {
        fragColor=vec4(nearbyWorldColor(pixel,texelFetch(DepthSampler,pixel,0).r,size,validRow),scene.a);
        return;
    }
    if (isControlMarker(tag) && inControlRow(pixel, size)
            && int(round(scene.g * 255.0)) < 7) {
        float depth = texelFetch(DepthSampler, pixel, 0).r;
        fragColor = vec4(nearbyWorldColor(pixel, depth, size, validRow), scene.a);
        return;
    }

    #ifdef GV2_SKY_COMPAT
    vec4 opaqueSky = texelFetch(SkyOpaqueSampler,pixel,0);
    int opaqueTag = redTag(opaqueSky);
    if (scene.a < 253.5/255.0 && skyMarker(opaqueSky)) {
        vec3 sky = opaqueTag == END_SKY_RED ? nativeEndSkyCube(pixel,size)
                : nativeSkyCube(opaqueTag == CURRENT_SKY_RED ? dayPhase >= 0.5 : opaqueTag == NIGHT_SKY_RED,
                        pixel,size,dayPhase,true,nativeForegroundDistance(pixel,size));
        // The client saves opaque color and clears only its sky carriers before
        // transparency. Native foreground RGB/coverage then compose over zero;
        // the live native depth remains available to every other world effect.
        fragColor = vec4(scene.rgb + (1.0-scene.a)*sky,1.0);
        return;
    }
    #endif

    if (tag == END_SKY_RED && skyMarker(scene)) {
        fragColor = vec4(nativeEndSkyCube(pixel,size),1.0);
        return;
    }

    if (tag == CURRENT_SKY_RED && skyMarker(scene)) {
        fragColor = vec4(nativeSkyCube(dayPhase >= 0.5,pixel,size,dayPhase),1.0);
        return;
    }

    if ((tag == DAY_SKY_RED || tag == NIGHT_SKY_RED) && skyMarker(scene)) {
        fragColor = vec4(nativeSkyCube(tag == NIGHT_SKY_RED,pixel,size,dayPhase),1.0);
        return;
    }

    float depth = recoveredBodyDepth >= 0.0 ? recoveredBodyDepth : texelFetch(DepthSampler, pixel, 0).r;
    // Rain and post effects may alter color while the exact depth payload is
    // intact. It must not depend on a scene RGB sentinel surviving composition.
    bool bodyMarker = bodyDepth(depth);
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
        float rainBrightness = environmentReady() ? float(skyByte(40)) / 255.0 : 1.0;
        int bodyRow = sun ? 0 : 1 + moonPhase;
        vec4 body = atlasTexel(bodyRow, uv);
        if (hidden) {
            float contribution = max(body.r,max(body.g,body.b))*body.a*rainBrightness;
            if (contribution <= 0.0) {
                fragColor = vec4(reconstructBodyScene ? localOutlineScene(pixel,size,validRow,dayPhase) : scene.rgb,scene.a);
                return;
            }
            // A celestial payload is already a world-space sky sample. Rebuild
            // that ray from the native sky data so stars remain continuous
            // across the removed sprite instead of interpolating screen rows.
            vec3 background = nativeSkyCube(dayPhase >= 0.5, pixel, size, dayPhase, false);
            fragColor = vec4(mix(scene.rgb,background,smoothstep(0.0,0.01,contribution)), scene.a);
            return;
        }
        vec3 celestialColor = scene.rgb;
        if (reconstructBodyScene) celestialColor = localOutlineScene(pixel,size,validRow,dayPhase);
        if (minedKind == expectedKind && all(greaterThanEqual(uv,vec2(0.375))) && all(lessThan(uv,vec2(0.625)))) {
            vec4 crack = atlasTexel(9 + stage, (uv-vec2(0.375))*4.0);
            if (crack.a >= 0.1) {
                float bodyOpacity = max(body.r, max(body.g, body.b)) * body.a * rainBrightness;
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
