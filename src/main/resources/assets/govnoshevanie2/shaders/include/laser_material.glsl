// Reserve this exact RGBA signature for selected, fully emissive laser cores.
// Red identifies the marker, green carries material/stage, blue carries intensity.
const int LASER_SCENE_ALPHA_TAG = 254;
const int LASER_SCENE_RED_TAG = 254;
const int LASER_RED_ID = 1;
const int LASER_CYAN_ID = 2;
const int LASER_YELLOW_ID = 3;
const int LASER_STAR_ID = 40;
const int LASER_RONIN_ID = 41;
const int LASER_WEAK_FLASH_ID = 42;
const int LASER_WEAK_POINT_ID = 43;
const int LASER_LINKED_BARREL_ID = 44;
const int LASER_PHANTOM_MINER_ID = 45;
const int LASER_DIMENSIONAL_SENSOR_ID = 46;
const int LASER_ABSORPTION_FIRST_ID = 5;
const int LASER_ABSORPTION_LAST_ID = 24;

// Native post targets are RGBA8. Keep weak, subpixel radiance representable
// through both blur passes; decode before doing any light arithmetic.
vec3 laser_encode_radiance(vec3 linearRadiance) {
    return sqrt(max(linearRadiance, vec3(0.0)));
}

vec3 laser_decode_radiance(vec3 encodedRadiance) {
    return encodedRadiance * encodedRadiance;
}

int laser_scene_id(vec3 rgb) {
    ivec3 channels = ivec3(round(rgb * 255.0));
    return channels.r == LASER_SCENE_RED_TAG ? channels.g : 0;
}

bool laser_scene_valid_id(int id) {
    return id == LASER_RED_ID || id == LASER_CYAN_ID || id == LASER_YELLOW_ID
        || (id >= LASER_ABSORPTION_FIRST_ID && id <= LASER_ABSORPTION_LAST_ID)
        || id == LASER_STAR_ID || id == LASER_RONIN_ID || id == LASER_WEAK_FLASH_ID || id == LASER_WEAK_POINT_ID
        || id == LASER_LINKED_BARREL_ID || id == LASER_PHANTOM_MINER_ID || id == LASER_DIMENSIONAL_SENSOR_ID;
}

bool laser_model_tint_matches(vec3 normalizedTint, vec3 expectedRgb) {
    return all(lessThanEqual(abs(normalizedTint - expectedRgb / 255.0), vec3(3.0 / 255.0)));
}

vec3 laser_scene_rgb(vec3 rgb) {
    return vec3(round(rgb.b * 255.0) / 255.0);
}

vec4 laser_unmark_ordinary_color(vec4 color) {
    if (int(round(color.a * 255.0)) == LASER_SCENE_ALPHA_TAG) color.a = 1.0;
    return color;
}

vec4 laser_mark_scene_color(vec4 color, int id, float intensity) {
    intensity = clamp(intensity, 0.0, 1.0);
    color.rgb = vec3(float(LASER_SCENE_RED_TAG), float(id), round(intensity * 255.0)) / 255.0;
    color.a = float(LASER_SCENE_ALPHA_TAG) / 255.0;
    return color;
}
