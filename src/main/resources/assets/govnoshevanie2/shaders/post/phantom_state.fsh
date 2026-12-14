#version 330
#extension GL_ARB_separate_shader_objects : require
#include <govnoshevanie2:phantom_data.glsl>

uniform sampler2D SceneSampler;
layout(location = 0) out vec4 fragColor;

int controlMarker(int copy) { return copy == 1 ? 240 : copy == 2 ? 244 : 231; }
int cameraHeader(int copy) { return copy == 1 ? 242 : copy == 2 ? 246 : 237; }
int environmentMarker(int copy) { return copy == 1 ? 243 : copy == 2 ? 247 : 238; }

vec3 cameraRayPayload(int copy, int corner, ivec2 size) {
    uvec3 a = uvec3(round(texelFetch(SceneSampler,
            phantomPacketPixel(copy, GV2_PHANTOM_CAMERA + corner * 2, size), 0).rgb * 255.0));
    uvec3 b = uvec3(round(texelFetch(SceneSampler,
            phantomPacketPixel(copy, GV2_PHANTOM_CAMERA + corner * 2 + 1, size), 0).rgb * 255.0));
    return vec3((a.r << 8) | a.g, (a.b << 8) | b.r, (b.g << 8) | b.b) / 65535.0 * 2.0 - 1.0;
}

bool validOutlineCopy(int copy, ivec2 size) {
    ivec3 header = ivec3(round(texelFetch(SceneSampler,
            phantomPacketPixel(copy, GV2_PHANTOM_OUTLINE + 8, size), 0).rgb * 255.0));
    if (!all(equal(header, ivec3(234, 98, 173)))) return false;
    for (int corner = 0; corner < 8; ++corner) {
        ivec3 packed = ivec3(round(texelFetch(SceneSampler,
                phantomPacketPixel(copy, GV2_PHANTOM_OUTLINE_DEPTH + corner, size), 0).rgb * 255.0));
        uint value = uint(packed.r) << 16 | uint(packed.g) << 8 | uint(packed.b);
        if ((value & 7u) != uint(corner)) return false;
    }
    return true;
}

bool validPacketCopy(int copy, ivec2 size) {
    for (int slot = 0; slot < 7; ++slot) {
        ivec3 marker = ivec3(round(texelFetch(SceneSampler,
                phantomPacketPixel(copy, GV2_PHANTOM_CONTROL + slot, size), 0).rgb * 255.0));
        if (marker.r != controlMarker(copy) || marker.g != slot) return false;
    }
    for (int corner = 0; corner < 4; ++corner) {
        if (abs(dot(cameraRayPayload(copy, corner, size), cameraRayPayload(copy, corner, size)) - 1.0)
                > 0.001) return false;
    }
    ivec3 header = ivec3(round(texelFetch(SceneSampler,
            phantomPacketPixel(copy, GV2_PHANTOM_CAMERA + 8, size), 0).rgb * 255.0));
    if (!all(equal(header, ivec3(cameraHeader(copy), 81, 153)))) return false;
    for (int slot = 0; slot < 48; ++slot) {
        ivec3 marker = ivec3(round(texelFetch(SceneSampler,
                phantomPacketPixel(copy, GV2_PHANTOM_ENVIRONMENT + slot, size), 0).rgb * 255.0));
        if (marker.r != environmentMarker(copy) || marker.g != slot) return false;
        if (slot == 47 && marker.b != 179) return false;
    }
    return true;
}

int findValidPacket(ivec2 size) {
    bool outlinePresent = false;
    for (int copy = 0; copy < phantomPacketCopies(size); ++copy) {
        ivec3 header = ivec3(round(texelFetch(SceneSampler,
                phantomPacketPixel(copy, GV2_PHANTOM_OUTLINE + 8, size), 0).rgb * 255.0));
        outlinePresent = outlinePresent || all(equal(header, ivec3(234, 98, 173)));
    }
    for (int copy = 0; copy < phantomPacketCopies(size); ++copy)
        if (validPacketCopy(copy, size) && (!outlinePresent || validOutlineCopy(copy, size))) return copy;
    return -1;
}

void main() {
    ivec2 size = textureSize(SceneSampler, 0);
    int selectedCopy = findValidPacket(size);
    bool valid = selectedCopy >= 0;
    int copy = valid ? selectedCopy : 0;
    int data[7];
    for (int slot = 0; slot < 7; ++slot) {
        vec4 marker = texelFetch(SceneSampler,
                phantomPacketPixel(copy, GV2_PHANTOM_CONTROL + slot, size), 0);
        data[slot] = int(round(marker.b * 255.0));
    }

    int outputSlot = int(gl_FragCoord.x);
    if (outputSlot >= 10) {
        bool cameraValid = valid;
        int environment[48]; bool environmentValid = true;
        for (int i = 0; i < 48; ++i) {
            ivec2 p = phantomPacketPixel(copy, GV2_PHANTOM_ENVIRONMENT + i, size);
            ivec3 bytes = ivec3(round(texelFetch(SceneSampler, p, 0).rgb * 255.0));
            environment[i] = bytes.b;
        }
        environmentValid = valid && environment[47] == 179;
        if (outputSlot < 18) {
            fragColor = vec4(texelFetch(SceneSampler,
                    phantomPacketPixel(copy, GV2_PHANTOM_CAMERA + outputSlot - 10, size), 0).rgb,
                    cameraValid ? 1.0 : 0.0);
        } else if (outputSlot < 30) {
            int base = (outputSlot - 18) * 4;
            fragColor = vec4(environment[base], environment[base+1], environment[base+2], environment[base+3]) / 255.0;
        } else if (outputSlot == 30) {
            fragColor = vec4(cameraValid ? 1.0 : 0.0, environmentValid ? 1.0 : 0.0, 0.0,
                            cameraValid && environmentValid ? 1.0 : 0.0);
        } else if (outputSlot >= 31 && outputSlot < 39) {
            int corner = outputSlot - 31;
            ivec2 source = phantomPacketPixel(copy, GV2_PHANTOM_OUTLINE_DEPTH + corner, size);
            vec3 packed = texelFetch(SceneSampler, source, 0).rgb;
            uint value = uint(round(packed.r * 255.0)) << 16
                    | uint(round(packed.g * 255.0)) << 8
                    | uint(round(packed.b * 255.0));
            ivec2 outlineHeader = phantomPacketPixel(copy, GV2_PHANTOM_OUTLINE + 8, size);
            bool outlineValid = all(equal(ivec3(round(texelFetch(SceneSampler, outlineHeader, 0).rgb * 255.0)), ivec3(234,98,173)));
            bool depthValid = outlineValid && (value & 7u) == uint(corner);
            fragColor = vec4(packed, depthValid ? 1.0 : 0.0);
        } else fragColor = vec4(0.0);
    } else if (gl_FragCoord.x >= 2.0) {
        int slot = int(gl_FragCoord.x) - 2;
        ivec2 header = phantomPacketPixel(copy, GV2_PHANTOM_OUTLINE + 8, size);
        ivec3 signature = ivec3(round(texelFetch(SceneSampler, header, 0).rgb * 255.0));
        bool outline = valid && all(equal(signature, ivec3(234, 98, 173)));
        ivec2 source = phantomPacketPixel(copy, GV2_PHANTOM_OUTLINE + slot, size);
        fragColor = vec4(texelFetch(SceneSampler, source, 0).rgb, outline ? 1.0 : 0.0);
    } else if (gl_FragCoord.x < 1.5) {
        fragColor = vec4(float(data[0]), float(data[1]), float(data[2]), float(data[3])) / 255.0;
    } else {
        fragColor = vec4(float(data[4]), float(data[5]), float(data[6]), valid ? 255.0 : 0.0) / 255.0;
    }
}
