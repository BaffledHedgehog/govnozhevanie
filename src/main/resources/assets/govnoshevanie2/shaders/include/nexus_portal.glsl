vec4 nexus_portal(vec2 uv, vec3 cameraOrientation, float cameraDistance, float cameraRoll) {
    vec2 forwardOnPlane = cameraOrientation.xz;
    float planeForward = length(forwardOnPlane);
    float yawBias = 0.5 + 0.5 * (cameraOrientation.x * cameraOrientation.x
        - cameraOrientation.z * cameraOrientation.z);
    float angleControl = clamp(planeForward * (0.64 + 0.36 * yawBias), 0.0, 1.0);
    float distanceControl = exp(-cameraDistance * 0.12);

    const float MIN_ZOOM = 300.0;
#ifdef GL_ARB_gpu_shader_fp64
    const float MAX_ZOOM = 10000000000.0;
    const int MAX_ITERATIONS = 512;
#else
    // Extension-free clients retain a stable float-only detail zoom.
    const float MAX_ZOOM = 10000.0;
    const int MAX_ITERATIONS = 512;
#endif
    float zoomExponent = clamp(0.045 + 0.62 * angleControl + 0.34 * distanceControl, 0.0, 1.0);
    float zoom = MIN_ZOOM * pow(MAX_ZOOM / MIN_ZOOM, zoomExponent);
    float zoomProgress = clamp(log(zoom / MIN_ZOOM) / log(MAX_ZOOM / MIN_ZOOM), 0.0, 1.0);
    int iterationLimit = int(mix(96.0, float(MAX_ITERATIONS), sqrt(zoomProgress)));

    float yaw = planeForward > 0.00001 ? atan(forwardOnPlane.x, forwardOnPlane.y) : 0.0;
    float rotation = cameraRoll + yaw
        + (2.5 * distanceControl + 1.8 * angleControl) * sin(yaw)
        + 1.2 * cameraOrientation.y + 0.35 * cameraOrientation.x;
    vec2 screen = (uv - 0.5) * vec2(1.6, 1.2) / zoom;
    float cs = cos(rotation), sn = sin(rotation);
    vec2 rotated = vec2(cs * screen.x - sn * screen.y, sn * screen.x + cs * screen.y);
    float panScale = 0.08 + 0.20 * distanceControl + 0.12 * angleControl;
    vec2 pan = forwardOnPlane * panScale * vec2(1.6, 1.2) / zoom;

    float iteration = 0.0;
    bool escaped = false;
    float magnitude2 = 1.0001;
#ifdef GL_ARB_gpu_shader_fp64
    // Native double precision keeps the 1e10 pixel offsets distinct from c.
    dvec2 c = dvec2(-0.743644450908353lf, 0.1318261000719967lf)
        + dvec2(rotated + pan);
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
    vec2 c = vec2(-0.74364445, 0.13182610) + rotated + pan;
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
        rgb = vec3(0.004, 0.008, 0.025);
    } else {
        float smoothIteration = iteration + 1.0 - log2(max(1.0, log2(max(magnitude2, 1.0001))));
        float band = smoothIteration * 0.028;
        rgb = 0.5 + 0.5 * cos(6.2831853 * (band + vec3(0.02, 0.36, 0.68)));
        rgb *= 0.2 + 0.8 * smoothstep(0.0, 8.0, iteration);
    }
    return vec4(rgb, 1.0);
}
