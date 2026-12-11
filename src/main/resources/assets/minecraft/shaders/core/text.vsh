#version 330
#extension GL_ARB_separate_shader_objects : require

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
#include <minecraft:fog.glsl>
#include <minecraft:sample_lightmap.glsl>
#endif

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

uniform sampler2D Sampler0;

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
layout(location = 3) in ivec2 UV2;
#endif

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
uniform sampler2D Sampler2;
layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
#endif

layout(location = 2) out vec4 vertexColor;
layout(location = 3) out vec2 texCoord0;
layout(location = 4) flat out int phantomGlyphToken;

bool isDragonActionbarIconMarker(ivec3 color) {
    // Green (0x4E5C24) is ready; red (0xAA0202) is exhausted.
    return all(lessThanEqual(abs(color - ivec3(78, 92, 36)), ivec3(1))) ||
           all(lessThanEqual(abs(color - ivec3(170, 2, 2)), ivec3(1)));
}

bool isDragonActionbarIconShadow(ivec3 color) {
    // Shadow colors are the corresponding native quarter-strength text colors.
    return all(lessThanEqual(abs(color - ivec3(19, 23, 9)), ivec3(1))) ||
           all(lessThanEqual(abs(color - ivec3(42, 0, 0)), ivec3(1)));
}

bool isPhantomSkyControl(ivec3 color) {
    return color.r == 231 && color.g < 7;
}

bool isPhantomOutlineCorner(ivec3 color) {
    return color.r == 234 && color.g < 8;
}

bool isPhantomOutlineHeader(ivec3 color) {
    return color.r == 235 && color.g == 0;
}

bool phantomGlyph(out vec2 corner) {
    // Derive the corner from the glyph pixels, not the shared GPU buffer's
    // base vertex (which need not be a multiple of four).
    ivec2 size = textureSize(Sampler0, 0);
    ivec2 pixel = clamp(ivec2(UV0 * vec2(size)), ivec2(0), size - ivec2(1));
    for (int y = -2; y <= 0; ++y) for (int x = -2; x <= 0; ++x) {
        ivec2 origin = pixel + ivec2(x, y);
        if (any(lessThan(origin, ivec2(0))) || any(greaterThanEqual(origin + ivec2(1), size))) continue;
        ivec4 a = ivec4(round(texelFetch(Sampler0, origin, 0) * 255.0));
        ivec4 b = ivec4(round(texelFetch(Sampler0, origin + ivec2(1,0), 0) * 255.0));
        ivec4 c = ivec4(round(texelFetch(Sampler0, origin + ivec2(0,1), 0) * 255.0));
        ivec4 d = ivec4(round(texelFetch(Sampler0, origin + ivec2(1,1), 0) * 255.0));
        if (all(equal(a, ivec4(255,0,0,255))) && all(equal(b, ivec4(0,255,0,255))) &&
            all(equal(c, ivec4(255,255,0,255))) && all(equal(d, ivec4(0,0,255,255)))) {
            corner = vec2(clamp(pixel - origin, ivec2(0), ivec2(1)));
            return true;
        }
    }
    corner = vec2(0.0);
    return false;
}

bool isPhantomBodyMarker(ivec3 color) {
    return color.r == 232 || color.r == 233;
}

vec3 phantomCelestialVertex(vec2 uv, float angle, float radius) {
    float sine = sin(angle);
    float cosine = cos(angle);
    float localX = (uv.x * 2.0 - 1.0) * radius;
    float localZ = (uv.y * 2.0 - 1.0) * radius;
    // Native 26.3: Ry(-90) * Rx(angle) * T(0,100,0) * S(radius,1,radius).
    return vec3(-100.0 * sine - cosine * localZ,
                100.0 * cosine - sine * localZ,
                localX);
}


mat3 phantomCameraRotation() {
    // BakedSheetGlyph already applies the text's pose to Position on the CPU.
    // Dynamic ModelView therefore has no remaining font-axis flips to remove.
    return mat3(normalize(ModelViewMat[0].xyz),
                 normalize(ModelViewMat[1].xyz),
                 normalize(ModelViewMat[2].xyz));
}

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);
    vertexColor = Color * sample_lightmap(Sampler2, UV2);
#else
    vertexColor = Color;
#endif
    texCoord0 = UV0;
    phantomGlyphToken = 0;

    ivec3 textColor = ivec3(round(Color.rgb * 255.0));
    vec2 quadUv = vec2(0.0);
    if (isPhantomSkyControl(textColor) || isPhantomBodyMarker(textColor)
            || isPhantomOutlineCorner(textColor) || isPhantomOutlineHeader(textColor)) {
        if (phantomGlyph(quadUv)) {
            phantomGlyphToken = isPhantomOutlineCorner(textColor) ? 2
                    : isPhantomOutlineHeader(textColor) ? 3 : 1;
        }
    }
#if defined(IS_SEE_THROUGH) && !defined(IS_GUI)
    if (phantomGlyphToken != 0 && isPhantomSkyControl(textColor)) {
        // The text display is visible only to its owner. Re-map each one-pixel
        // bitmap glyph into a stable bottom-left framebuffer control row.
        float slot = float(textColor.g);
        vec2 uv = vec2(0.012 + slot * 0.016, 0.012) + (quadUv - vec2(0.5)) * vec2(0.010, -0.010);
        gl_Position = vec4(uv * 2.0 - 1.0, 1.0, 1.0);
        vertexColor = vec4(Color.rgb, 1.0);
    }
    if (phantomGlyphToken == 2 || phantomGlyphToken == 3) {
        float slot = phantomGlyphToken == 3 ? 8.0 : float(textColor.g);
        vec2 uv = vec2(0.012 + slot * 0.016, 0.030) + (quadUv - vec2(0.5)) * vec2(0.010, -0.010);
        gl_Position = vec4(uv * 2.0 - 1.0, 1.0, 1.0);
        if (phantomGlyphToken == 2) {
            int corner = textColor.g;
            vec3 offset = vec3((corner & 1) != 0 ? 0.5 : -0.5,
                               (corner & 2) != 0 ? 0.5 : -0.5,
                               (corner & 4) != 0 ? 0.5 : -0.5);
            vec4 cornerClip = ProjMat * ModelViewMat * vec4(Position + offset, 1.0);
            vec2 cornerUv = clamp(cornerClip.xy / cornerClip.w * 0.5 + 0.5, 0.0, 1.0);
            uvec2 quantized = uvec2(round(cornerUv * 4095.0));
            uint packedGreen = ((quantized.x & 15u) << 4) | (quantized.y >> 8);
            uint packedBlue = quantized.y & 255u;
            vertexColor = vec4(float(quantized.x >> 4) / 255.0,
                               float(packedGreen) / 255.0, float(packedBlue) / 255.0, 1.0);
        } else {
            vertexColor = vec4(234.0, 98.0, 173.0, 255.0) / 255.0;
        }
    }
#endif
#if !defined(IS_GUI)
    if (phantomGlyphToken != 0 && isPhantomBodyMarker(textColor)) {
            uint packedAngle = (uint(textColor.g) << 8) | uint(textColor.b);
        float angle;
        float radius;
        if (textColor.r == 232) {
            angle = float(packedAngle) * (6.28318530718 / 65536.0);
            radius = 30.0;
        } else {
            angle = float(packedAngle) * (6.28318530718 / 65536.0);
            radius = 20.0;
        }
        vec2 bodyUv = vec2(quadUv.x, 1.0 - quadUv.y);
        vec3 bodyPosition = phantomCelestialVertex(bodyUv, angle, radius);
        vec3 viewDirection = phantomCameraRotation() * bodyPosition;
        vec4 bodyClip = ProjMat * vec4(viewDirection, 0.0);
        // Reversed-depth sky is 0. Give the marker a reserved far-plane value:
        // it passes over sky but fails against any nearer terrain.
        gl_Position = vec4(bodyClip.xy, bodyClip.w * 1.0e-7, bodyClip.w);
        // Native moon quads reverse both texture axes relative to the Sun.
        vec2 textureUv = textColor.r == 233 ? vec2(1.0) - bodyUv : bodyUv;
        vertexColor = vec4(float(textColor.r) / 255.0, textureUv, 1.0);
        texCoord0 = vec2(0.5);
    }
#endif
    if (!(phantomGlyphToken != 0 && (isPhantomSkyControl(textColor) || isPhantomOutlineCorner(textColor)
            || isPhantomOutlineHeader(textColor))) && !(phantomGlyphToken != 0 && isPhantomBodyMarker(textColor))
            && isDragonActionbarIconMarker(textColor)) {
#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
        vertexColor = sample_lightmap(Sampler2, UV2);
#else
        vertexColor = vec4(1.0);
#endif
    } else if (!(phantomGlyphToken != 0 && (isPhantomSkyControl(textColor) || isPhantomOutlineCorner(textColor)
            || isPhantomOutlineHeader(textColor))) && !(phantomGlyphToken != 0 && isPhantomBodyMarker(textColor))
            && isDragonActionbarIconShadow(textColor)) {
        vertexColor = vec4(0.0);
    }
}
