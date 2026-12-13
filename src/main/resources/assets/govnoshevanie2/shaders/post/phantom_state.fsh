#version 330
#extension GL_ARB_separate_shader_objects : require
#include <govnoshevanie2:phantom_data.glsl>

uniform sampler2D SceneSampler;
layout(location = 0) out vec4 fragColor;

ivec2 markerPixel(int slot, ivec2 size) {
    return phantomDataPixel(GV2_PHANTOM_CONTROL + slot, size);
}

void main() {
    ivec2 size = textureSize(SceneSampler, 0);
    int data[7];
    bool valid = true;
    for (int slot = 0; slot < 7; ++slot) {
        vec4 marker = texelFetch(SceneSampler, markerPixel(slot, size), 0);
        int red = int(round(marker.r * 255.0));
        int green = int(round(marker.g * 255.0));
        data[slot] = int(round(marker.b * 255.0));
        valid = valid && red == 231 && green == slot;
    }

    int outputSlot = int(gl_FragCoord.x);
    if (outputSlot >= 10) {
        ivec2 header = phantomDataPixel(GV2_PHANTOM_CAMERA + 8, size);
        bool cameraValid = all(equal(ivec3(round(texelFetch(SceneSampler, header, 0).rgb * 255.0)), ivec3(237,81,153)));
        int environment[48]; bool environmentValid = true;
        for (int i = 0; i < 48; ++i) {
            ivec2 p = phantomDataPixel(GV2_PHANTOM_ENVIRONMENT + i, size);
            ivec3 bytes = ivec3(round(texelFetch(SceneSampler, p, 0).rgb * 255.0));
            environment[i] = bytes.b;
            environmentValid = environmentValid && bytes.r == 238 && bytes.g == i;
        }
        environmentValid = environmentValid && environment[47] == 179;
        if (outputSlot < 18) {
            fragColor = vec4(texelFetch(SceneSampler, phantomDataPixel(GV2_PHANTOM_CAMERA + outputSlot - 10, size), 0).rgb, cameraValid ? 1.0 : 0.0);
        } else if (outputSlot < 30) {
            int base = (outputSlot - 18) * 4;
            fragColor = vec4(environment[base], environment[base+1], environment[base+2], environment[base+3]) / 255.0;
        } else if (outputSlot == 30) {
            fragColor = vec4(cameraValid ? 1.0 : 0.0, environmentValid ? 1.0 : 0.0, 0.0,
                            cameraValid && environmentValid ? 1.0 : 0.0);
        } else if (outputSlot >= 31 && outputSlot < 39) {
            int corner = outputSlot - 31;
            ivec2 source = phantomDataPixel(GV2_PHANTOM_OUTLINE_DEPTH + corner, size);
            vec3 packed = texelFetch(SceneSampler, source, 0).rgb;
            uint value = uint(round(packed.r * 255.0)) << 16
                    | uint(round(packed.g * 255.0)) << 8
                    | uint(round(packed.b * 255.0));
            ivec2 outlineHeader = phantomDataPixel(GV2_PHANTOM_OUTLINE + 8, size);
            bool outlineValid = all(equal(ivec3(round(texelFetch(SceneSampler, outlineHeader, 0).rgb * 255.0)), ivec3(234,98,173)));
            bool depthValid = outlineValid && (value & 7u) == uint(corner);
            fragColor = vec4(packed, depthValid ? 1.0 : 0.0);
        } else fragColor = vec4(0.0);
    } else if (gl_FragCoord.x >= 2.0) {
        int slot = int(gl_FragCoord.x) - 2;
        ivec2 header = phantomDataPixel(GV2_PHANTOM_OUTLINE + 8, size);
        ivec3 signature = ivec3(round(texelFetch(SceneSampler, header, 0).rgb * 255.0));
        bool outline = valid && all(equal(signature, ivec3(234, 98, 173)));
        ivec2 source = phantomDataPixel(GV2_PHANTOM_OUTLINE + slot, size);
        fragColor = vec4(texelFetch(SceneSampler, source, 0).rgb, outline ? 1.0 : 0.0);
    } else if (gl_FragCoord.x < 1.5) {
        fragColor = vec4(float(data[0]), float(data[1]), float(data[2]), float(data[3])) / 255.0;
    } else {
        fragColor = vec4(float(data[4]), float(data[5]), float(data[6]), valid ? 255.0 : 0.0) / 255.0;
    }
}
