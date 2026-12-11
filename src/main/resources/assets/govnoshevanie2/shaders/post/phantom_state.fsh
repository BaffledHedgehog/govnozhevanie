#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D SceneSampler;
layout(location = 0) out vec4 fragColor;

ivec2 markerPixel(int slot, ivec2 size) {
    float u = 0.012 + float(slot) * 0.016;
    return clamp(ivec2(floor(vec2(u, 0.012) * vec2(size))), ivec2(0), size - ivec2(1));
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

    if (gl_FragCoord.x >= 2.0) {
        int slot = int(gl_FragCoord.x) - 2;
        ivec2 header = clamp(ivec2(vec2(0.012 + 8.0 * 0.016, 0.030) * vec2(size)), ivec2(0), size - 1);
        ivec3 signature = ivec3(round(texelFetch(SceneSampler, header, 0).rgb * 255.0));
        bool outline = valid && all(equal(signature, ivec3(234, 98, 173)));
        ivec2 source = clamp(ivec2(vec2(0.012 + float(slot) * 0.016, 0.030) * vec2(size)), ivec2(0), size - 1);
        fragColor = vec4(texelFetch(SceneSampler, source, 0).rgb, outline ? 1.0 : 0.0);
    } else if (gl_FragCoord.x < 1.5) {
        fragColor = vec4(float(data[0]), float(data[1]), float(data[2]), float(data[3])) / 255.0;
    } else {
        fragColor = vec4(float(data[4]), float(data[5]), float(data[6]), valid ? 255.0 : 0.0) / 255.0;
    }
}
