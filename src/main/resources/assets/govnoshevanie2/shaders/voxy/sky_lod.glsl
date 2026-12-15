// Independent Voxy LOD marker adapter. Source RGBs come from the sky material
// textures; result RGBA values are consumed by phantom_sky.fsh.
bool govnoshevanie2_voxySkyColour(vec3 sampleColour, out vec4 resolved) {
    ivec3 rgb = ivec3(round(sampleColour * 255.0));
    ivec3 error;

    error = abs(rgb - ivec3(227, 17, 193));
    if (all(lessThanEqual(error, ivec3(1)))) {
        resolved = vec4(227.0 / 255.0, 0.0, 0.0, 253.0 / 255.0);
        return true;
    }

    error = abs(rgb - ivec3(231, 17, 193));
    if (all(lessThanEqual(error, ivec3(1)))) {
        resolved = vec4(229.0 / 255.0, 0.0, 0.0, 253.0 / 255.0);
        return true;
    }

    error = abs(rgb - ivec3(17, 231, 193));
    if (all(lessThanEqual(error, ivec3(1)))) {
        resolved = vec4(230.0 / 255.0, 0.0, 0.0, 253.0 / 255.0);
        return true;
    }

    error = abs(rgb - ivec3(193, 17, 231));
    if (all(lessThanEqual(error, ivec3(1)))) {
        resolved = vec4(228.0 / 255.0, 0.0, 0.0, 253.0 / 255.0);
        return true;
    }

    return false;
}

bool govnoshevanie2_voxySceneTag(vec4 colour) {
    int red = int(round(colour.r * 255.0));
    int green = int(round(colour.g * 255.0));
    int blue = int(round(colour.b * 255.0));
    int alpha = int(round(colour.a * 255.0));
    return alpha == 253 && green == 0 && blue == 0
            && (red == 227 || red == 228 || red == 229 || red == 230);
}
