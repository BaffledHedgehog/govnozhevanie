#version 330
#extension GL_ARB_separate_shader_objects : require
uniform sampler2D InSampler;
uniform sampler2D ScopeSampler;
layout(location = 0) out vec4 fragColor;

void main() {
    ivec2 screenSize = textureSize(InSampler, 0);
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    vec4 world = texelFetch(InSampler, pixel, 0);

    int scopeExtent = int(float(min(screenSize.x, screenSize.y)) * 1.125);
    ivec2 scopeOrigin = (screenSize - ivec2(scopeExtent)) / 2;
    ivec2 topPixel = ivec2(pixel.x, screenSize.y - 1 - pixel.y);
    ivec2 localPixel = topPixel - scopeOrigin;
    if (any(lessThan(localPixel, ivec2(0))) || any(greaterThanEqual(localPixel, ivec2(scopeExtent)))) {
        fragColor = vec4(0.0, 0.0, 0.0, 1.0);
        return;
    }

    ivec2 sourcePixel;
    sourcePixel.x = min(255, ((localPixel.x * 2 + 1) * 256) / (scopeExtent * 2));
    sourcePixel.y = min(255, ((localPixel.y * 2 + 1) * 256) / (scopeExtent * 2));
    vec4 scope = texelFetch(ScopeSampler, sourcePixel, 0);
    fragColor = vec4(mix(world.rgb, scope.rgb, scope.a), world.a);
}
