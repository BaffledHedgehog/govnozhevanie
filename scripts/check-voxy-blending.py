"""GPU regression for Voxy sky markers and unchanged ordinary alpha blending."""
from __future__ import annotations

import ctypes
import hashlib
import importlib.util
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location("gv2_shader_checks", ROOT / "scripts/check-shaders.py")
checks = importlib.util.module_from_spec(spec)
spec.loader.exec_module(checks)


def main() -> None:
    snippet = ROOT / "src/main/resources/assets/govnoshevanie2/shaders/voxy/sky_lod.glsl"
    source = snippet.read_text(encoding="utf8")
    context = checks.create_gl_context(4, 6)
    compiler = checks.ShaderCompiler(context)
    gl = context.functions
    native = ctypes.WinDLL("opengl32")
    native.wglGetProcAddress.argtypes = [ctypes.c_char_p]
    native.wglGetProcAddress.restype = ctypes.c_void_p
    blend_address = native.wglGetProcAddress(b"glBlendFuncSeparate")
    if not blend_address:
        compiler.close()
        context.close()
        raise checks.UnsupportedGL("dual-source blend entry point unavailable")
    blend = ctypes.WINFUNCTYPE(None, *([ctypes.c_uint] * 4))(blend_address)
    native.glEnable.argtypes = [ctypes.c_uint]
    native.glEnable.restype = None
    vertex = """#version 450
void main() {
    vec2 p = gl_VertexID == 0 ? vec2(-1,-1) : gl_VertexID == 1 ? vec2(3,-1) : vec2(-1,3);
    gl_Position = vec4(p,0,1);
}
"""
    fragment = """#version 450
uniform vec4 Sample;
layout(location=0,index=0) out vec4 colour;
layout(location=0,index=1) out vec4 blendWeight;
""" + source + """
void main() {
    bool sky = govnoshevanie2_voxySkyColour(Sample.rgb, colour);
    if (!sky) colour = Sample;
    blendWeight = vec4(0,0,0,sky ? 1.0 : colour.a);
}
"""
    vao, framebuffer, texture, mask_input = (ctypes.c_uint() for _ in range(4))
    ordinary_count = marker_count = corrupted_stock = 0
    try:
        program = compiler.check_program("Voxy dual-source blend readback", vertex, fragment, keep=True)
        gl["glGenVertexArrays"](1, ctypes.byref(vao))
        gl["glGenFramebuffers"](1, ctypes.byref(framebuffer))
        gl["glGenTextures"](1, ctypes.byref(texture))
        gl["glBindVertexArray"](vao.value)
        gl["glBindFramebuffer"](checks.GL_FRAMEBUFFER, framebuffer.value)
        gl["glBindTexture"](checks.GL_TEXTURE_2D, texture.value)
        gl["glTexImage2D"](checks.GL_TEXTURE_2D, 0, checks.GL_RGBA8, 1, 1, 0,
                            checks.GL_RGBA, checks.GL_UNSIGNED_BYTE, None)
        gl["glFramebufferTexture2D"](checks.GL_FRAMEBUFFER, checks.GL_COLOR_ATTACHMENT0,
                                     checks.GL_TEXTURE_2D, texture.value, 0)
        if gl["glCheckFramebufferStatus"](checks.GL_FRAMEBUFFER) != checks.GL_FRAMEBUFFER_COMPLETE:
            raise checks.UnsupportedGL("Voxy blend readback framebuffer incomplete")
        gl["glViewport"](0, 0, 1, 1)
        gl["glDisable"](checks.GL_DITHER)
        gl["glReadBuffer"](checks.GL_COLOR_ATTACHMENT0)
        gl["glUseProgram"](program)
        native.glEnable(0x0BE2)  # GL_BLEND
        sample = gl["glGetUniformLocation"](program, b"Sample")
        if sample < 0:
            raise checks.ShaderCheckError("Voxy blend sample uniform missing")

        def draw(value, background, dual):
            gl["glClearColor"](*background)
            gl["glClear"](checks.GL_COLOR_BUFFER_BIT)
            gl["glUniform4f"](sample, *value)
            # The stock Voxy state versus its algebraically identical ordinary-pixel variant.
            blend(0x8589 if dual else 0x0302, 0x88FB if dual else 0x0303,
                  1, 0x88FB if dual else 0x0303)
            gl["glDrawArrays"](checks.GL_TRIANGLES, 0, 3)
            result = (ctypes.c_ubyte * 4)()
            gl["glReadPixels"](0, 0, 1, 1, checks.GL_RGBA, checks.GL_UNSIGNED_BYTE, result)
            return tuple(result)

        backgrounds = [(0, 0, 0, 1), (1, 1, 1, 1), (.2, .4, .6, 1),
                       (.8, .1, .3, 1), (.1, .7, .2, .5), (.7, .2, .9, 0)]
        for value in [(0.8, .2, .3, a) for a in (0, .1, .5, .9, 1)]:
            for background in backgrounds:
                original = draw(value, background, False)
                changed = draw(value, background, True)
                if original != changed:
                    raise AssertionError(f"ordinary RGBA changed: {value}, {background}: {original} -> {changed}")
                ordinary_count += 1
        markers = [((231, 17, 193), 229), ((17, 231, 193), 230),
                   ((193, 17, 231), 228), ((227, 17, 193), 227)]
        for rgb, tag in markers:
            value = tuple(channel / 255 for channel in rgb) + (1.0,)
            expected = (tag, 0, 0, 253)
            for background in backgrounds:
                stock = draw(value, background, False)
                actual = draw(value, background, True)
                corrupted_stock += stock != expected
                if actual != expected:
                    raise AssertionError(f"scene marker changed: {rgb}, {background}: {actual} != {expected}")
                marker_count += 1
        if not corrupted_stock:
            raise AssertionError("negative control did not reproduce stock marker corruption")
        # Exercise the shipped opaque mask, including native celestial edge colors
        # whose R/A collide with a sky tag while G/B remain ordinary near-white.
        mask_path = ROOT / "voxy-compat/src/main/resources/assets/govnoshevanie2-voxy-compat/shaders/core/sky_carrier_mask.fsh"
        mask_program = compiler.check_program("Sky mask celestial collision readback",
                vertex.replace("#version 450", "#version 330"),
                mask_path.read_text(encoding="utf8"), keep=True)
        legacy_mask = """#version 330
uniform sampler2D SkyOpaqueSampler;
layout(location=0) out vec4 fragColor;
void main() {
    vec4 c=texelFetch(SkyOpaqueSampler,ivec2(gl_FragCoord.xy),0);
    int r=int(round(c.r*255.0));
    fragColor=int(round(c.a*255.0))==253 && r>=227 && r<=230 ? vec4(0.0) : c;
}
"""
        legacy_program = compiler.check_program("Legacy broad sky mask negative control",
                vertex.replace("#version 450", "#version 330"), legacy_mask, keep=True)
        gl["glDisable"](0x0BE2)
        gl["glGenTextures"](1, ctypes.byref(mask_input))
        gl["glActiveTexture"](checks.GL_TEXTURE0)
        gl["glBindTexture"](checks.GL_TEXTURE_2D, mask_input.value)
        gl["glTexParameteri"](checks.GL_TEXTURE_2D, checks.GL_TEXTURE_MIN_FILTER, checks.GL_NEAREST)
        gl["glTexParameteri"](checks.GL_TEXTURE_2D, checks.GL_TEXTURE_MAG_FILTER, checks.GL_NEAREST)

        def masked(value, selected_program=mask_program):
            data = (ctypes.c_ubyte * 4)(*value)
            gl["glTexImage2D"](checks.GL_TEXTURE_2D, 0, checks.GL_RGBA8, 1, 1, 0,
                                checks.GL_RGBA, checks.GL_UNSIGNED_BYTE, data)
            gl["glUseProgram"](selected_program)
            gl["glUniform1i"](gl["glGetUniformLocation"](selected_program, b"SkyOpaqueSampler"), 0)
            gl["glDrawArrays"](checks.GL_TRIANGLES, 0, 3)
            result = (ctypes.c_ubyte * 4)()
            gl["glReadPixels"](0, 0, 1, 1, checks.GL_RGBA, checks.GL_UNSIGNED_BYTE, result)
            return tuple(result)

        mask_preserved = mask_cleared = legacy_collisions = 0
        for red in range(227, 231):
            carrier = (red, 0, 0, 253)
            if masked(carrier) != (0, 0, 0, 0):
                raise AssertionError(f"exact sky carrier was not cleared: {carrier}")
            mask_cleared += 1
            ordinary = [(red, 240, 240, 253), (red, 228, 229, 253),
                        (red, 1, 0, 253), (red, 0, 1, 253),
                        (red, 0, 0, 252), (red, 0, 0, 254), (red, 0, 0, 255)]
            for value in ordinary:
                actual = masked(value)
                if actual != value:
                    raise AssertionError(f"ordinary/celestial RGBA cleared by sky mask: {value} -> {actual}")
                mask_preserved += 1
                if value[3] == 253 and masked(value, legacy_program) == (0, 0, 0, 0):
                    legacy_collisions += 1
        if legacy_collisions != 16:
            raise AssertionError(f"legacy mask failed to reproduce celestial collisions: {legacy_collisions}")
        report = {"passed": True, "scope": "Actual RGBA8 GPU blend readback; ordinary pixels match stock and sky sentinels survive exactly",
                  "gpu": context.string(checks.GL_RENDERER), "ordinary_cases": ordinary_count,
                  "marker_cases": marker_count, "stock_marker_corruptions": corrupted_stock,
                  "mask_exact_carriers_cleared": mask_cleared,
                  "mask_ordinary_rgba_preserved": mask_preserved,
                  "legacy_mask_celestial_collisions": legacy_collisions,
                  "sky_mask_sha256": hashlib.sha256(mask_path.read_bytes()).hexdigest(),
                  "sky_adapter_sha256": hashlib.sha256(snippet.read_bytes()).hexdigest()}
        (ROOT / "validation/voxy-blending.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf8")
        print(json.dumps(report), flush=True)
    finally:
        gl["glDisable"](0x0BE2)
        if texture.value: gl["glDeleteTextures"](1, ctypes.byref(texture))
        if mask_input.value: gl["glDeleteTextures"](1, ctypes.byref(mask_input))
        if framebuffer.value: gl["glDeleteFramebuffers"](1, ctypes.byref(framebuffer))
        if vao.value: gl["glDeleteVertexArrays"](1, ctypes.byref(vao))
        compiler.close()
        context.close()


if __name__ == "__main__":
    main()
