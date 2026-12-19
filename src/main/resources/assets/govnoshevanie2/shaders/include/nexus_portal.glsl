#include <govnoshevanie2:nexus_portal_cache.glsl>

vec4 nexus_cache_field(sampler2D cache, ivec2 origin, int level, vec2 coordinate) {
    ivec2 tile = origin + ivec2(level % NEXUS_CACHE_GRID, level / NEXUS_CACHE_GRID) * NEXUS_CACHE_TILE;
    vec2 pixel = clamp(coordinate * float(NEXUS_CACHE_TILE) - 0.5, vec2(0.0), vec2(float(NEXUS_CACHE_TILE-1)));
    ivec2 lo = ivec2(floor(pixel));
    ivec2 hi = min(lo + 1, ivec2(NEXUS_CACHE_TILE-1));
    vec2 weight = fract(pixel);
    // Explicit bilinear filtering is independent of the client's atlas filter.
    return mix(mix(texelFetch(cache,tile+lo,0),texelFetch(cache,tile+ivec2(hi.x,lo.y),0),weight.x),
               mix(texelFetch(cache,tile+ivec2(lo.x,hi.y),0),texelFetch(cache,tile+hi,0),weight.x),weight.y);
}

int nexus_portal_time_anchor(int clockWord, float seconds) {
    int anchor = (clockWord >> 1) - 524288;
    // Clock and item metadata travel independently. Recover the adjacent cycle
    // near rollover even when its half-cycle hint arrives a little early/late.
    if ((clockWord & 1) != 0 && seconds < 300.0) anchor += 64;
    else if ((clockWord & 1) == 0 && seconds > 900.0) anchor -= 64;
    return anchor;
}

vec4 nexus_portal(vec2 uv, vec3 cameraOrientation, float cameraDistance, float cameraYaw, float focalScale, int anchorQuarter, float seconds, sampler2D cache, vec2 cacheOrigin) {
    vec2 forwardOnPlane = cameraOrientation.xz;
    float planeForward = length(forwardOnPlane);
    float yawBias = 0.5 + 0.5 * (cameraOrientation.x * cameraOrientation.x
        - cameraOrientation.z * cameraOrientation.z);
    float angleControl = clamp(planeForward * (0.64 + 0.36 * yawBias), 0.0, 1.0);
    float distanceControl = exp(-cameraDistance * 0.12);

    const float MIN_ZOOM = 240.0;
    const float MAX_ZOOM = NEXUS_CACHE_MAX_ZOOM;
    const int MAX_ITERATIONS = 4096;
    // The server anchor supplies only whole quarter turns. Recover the live
    // sub-turn from this frame, so networking cannot introduce zoom stair steps.
    float liveYaw = cameraYaw;
    float localAnchor = float(anchorQuarter & 3) * 1.57079632679;
    float relativeYaw = atan(sin(liveYaw-localAnchor), cos(liveYaw-localAnchor));
    float continuousYaw = float(anchorQuarter) * 1.57079632679 + relativeYaw;
    // Compress into this GPU precision's actual range before exponentiation.
    // Independent turns keep their direction without a clamp plateau or wrap.
    // At far distance/FOV 1, yaw zero starts at 20% of the logarithmic range.
    float zoomControl = 0.25 * continuousYaw - 1.37638192047
        + 0.35 * distanceControl + 0.02 * angleControl
        + 0.35 * log(clamp(focalScale,0.18,8.0))
        + seconds * 0.020943951024;
    float zoomFraction = 0.5 + atan(zoomControl) / 3.14159265359;
    float logarithmicZoom = mix(log(MIN_ZOOM), log(MAX_ZOOM), zoomFraction);
    float zoom = exp(logarithmicZoom);
    int iterationLimit = int(clamp(128.0 + 96.0*log2(zoom/MIN_ZOOM),128.0,float(MAX_ITERATIONS)));

    float rotation = continuousYaw * 2.0
        + ((2.5 * distanceControl + 1.8 * angleControl) * sin(liveYaw)
        + 1.2 * cameraOrientation.y + 0.35 * cameraOrientation.x) / 3.0
        + seconds * 0.0523598776;
    vec2 screen = (uv - 0.5) * vec2(1.6, 1.2) / zoom;
    float cs = cos(rotation), sn = sin(rotation);
    vec2 rotated = vec2(cs * screen.x - sn * screen.y, sn * screen.x + cs * screen.y);
    float panScale = 0.02 + 0.025 * distanceControl + 0.015 * angleControl;
    vec2 pan = (forwardOnPlane * panScale * vec2(1.6, 1.2)
        + 0.075*vec2(sin(seconds*0.1047197551),cos(seconds*0.1256637061))) / zoom;

    // The true Mandelbrot field is baked once with double precision. Camera and
    // time remain live; no escape iterations or FP64 run on the player's GPU.
    float levelPosition = clamp((logarithmicZoom-log(NEXUS_CACHE_MIN_ZOOM))
        / log(NEXUS_CACHE_MAX_ZOOM/NEXUS_CACHE_MIN_ZOOM),0.0,1.0)*float(NEXUS_CACHE_LEVELS-1);
    int loLevel = int(floor(levelPosition)), hiLevel = min(loLevel+1,NEXUS_CACHE_LEVELS-1);
    float stepLog = log(NEXUS_CACHE_MAX_ZOOM/NEXUS_CACHE_MIN_ZOOM)/float(NEXUS_CACHE_LEVELS-1);
    vec2 offset = rotated + pan;
    vec2 loUv = 0.5 + offset * exp(log(NEXUS_CACHE_MIN_ZOOM)+float(loLevel)*stepLog)/NEXUS_CACHE_EXTENT;
    vec2 hiUv = 0.5 + offset * exp(log(NEXUS_CACHE_MIN_ZOOM)+float(hiLevel)*stepLog)/NEXUS_CACHE_EXTENT;
    vec4 field = mix(nexus_cache_field(cache,ivec2(round(cacheOrigin)),loLevel,loUv),
                     nexus_cache_field(cache,ivec2(round(cacheOrigin)),hiLevel,hiUv),fract(levelPosition));
    float phase = seconds * 0.3141592654;
    float shade = field.b + 0.5*field.a*dot(field.rg*2.0-1.0,vec2(cos(phase),-sin(phase)));
    return vec4(vec3(clamp(shade,0.0,1.0)),1.0);
}

