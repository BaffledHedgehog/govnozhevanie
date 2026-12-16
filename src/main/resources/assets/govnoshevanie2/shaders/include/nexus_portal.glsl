vec4 nexus_portal(vec2 uv, vec3 cameraOrientation, float cameraDistance, float cameraRoll, float focalScale) {
    vec2 forwardOnPlane = cameraOrientation.xz;
    float planeForward = length(forwardOnPlane);
    float yawBias = 0.5 + 0.5 * (cameraOrientation.x * cameraOrientation.x
        - cameraOrientation.z * cameraOrientation.z);
    float angleControl = clamp(planeForward * (0.64 + 0.36 * yawBias), 0.0, 1.0);
    float distanceControl = exp(-cameraDistance * 0.12);

    const float MIN_ZOOM = 240.0;
#ifdef GL_ARB_gpu_shader_fp64
    const float MAX_ZOOM = 100000.0;
    const int MAX_ITERATIONS = 768;
#else
    // Keep pixel offsets above float precision while still showing fine spirals.
    const float MAX_ZOOM = 4096.0;
    const int MAX_ITERATIONS = 384;
#endif
    // Twenty smooth logarithmic zoom sweeps per camera turn. Screen-space roll
    // stays well defined even when looking vertically down at the carrier.
    float turnZoom = 0.5 + 0.5 * sin(cameraRoll * 20.0 + 0.35);
    // Reserve distance's own logarithmic range, without clipping turn sweeps.
    float zoomExponent = clamp(0.04 + 0.06 * angleControl + 0.28 * distanceControl
        + 0.56 * turnZoom, 0.0, 0.94);
    float viewZoom = MIN_ZOOM * pow(MAX_ZOOM / MIN_ZOOM, zoomExponent);
    float zoom = clamp(viewZoom * pow(clamp(focalScale, 0.18, 8.0), 1.8), MIN_ZOOM * 0.25, MAX_ZOOM);
    float zoomProgress = clamp(log(zoom / MIN_ZOOM) / log(MAX_ZOOM / MIN_ZOOM), 0.0, 1.0);
    int iterationLimit = int(mix(96.0, float(MAX_ITERATIONS), sqrt(zoomProgress)));

    float yaw = planeForward > 0.00001 ? atan(forwardOnPlane.x, forwardOnPlane.y) : 0.0;
    float rotation = (cameraRoll * 5.0 + yaw
        + (2.5 * distanceControl + 1.8 * angleControl) * sin(yaw)
        + 1.2 * cameraOrientation.y + 0.35 * cameraOrientation.x) / 3.0;
    vec2 screen = (uv - 0.5) * vec2(1.6, 1.2) / zoom;
    float cs = cos(rotation), sn = sin(rotation);
    vec2 rotated = vec2(cs * screen.x - sn * screen.y, sn * screen.x + cs * screen.y);
    float panScale = 0.02 + 0.025 * distanceControl + 0.015 * angleControl;
    vec2 pan = forwardOnPlane * panScale * vec2(1.6, 1.2) / zoom;

    float iteration = 0.0;
    bool escaped = false;
    float magnitude2 = 1.0001;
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
        iteration = float(i + 1);
    }
#endif

    vec3 rgb;
    if (!escaped) {
        float interiorGlow = 0.5 + 0.5 * cos(6.2831853 * (uv.x * 0.08 + uv.y * 0.05));
        rgb = vec3(0.008 + 0.009 * interiorGlow);
    } else {
        float smoothIteration = iteration + 1.0 - log2(max(1.0, log2(max(magnitude2, 1.0001))));
        float band = smoothIteration * 0.009;
        rgb = vec3(0.5 + 0.5 * cos(6.2831853 * band));
        rgb *= 0.2 + 0.8 * smoothstep(0.0, 8.0, iteration);
    }
    return vec4(rgb, 1.0);
}
