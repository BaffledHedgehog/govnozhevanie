int nexus_portal_time_anchor(int clockWord, float seconds) {
    int anchor = (clockWord >> 1) - 524288;
    // Clock and item metadata travel independently. Recover the adjacent cycle
    // near rollover even when its half-cycle hint arrives a little early/late.
    if ((clockWord & 1) != 0 && seconds < 300.0) anchor += 64;
    else if ((clockWord & 1) == 0 && seconds > 900.0) anchor -= 64;
    return anchor;
}

vec4 nexus_portal(vec2 uv, vec3 cameraOrientation, float cameraDistance, float cameraYaw, float focalScale, int anchorQuarter, float seconds) {
    vec2 forwardOnPlane = cameraOrientation.xz;
    float planeForward = length(forwardOnPlane);
    float yawBias = 0.5 + 0.5 * (cameraOrientation.x * cameraOrientation.x
        - cameraOrientation.z * cameraOrientation.z);
    float angleControl = clamp(planeForward * (0.64 + 0.36 * yawBias), 0.0, 1.0);
    float distanceControl = exp(-cameraDistance * 0.12);

    const float MIN_ZOOM = 240.0;
#ifdef GL_ARB_gpu_shader_fp64
    const float MAX_ZOOM = 1000000000000.0;
    const int MAX_ITERATIONS = 4096;
#else
    // Keep pixel offsets above float precision while still showing fine spirals.
    const float MAX_ZOOM = 4096.0;
    const int MAX_ITERATIONS = 384;
#endif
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

    float iteration = 0.0;
    bool escaped = false;
    float magnitude2 = 1.0001;
    float orbitTrap = 1000.0;
#ifdef GL_ARB_gpu_shader_fp64
    // Keep the vetted Seahorse Valley target in double precision. Only the
    // small view offsets vary with orientation, distance and FOV.
    dvec2 c = dvec2(-0.743643887037151lf, 0.13182590420533lf)
        + dvec2(rotated) + dvec2(pan);
    dvec2 z = dvec2(0.0lf);
    for (int i = 0; i < MAX_ITERATIONS; ++i) {
        double radius2 = dot(z, z);
        if (radius2 > 256.0lf) {
            iteration = float(i);
            escaped = true;
            magnitude2 = float(radius2);
            break;
        }
        if (i >= iterationLimit) break;
        z = dvec2(z.x * z.x - z.y * z.y, 2.0lf * z.x * z.y) + c;
        if (i > 8) orbitTrap = min(orbitTrap, float(abs(z.x + 0.13lf) + 0.5lf*abs(z.x*z.y)));
        iteration = float(i + 1);
    }
#else
    vec2 c = vec2(-0.7436439, 0.1318259) + rotated + pan;
    vec2 z = vec2(0.0);
    for (int i = 0; i < MAX_ITERATIONS; ++i) {
        float radius2 = dot(z, z);
        if (radius2 > 256.0) {
            iteration = float(i);
            escaped = true;
            magnitude2 = radius2;
            break;
        }
        if (i >= iterationLimit) break;
        z = vec2(z.x * z.x - z.y * z.y, 2.0 * z.x * z.y) + c;
        if (i > 8) orbitTrap = min(orbitTrap, abs(z.x + 0.13) + 0.5*abs(z.x*z.y));
        iteration = float(i + 1);
    }
#endif

    vec3 rgb;
    if (!escaped) {
        // Orbit-trap shading also resolves the interior's actual iterated
        // geometry, instead of leaving most of a deep zoom a flat black patch.
        float orbitBand = log2(max(orbitTrap, 0.0000001));
        rgb = vec3(0.14 + 0.62 * (0.5 + 0.5*cos(3.0*orbitBand + seconds*0.3141592654)));
    } else {
        float smoothIteration = iteration + 1.0 - log2(max(1.0, log2(max(magnitude2, 1.0001))));
        float band = smoothIteration * 0.009 + seconds/20.0;
        rgb = vec3(0.5 + 0.5 * cos(6.2831853 * band));
        rgb *= 0.2 + 0.8 * smoothstep(0.0, 8.0, iteration);
    }
    return vec4(rgb, 1.0);
}
