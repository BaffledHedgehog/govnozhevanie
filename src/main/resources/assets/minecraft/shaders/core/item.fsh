#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:oit.glsl>
#include <govnoshevanie2:laser_material.glsl>
#include <govnoshevanie2:squirtularity.glsl>
#include <govnoshevanie2:nexus_portal.glsl>

uniform sampler2D Sampler0;

#ifdef GLINT
uniform sampler2D GlintSampler;
#endif

#ifndef OIT_ALPHA_ONLY
layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
#endif
layout(location = 2) in vec4 vertexColor;
#ifndef OIT_ALPHA_ONLY
layout(location = 3) in vec4 lightMapColor;
layout(location = 4) in vec4 overlayColor;
#endif
layout(location = 5) in vec2 texCoord0;
layout(location = 7) in vec2 laserPlaneCoord;
layout(location = 8) flat in ivec3 laserParameters;
layout(location = 9) in vec2 squirtularityCoord;
layout(location = 10) in vec3 nexusViewPosition;
layout(location = 12) in vec2 nexusPortalUv;
layout(location = 13) flat in float nexusFocalScale;
layout(location = 14) flat in vec2 nexusCacheOrigin;
layout(location = 15) flat in int nexusPortalMaterial;
#ifdef GLINT
layout(location = 6) in vec2 texCoordGlint;
#endif
#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

#ifndef OIT_ALPHA_ONLY
vec4 calculateFinalColor(vec4 color) {
    color.rgb = mix(overlayColor.rgb, color.rgb, overlayColor.a);
    color *= lightMapColor;

    #ifdef GLINT
    vec4 glintColor = GlintAlpha * texture(GlintSampler, texCoordGlint);// Glint color modulator?
    // Matches BlendFuntion.GLINT
    color.rgb += glintColor.rgb * glintColor.rgb;
    #endif

    #ifdef OIT_ACCUMULATE
    color = sampleColorForAccumulation(color);
    vec4 fogColor = vec4(FogColor.rgb * color.a, FogColor.a);
    #else
    vec4 fogColor = FogColor;
    #endif

    return apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, fogColor);
}
#endif

float linkCoreIntegral(float coordinate) {
    // Integral of a fixed physical core: flat center, then a linear falloff.
    // Its pixel average retains energy when the ray becomes subpixel, without
    // enforcing a minimum screen-space diameter or drawing parallel ribbons.
    float x = abs(coordinate);
    float inner = 0.12, outer = 0.32;
    float tail = clamp(x - inner, 0.0, outer - inner);
    return sign(coordinate) * (min(x, inner) + tail - tail * tail / (2.0 * (outer - inner)));
}

void main() {
    if (nexusPortalMaterial==2) {
        vec4 meteorColor=vec4(texture(Sampler0,texCoord0).rgb,1.0);
        #ifdef OIT_ALPHA_ONLY
        executeAlphaOnlyPhase(gl_FragCoord.z,1.0);
        #elif defined(OIT_ACCUMULATE)
        fragColor=sampleColorForAccumulation(meteorColor);
        #else
        fragColor=meteorColor;
        #endif
        return;
    }
    vec4 color = texture(Sampler0, texCoord0);
    if (all(equal(laserParameters, ivec3(97, 137, 231)))
            && all(equal(ivec4(round(color * 255.0)), ivec4(11, 17, 137, 241)))) discard;
    // The tiny reference quads transport lens geometry through the outline pass only.
    if (all(equal(laserParameters, ivec3(252, 253, 255)))
            && all(equal(ivec4(round(color * 255.0)), ivec4(255, 0, 0, 26)))) discard;
    bool nexusPortalSurface = nexusPortalMaterial == 1;
    if (nexusPortalSurface) {
        #ifdef OIT_ALPHA_ONLY
        executeAlphaOnlyPhase(gl_FragCoord.z, 1.0);
        #else
        // Recover the carrier plane in view space from its UV Jacobian. This
        // works whether the renderer batches item poses on the CPU or GPU.
        vec2 uvDx = dFdx(nexusPortalUv), uvDy = dFdy(nexusPortalUv);
        float determinant = uvDx.x * uvDy.y - uvDx.y * uvDy.x;
        if (abs(determinant) < 1e-14) discard;
        vec3 positionDx = dFdx(nexusViewPosition), positionDy = dFdy(nexusViewPosition);
        vec3 edgeU = (positionDx * uvDy.y - positionDy * uvDx.y) / determinant;
        vec3 edgeV = (positionDy * uvDx.x - positionDx * uvDy.x) / determinant;
        vec3 center = nexusViewPosition + edgeU * (0.5 - nexusPortalUv.x)
            + edgeV * (0.5 - nexusPortalUv.y);
        vec3 axisU = normalize(edgeU), axisV = normalize(edgeV);
        vec3 normal = normalize(cross(axisU, axisV));
        // Native item displays apply a 180-degree Y rotation even in NONE
        // context. Undo it before matching the server's camera winding.
        vec3 cameraOrientation = vec3(axisU.z, -normal.z, axisV.z);
        // The view-space X components of the two horizontal portal axes encode
        // yaw independently of pitch. No division by sin(pitch), no grazing
        // branch and no switch between incompatible angle reconstructions.
        float cameraYaw = atan(axisV.x, axisU.x);
        int anchorQuarter = nexus_portal_time_anchor(laserParameters.r >= 32 && laserParameters.r <= 63
            ? (((laserParameters.r-32)<<16) | (laserParameters.g<<8) | laserParameters.b) : 1048576, GameTime*1200.0);
        vec4 portalColor = nexus_portal(nexusPortalUv, cameraOrientation,
            length(center), cameraYaw, nexusFocalScale, anchorQuarter, GameTime*1200.0, Sampler0, nexusCacheOrigin);
        portalColor = apply_fog(portalColor, sphericalVertexDistance, cylindricalVertexDistance,
            FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
        #ifdef OIT_ACCUMULATE
        fragColor = sampleColorForAccumulation(portalColor);
        #else
        fragColor = portalColor;
        #endif
        #endif
        return;
    }
    bool miniatureHole = all(equal(laserParameters, ivec3(94, 16, 207)))
        && all(equal(ivec4(round(color * 255.0)), ivec4(31, 3, 69, 251)));
    if (miniatureHole) {
        vec4 hole = squirtularity(squirtularityCoord);
        if (hole.a <= .001) discard;
        #ifdef OIT_ALPHA_ONLY
        executeAlphaOnlyPhase(gl_FragCoord.z, hole.a);
        #else
        #ifdef OIT_ACCUMULATE
        fragColor = sampleColorForAccumulation(hole);
        #else
        fragColor = hole;
        #endif
        #endif
        return;
    }
    bool encodedBeam = (laserParameters.r >= 248 && laserParameters.r <= 253) || (laserParameters.r >= 160 && laserParameters.r <= 179);
    float widthCodeMax = float(max(laserParameters.g, laserParameters.b));
    vec2 endpointWidths = exp2((vec2(laserParameters.gb) - widthCodeMax) / 16.0);
    float planeWidth = encodedBeam ? mix(endpointWidths.x, endpointWidths.y, clamp(laserPlaneCoord.x, 0.0, 1.0)) : 1.0;
    bool perspectiveLink = laserParameters.r == 251 || laserParameters.r == 249 || laserParameters.r == 252;
    if (perspectiveLink) planeWidth = exp2(float(laserParameters.g - laserParameters.b) / 16.0);
    float beamAcross = laserPlaneCoord.y / max(planeWidth, 0.00001);
    // Evaluate the analytic profile's derivative before material-dependent control flow.
    float beamFootprint = fwidth(beamAcross);
    if (all(equal(ivec4(round(color * 255.0)), ivec4(255, 142, 50, 244)))) discard;
    ivec4 laserTexel = ivec4(round(color * 255.0));
    float tintScale = max(max(vertexColor.r, vertexColor.g), vertexColor.b);
    vec3 modelTint = tintScale > 0.0001 ? vertexColor.rgb / tintScale : vec3(0.0);
    // Both a private sprite RGBA and model tint identify weak points. Never match
    // ordinary cyan terrain/items, and keep the normal mark in native OIT.
    bool weakSprite = all(equal(laserTexel, ivec4(23, 221, 246, 247)));
    bool weakPoint = weakSprite && abs(modelTint.r - 19.0 / 255.0) < .5 / 255.0
        && abs(modelTint.b - 1.0) < .5 / 255.0;
    bool weakPointGlow = all(equal(laserTexel, ivec4(23, 221, 248, 255)))
        && abs(modelTint.r - 19.0 / 255.0) < .5 / 255.0
        && abs(modelTint.b - 1.0) < .5 / 255.0;
    bool weakFlash = all(equal(laserTexel, ivec4(23, 221, 247, 255))) && abs(modelTint.r - 20.0 / 255.0) < .5 / 255.0
        && abs(modelTint.b - 1.0) < .5 / 255.0;
    bool exchangerLaser = all(equal(laserTexel, ivec4(255,35,30,255)))
        && (laserParameters.r == 251 || laser_model_tint_matches(modelTint, vec3(255.0, 35.0, 30.0)));
    bool minerLaser = all(equal(laserTexel, ivec4(15,225,255,255)))
        && (laserParameters.r == 250 || laser_model_tint_matches(modelTint, vec3(15.0, 225.0, 255.0)));
    bool yellowLaser = all(equal(laserTexel, ivec4(255,235,36,255)))
        && (laserParameters.r == 249 || laser_model_tint_matches(modelTint, vec3(255.0, 235.0, 36.0)));
    bool linkedBarrelLaser = all(equal(laserTexel, ivec4(38,255,72,255))) && laserParameters.r == 252;
    bool phantomMinerLaser = all(equal(laserTexel, ivec4(152,72,255,255))) && laserParameters.r == 253;
    bool dimensionalSensorLaser = all(equal(laserTexel, ivec4(181,183,185,255))) && laserParameters.r == 248;
    int absorptionStage = -1;
    float closestStageError = 1000000.0;
    bool absorptionSprite = all(equal(laserTexel, ivec4(14,52,91,255)));
    if (absorptionSprite && laserParameters.r >= 160 && laserParameters.r <= 179) absorptionStage = laserParameters.r - 160;
    else if (absorptionSprite) for (int i = 0; i <= 19; ++i) {
        vec3 hue = mix(vec3(27.0, 62.0, 104.0), vec3(255.0, 138.0, 32.0), float(i) / 19.0);
        hue /= max(max(hue.r, hue.g), hue.b);
        float stageError = max(max(abs(modelTint.r - hue.r), abs(modelTint.g - hue.g)), abs(modelTint.b - hue.b));
        if (stageError < closestStageError) {
            closestStageError = stageError;
            absorptionStage = i;
        }
    }
    if (!(laserParameters.r >= 160 && laserParameters.r <= 179) && closestStageError > 3.0 / 255.0) absorptionStage = -1;
    bool absorptionLaser = absorptionSprite && absorptionStage >= 0;
    bool castingStar = all(equal(laserTexel, ivec4(254, 35, 30, 255)))
        && abs(modelTint.r - 1.0) <= 0.5 / 255.0
        && abs(modelTint.b - 254.0 / 255.0) <= 0.5 / 255.0;
    // Both the exact private sprite RGBA and model tint identify this material.
    // Ordinary purple pixels (terrain, water, items) cannot enter either branch.
    bool roninTint = abs(modelTint.r - 184.0 / 255.0) <= 1.0 / 255.0
        && abs(modelTint.b - 1.0) <= 1.0 / 255.0;
    bool roninPulse = roninTint && all(equal(laserTexel, ivec4(184, 30, 255, 255)));
    bool roninWarning = roninTint && (all(equal(laserTexel, ivec4(153, 83, 216, 247)))
        || all(equal(laserTexel, ivec4(107, 63, 168, 247)))
        || all(equal(laserTexel, ivec4(197, 169, 249, 247))));
    // The six resonant-creeper displays use a private fixed model tint. Remove
    // item directional diffuse only; calculateFinalColor still applies lightMapColor.
    bool resonantCreeperModel = abs(modelTint.r - 73.0 / 226.0) <= 1.5 / 255.0
        && abs(modelTint.g - 195.0 / 226.0) <= 1.5 / 255.0
        && abs(modelTint.b - 1.0) <= 1.5 / 255.0;
    vec4 materialColor = vertexColor;
    if (all(equal(laserParameters, ivec3(238, 17, 173)))) {
        color.rgb = mix(color.rgb, vec3(1.0, 0.0, 0.0), .3);
        materialColor.rgb = vec3(vertexColor.r / (238.0 / 255.0));
    }
    if (weakPoint) { color = vec4(.08, .85, 1.0, .4); materialColor = vec4(1.0); }
    if (weakPointGlow) { color = vec4(.08, .85, 1.0, 1.0); materialColor = vec4(1.0); }
    if (weakFlash) { color = vec4(vec3(modelTint.g), 1.0); materialColor = vec4(1.0); }
    if (resonantCreeperModel) materialColor.rgb = vec3(1.0);
    if (roninWarning) {
        color.a = modelTint.g * .7;
        materialColor.rgb = vec3(tintScale);
    }
    if (roninPulse) {
        if (modelTint.g <= 0.0) discard;
        color = vec4(vec3(modelTint.g), 1.0);
        materialColor.rgb = vec3(1.0);
    }
    float laserCore = 0.0;
    if (exchangerLaser || minerLaser || absorptionLaser || yellowLaser || linkedBarrelLaser || phantomMinerLaser || dimensionalSensorLaser) {
        // Link materials share the same analytic physical-width profile and
        // retain proxy coverage for subpixel antialiasing at oblique angles.
        if (!perspectiveLink && abs(beamAcross) > 1.0) discard;
        // A single, shader-drawn centerline. No radial pattern lives in the texture.
        float inner = max(0.12, beamFootprint * 0.55);
        float outer = max(0.32, inner + beamFootprint * 0.35);
        laserCore = 1.0 - smoothstep(inner, outer, abs(beamAcross));
        if (perspectiveLink) {
            float footprint = max(beamFootprint, 0.00001);
            laserCore = clamp((linkCoreIntegral(beamAcross + footprint * 0.5)
                    - linkCoreIntegral(beamAcross - footprint * 0.5)) / footprint, 0.0, 1.0);
        }
        // The colored light lives in the smooth screen-blended halo. Keeping an
        // opaque colored ribbon outside the hot core made the ray look solid.
        if (laserCore < 0.5 / 255.0) discard;
        color.a = 1.0;
        if (exchangerLaser) color.rgb = vec3(1.0, 35.0 / 255.0, 30.0 / 255.0);
        else if (minerLaser) color.rgb = vec3(15.0 / 255.0, 225.0 / 255.0, 1.0);
        else if (yellowLaser) color.rgb = vec3(1.0, 235.0 / 255.0, 36.0 / 255.0);
        else if (linkedBarrelLaser) color.rgb = vec3(38.0 / 255.0, 1.0, 72.0 / 255.0);
        else if (dimensionalSensorLaser) color.rgb = vec3(1.0);
        else if (phantomMinerLaser) color.rgb = vec3(152.0 / 255.0, 72.0 / 255.0, 1.0);
        else color.rgb = vec3(14.0 / 255.0, 52.0 / 255.0, 91.0 / 255.0);
    }
    if (absorptionLaser) {
        vec3 hue = mix(vec3(27.0,62.0,104.0), vec3(255.0,138.0,32.0), float(absorptionStage)/19.0) / 255.0;
        color = vec4(hue, 1.0); materialColor.rgb = vec3(1.0);
    }
    if (exchangerLaser || minerLaser || yellowLaser || linkedBarrelLaser || phantomMinerLaser || dimensionalSensorLaser) materialColor.rgb = vec3(1.0);
    if (castingStar) {
        float pulse = vertexColor.r > 0.001 ? clamp(vertexColor.g / vertexColor.r, 0.0, 1.0) : 0.0;
        if (pulse <= 0.001) discard;
        color.rgb = vec3(1.0, 35.0 / 255.0, 30.0 / 255.0);
        materialColor.rgb = vec3(pulse);
    }
    // Restore encoded mask colors before private tagging and shape only beam materials.
    if (all(equal(ivec4(round(color * 255.0)), ivec4(91, 174, 203, 245)))) discard;
    // Adapted academy warning sphere material: preserve its translucent orange shell.
    // Exact RGBA distinguishes it from ordinary item textures and our other alpha tags.
    if (all(equal(ivec4(round(color * 255.0)), ivec4(255, 142, 50, 249)))) {
        color.a = 0.20;
        materialColor.rgb = vec3(1.0);
    }
    // The material's actual sprite alpha is 20/255. Dither its coverage so cutout item
    // pipelines can show it too; leave unrelated low-alpha textures untouched.
    bool phantomPearl = vertexColor.b > 0.02 &&
        abs(vertexColor.r / vertexColor.b - 85.0 / 255.0) < 0.001 &&
        abs(vertexColor.g / vertexColor.b - 204.0 / 255.0) < 0.001 &&
        int(round(color.a * 255.0)) == 20;
    if (phantomPearl) {
        uint sampleId = uint(gl_FragCoord.x) * 1664525u + uint(gl_FragCoord.y) * 1013904223u;
        sampleId ^= sampleId >> 16u;
        sampleId *= 2246822519u;
        if (float(sampleId & 65535u) / 65535.0 >= 20.0 / 255.0) discard;
        color.a = 1.0;
        materialColor.rgb = vec3(vertexColor.b);
    }
    bool scopeControlTint = vertexColor.b > 0.02 &&
        abs(vertexColor.r / vertexColor.b - 17.0 / 199.0) < 0.001 &&
        abs(vertexColor.g / vertexColor.b - 233.0 / 199.0) < 0.001;
    bool scopeOreTint = vertexColor.b > 0.02 &&
        abs(vertexColor.r / vertexColor.b - 1.0) < 0.001 &&
        abs(vertexColor.g / vertexColor.b - 85.0 / 255.0) < 0.001;
    // Outline-only ore volumes share the private control texture. Their outline
    // pass stays visible through terrain; the normal/depth/OIT passes draw nothing.
    if ((scopeControlTint || scopeOreTint) && int(round(color.a * 255.0)) == 250) discard;
    // Private model tint + alpha tag. Do not discard unrelated semi-opaque item pixels.
    bool phaseEchoTint = vertexColor.b > 0.02 &&
        abs(vertexColor.r / vertexColor.b - 213.0 / 255.0) < 0.005;
    if (phaseEchoTint && int(round(color.a * 255.0)) == 253) {
        // Green carries the display's fade; red/blue identify this private tint family.
        float opacity = 1.0 - clamp((vertexColor.g / vertexColor.b * 255.0 - 62.0) / 193.0, 0.0, 1.0);
        uint noise = uint(gl_FragCoord.x) * 1664525u + uint(gl_FragCoord.y) * 1013904223u;
        noise ^= noise >> 16u;
        noise *= 2246822519u;
        if (opacity <= 0.0 || float(noise & 65535u) / 65535.0 > opacity) discard;
        color.a = 1.0;
        materialColor.rgb = vertexColor.b * vec3(213.0, 62.0, 255.0) / 255.0;
    }
    #ifdef ALPHA_CUTOUT
    if (color.a < ALPHA_CUTOUT) {
        discard;
    }
    #endif

    color *= materialColor * ColorModulator;
    // Whiten after model lighting and item tint, so the narrow core reads as emitted light.
    color.rgb = mix(color.rgb, vec3(1.0), laserCore);

    #ifdef GLINT
    color.a = max(color.a, GlintAlpha);
    #endif

    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, color.a);
    #else
    fragColor = calculateFinalColor(color);
    // Reserve an exact RGBA marker for fully emissive beam cores only. The blue
    // marker channel stores post-fog intensity so the composite can restore white.
    #ifndef OIT_ACCUMULATE
        fragColor = laser_unmark_ordinary_color(fragColor);
        if (weakPointGlow) {
            float fogVisibility = 1.0 - clamp(total_fog_value(
                sphericalVertexDistance, cylindricalVertexDistance,
                FogEnvironmentalStart, FogEnvironmentalEnd,
                FogRenderDistanceStart, FogRenderDistanceEnd) * FogColor.a, 0.0, 1.0);
            fragColor = laser_mark_scene_color(fragColor, LASER_WEAK_POINT_ID, fogVisibility);
        }
        else if (weakFlash) {
            float fogVisibility = 1.0 - clamp(total_fog_value(
                sphericalVertexDistance, cylindricalVertexDistance,
                FogEnvironmentalStart, FogEnvironmentalEnd,
                FogRenderDistanceStart, FogRenderDistanceEnd) * FogColor.a, 0.0, 1.0);
            fragColor = laser_mark_scene_color(fragColor, LASER_WEAK_FLASH_ID, modelTint.g * fogVisibility);
        }
        else if (roninPulse) {
            float fogVisibility = 1.0 - clamp(total_fog_value(
                sphericalVertexDistance, cylindricalVertexDistance,
                FogEnvironmentalStart, FogEnvironmentalEnd,
                FogRenderDistanceStart, FogRenderDistanceEnd) * FogColor.a, 0.0, 1.0);
            fragColor = laser_mark_scene_color(fragColor, LASER_RONIN_ID, modelTint.g * fogVisibility);
        }
        else if (castingStar) {
            float fogVisibility = 1.0 - clamp(total_fog_value(
                sphericalVertexDistance, cylindricalVertexDistance,
                FogEnvironmentalStart, FogEnvironmentalEnd,
                FogRenderDistanceStart, FogRenderDistanceEnd) * FogColor.a, 0.0, 1.0);
            float starStrength = modelTint.g * fogVisibility;
            fragColor = laser_mark_scene_color(fragColor, LASER_STAR_ID, starStrength);
        }
        else if (laserCore >= 0.5 / 255.0) {
            // Thin beams can minify between texels, so retain every nonzero
            // private core sample and carry its radial strength into bloom.
            float coreStrength = max(max(color.rgb.r, color.rgb.g), color.rgb.b) * laserCore;
            if (phantomMinerLaser) coreStrength = laserCore * 0.08;
            // A rounded zero would cease to be a valid bloom marker and expose
            // the packed red/material bytes as visible red dots at faint edges.
            if (phantomMinerLaser && coreStrength < 0.5 / 255.0) discard;
            if (exchangerLaser) fragColor = laser_mark_scene_color(fragColor, LASER_RED_ID, coreStrength);
            else if (minerLaser) fragColor = laser_mark_scene_color(fragColor, LASER_CYAN_ID, coreStrength);
            else if (yellowLaser) fragColor = laser_mark_scene_color(fragColor, LASER_YELLOW_ID, coreStrength);
            else if (linkedBarrelLaser) fragColor = laser_mark_scene_color(fragColor, LASER_LINKED_BARREL_ID, coreStrength);
            else if (dimensionalSensorLaser) fragColor = laser_mark_scene_color(fragColor, LASER_DIMENSIONAL_SENSOR_ID, coreStrength);
            else if (phantomMinerLaser) fragColor = laser_mark_scene_color(fragColor, LASER_PHANTOM_MINER_ID, coreStrength);
            else if (absorptionLaser) {
                fragColor = laser_mark_scene_color(fragColor, LASER_ABSORPTION_FIRST_ID + absorptionStage, coreStrength);
            }
        }
    #endif
    #endif
}
