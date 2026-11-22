#!/usr/bin/env python3
"""Compile and link the project's Minecraft GLSL with a hidden native WGL context."""

from __future__ import annotations

import argparse
import ctypes
import os
import re
import sys
import zipfile
from pathlib import Path


GL_VERTEX_SHADER = 0x8B31
GL_FRAGMENT_SHADER = 0x8B30
GL_COMPILE_STATUS = 0x8B81
GL_LINK_STATUS = 0x8B82
GL_INFO_LOG_LENGTH = 0x8B84
GL_VERSION = 0x1F02
GL_VENDOR = 0x1F00
GL_RENDERER = 0x1F01

PFD_DRAW_TO_WINDOW = 0x00000004
PFD_SUPPORT_OPENGL = 0x00000020
PFD_TYPE_RGBA = 0


class ShaderCheckError(Exception):
    pass


class UnsupportedGL(Exception):
    pass


_INTERFACE_DECLARATION = re.compile(
    r"^\s*layout\s*\(\s*location\s*=\s*(\d+)[^)]*\)\s*"
    r"(?:(flat|smooth|noperspective)\s+)?(in|out)\s+"
    r"[A-Za-z_]\w*(?:\s*\[[^]]*\])?\s+[A-Za-z_]\w*\s*;\s*$",
    re.MULTILINE,
)


def interface_qualifiers(source: str, direction: str) -> dict[int, set[str]]:
    """Collect possible interpolation qualifiers, including declarations in #if branches."""
    source = re.sub(r"/\*.*?\*/|//[^\n]*", "", source, flags=re.DOTALL)
    slots: dict[int, set[str]] = {}
    for match in _INTERFACE_DECLARATION.finditer(source):
        if match.group(3) == direction:
            slots.setdefault(int(match.group(1)), set()).add(match.group(2) or "smooth")
    return slots


def validate_interpolation_interface(label: str, vertex_source: str, fragment_source: str) -> None:
    vertex_outputs = interface_qualifiers(vertex_source, "out")
    fragment_inputs = interface_qualifiers(fragment_source, "in")
    for location in vertex_outputs.keys() & fragment_inputs.keys():
        if vertex_outputs[location] != fragment_inputs[location]:
            raise ShaderCheckError(
                f"{label}: interpolation mismatch at location {location}: "
                f"vertex {sorted(vertex_outputs[location])}, fragment {sorted(fragment_inputs[location])}"
            )


def check_interpolation_regression() -> None:
    vertex = "layout(location = 2) smooth out vec2 uv;"
    bad_fragment = "layout(location = 2) flat in vec2 uv;"
    good_fragment = "layout(location = 2) in vec2 uv;"
    try:
        validate_interpolation_interface("regression", vertex, bad_fragment)
    except ShaderCheckError:
        pass
    else:
        raise ShaderCheckError("interpolation regression invariant failed to reject smooth/flat mismatch")
    validate_interpolation_interface("regression", vertex, good_fragment)


class IncludeResolver:
    def __init__(self, resource_root: Path, minecraft_jar: Path):
        self.resource_root = resource_root
        self.minecraft_jar = minecraft_jar

    def load(self, namespace: str, resource_path: str) -> str:
        rel = Path("assets") / namespace / "shaders" / "include" / Path(resource_path)
        if rel.is_absolute() or ".." in rel.parts:
            raise ShaderCheckError(f"unsafe shader include path: {namespace}:{resource_path}")
        override = self.resource_root / rel
        if override.is_file():
            return override.read_text(encoding="utf-8")
        member = rel.as_posix()
        try:
            with zipfile.ZipFile(self.minecraft_jar) as archive:
                return archive.read(member).decode("utf-8")
        except (OSError, KeyError, UnicodeDecodeError, zipfile.BadZipFile) as exc:
            raise ShaderCheckError(f"cannot resolve include <{namespace}:{resource_path}>: {exc}") from exc

    def expand(self, source: str, label: str, stack: tuple[str, ...] = ()) -> str:
        lines: list[str] = []
        include_re = re.compile(r"^\s*#include\s*<([a-z0-9_.-]+):([^>]+)>\s*$")
        for line_number, line in enumerate(source.splitlines(), 1):
            match = include_re.match(line)
            if not match:
                if "#include" in line:
                    raise ShaderCheckError(f"unsupported include directive in {label}:{line_number}: {line.strip()}")
                lines.append(line)
                continue
            key = f"{match.group(1)}:{match.group(2)}"
            if key in stack:
                chain = " -> ".join((*stack, key))
                raise ShaderCheckError(f"cyclic shader include: {chain}")
            included = self.load(*key.split(":", 1))
            lines.append(f"// begin include <{key}> from {label}:{line_number}")
            lines.append(self.expand(included, key, (*stack, key)))
            lines.append(f"// end include <{key}>")
        return "\n".join(lines) + "\n"


def with_defines(source: str, defines: tuple[str, ...]) -> str:
    if not defines:
        return source
    lines = source.splitlines(keepends=True)
    version_index = next((i for i, line in enumerate(lines) if line.lstrip().startswith("#version")), None)
    if version_index is None:
        raise ShaderCheckError("shader source is missing #version")
    definitions = "".join(f"#define {define}\n" for define in defines)
    lines.insert(version_index + 1, definitions)
    return "".join(lines)


def create_gl_context():
    if os.name != "nt":
        raise UnsupportedGL("native WGL shader checks require Windows")

    user32 = ctypes.WinDLL("user32", use_last_error=True)
    gdi32 = ctypes.WinDLL("gdi32", use_last_error=True)
    kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
    opengl32 = ctypes.WinDLL("opengl32", use_last_error=True)

    HINSTANCE = ctypes.c_void_p
    HWND = ctypes.c_void_p
    HDC = ctypes.c_void_p
    HGLRC = ctypes.c_void_p
    LRESULT = ctypes.c_ssize_t
    WNDPROC = ctypes.WINFUNCTYPE(LRESULT, HWND, ctypes.c_uint, ctypes.c_size_t, ctypes.c_ssize_t)

    class WNDCLASSW(ctypes.Structure):
        _fields_ = [
            ("style", ctypes.c_uint),
            ("lpfnWndProc", WNDPROC),
            ("cbClsExtra", ctypes.c_int),
            ("cbWndExtra", ctypes.c_int),
            ("hInstance", HINSTANCE),
            ("hIcon", ctypes.c_void_p),
            ("hCursor", ctypes.c_void_p),
            ("hbrBackground", ctypes.c_void_p),
            ("lpszMenuName", ctypes.c_wchar_p),
            ("lpszClassName", ctypes.c_wchar_p),
        ]

    class PIXELFORMATDESCRIPTOR(ctypes.Structure):
        _fields_ = [
            ("nSize", ctypes.c_ushort), ("nVersion", ctypes.c_ushort),
            ("dwFlags", ctypes.c_uint), ("iPixelType", ctypes.c_ubyte),
            ("cColorBits", ctypes.c_ubyte), ("cRedBits", ctypes.c_ubyte),
            ("cRedShift", ctypes.c_ubyte), ("cGreenBits", ctypes.c_ubyte),
            ("cGreenShift", ctypes.c_ubyte), ("cBlueBits", ctypes.c_ubyte),
            ("cBlueShift", ctypes.c_ubyte), ("cAlphaBits", ctypes.c_ubyte),
            ("cAlphaShift", ctypes.c_ubyte), ("cAccumBits", ctypes.c_ubyte),
            ("cAccumRedBits", ctypes.c_ubyte), ("cAccumGreenBits", ctypes.c_ubyte),
            ("cAccumBlueBits", ctypes.c_ubyte), ("cAccumAlphaBits", ctypes.c_ubyte),
            ("cDepthBits", ctypes.c_ubyte), ("cStencilBits", ctypes.c_ubyte),
            ("cAuxBuffers", ctypes.c_ubyte), ("iLayerType", ctypes.c_ubyte),
            ("bReserved", ctypes.c_ubyte), ("dwLayerMask", ctypes.c_uint),
            ("dwVisibleMask", ctypes.c_uint), ("dwDamageMask", ctypes.c_uint),
        ]

    kernel32.GetModuleHandleW.argtypes = [ctypes.c_wchar_p]
    kernel32.GetModuleHandleW.restype = HINSTANCE
    user32.DefWindowProcW.argtypes = [HWND, ctypes.c_uint, ctypes.c_size_t, ctypes.c_ssize_t]
    user32.DefWindowProcW.restype = LRESULT
    user32.RegisterClassW.argtypes = [ctypes.POINTER(WNDCLASSW)]
    user32.RegisterClassW.restype = ctypes.c_ushort
    user32.CreateWindowExW.argtypes = [ctypes.c_uint, ctypes.c_wchar_p, ctypes.c_wchar_p,
                                       ctypes.c_uint, ctypes.c_int, ctypes.c_int, ctypes.c_int,
                                       ctypes.c_int, HWND, ctypes.c_void_p, HINSTANCE, ctypes.c_void_p]
    user32.CreateWindowExW.restype = HWND
    user32.GetDC.argtypes = [HWND]
    user32.GetDC.restype = HDC
    user32.ReleaseDC.argtypes = [HWND, HDC]
    user32.ReleaseDC.restype = ctypes.c_int
    user32.DestroyWindow.argtypes = [HWND]
    user32.UnregisterClassW.argtypes = [ctypes.c_wchar_p, HINSTANCE]
    user32.UnregisterClassW.restype = ctypes.c_int
    gdi32.ChoosePixelFormat.argtypes = [HDC, ctypes.POINTER(PIXELFORMATDESCRIPTOR)]
    gdi32.ChoosePixelFormat.restype = ctypes.c_int
    gdi32.SetPixelFormat.argtypes = [HDC, ctypes.c_int, ctypes.POINTER(PIXELFORMATDESCRIPTOR)]
    gdi32.SetPixelFormat.restype = ctypes.c_int
    opengl32.wglCreateContext.argtypes = [HDC]
    opengl32.wglCreateContext.restype = HGLRC
    opengl32.wglDeleteContext.argtypes = [HGLRC]
    opengl32.wglDeleteContext.restype = ctypes.c_int
    opengl32.wglMakeCurrent.argtypes = [HDC, HGLRC]
    opengl32.wglMakeCurrent.restype = ctypes.c_int
    opengl32.wglGetProcAddress.argtypes = [ctypes.c_char_p]
    opengl32.wglGetProcAddress.restype = ctypes.c_void_p
    opengl32.glGetString.argtypes = [ctypes.c_uint]
    opengl32.glGetString.restype = ctypes.c_char_p

    class GLContext:
        def __init__(self):
            self.user32 = user32
            self.gdi32 = gdi32
            self.kernel32 = kernel32
            self.opengl32 = opengl32
            self.hinstance = kernel32.GetModuleHandleW(None)
            self.class_name = f"SerenotenyShaderCheck_{os.getpid()}"
            self.proc = WNDPROC(lambda hwnd, msg, wp, lp: user32.DefWindowProcW(hwnd, msg, wp, lp))
            self.hwnd = None
            self.hdc = None
            self.legacy = None
            self.context = None
            self.closed = False

            wc = WNDCLASSW()
            wc.lpfnWndProc = self.proc
            wc.hInstance = self.hinstance
            wc.lpszClassName = self.class_name
            if not user32.RegisterClassW(ctypes.byref(wc)):
                raise UnsupportedGL(f"RegisterClassW failed ({ctypes.get_last_error()})")
            self.hwnd = user32.CreateWindowExW(0, self.class_name, "", 0, 0, 0, 1, 1,
                                               None, None, self.hinstance, None)
            if not self.hwnd:
                self.close()
                raise UnsupportedGL(f"hidden 1x1 window creation failed ({ctypes.get_last_error()})")
            self.hdc = user32.GetDC(self.hwnd)
            if not self.hdc:
                self.close()
                raise UnsupportedGL(f"GetDC failed ({ctypes.get_last_error()})")

            pfd = PIXELFORMATDESCRIPTOR()
            pfd.nSize = ctypes.sizeof(pfd)
            pfd.nVersion = 1
            pfd.dwFlags = PFD_DRAW_TO_WINDOW | PFD_SUPPORT_OPENGL
            pfd.iPixelType = PFD_TYPE_RGBA
            pfd.cColorBits = 32
            pfd.cAlphaBits = 8
            pfd.cDepthBits = 24
            pfd.cStencilBits = 8
            pixel_format = gdi32.ChoosePixelFormat(self.hdc, ctypes.byref(pfd))
            if not pixel_format or not gdi32.SetPixelFormat(self.hdc, pixel_format, ctypes.byref(pfd)):
                self.close()
                raise UnsupportedGL(f"32-bit RGBA / 24-bit depth pixel format unavailable ({ctypes.get_last_error()})")

            self.legacy = opengl32.wglCreateContext(self.hdc)
            if not self.legacy or not opengl32.wglMakeCurrent(self.hdc, self.legacy):
                self.close()
                raise UnsupportedGL("WGL could not create a temporary OpenGL context")

            create_address = opengl32.wglGetProcAddress(b"wglCreateContextAttribsARB")
            if self._valid_proc(create_address):
                CreateContextAttribs = ctypes.WINFUNCTYPE(HGLRC, HDC, HGLRC, ctypes.POINTER(ctypes.c_int))
                create_context = CreateContextAttribs(create_address)
                attrs = (ctypes.c_int * 7)(0x2091, 3, 0x2092, 3, 0x9126, 0x00000001, 0)
                modern = create_context(self.hdc, None, attrs)
                if modern:
                    opengl32.wglMakeCurrent(None, None)
                    self.context = modern
                    if not opengl32.wglMakeCurrent(self.hdc, modern):
                        self.close()
                        raise UnsupportedGL("WGL could not activate an OpenGL 3.3 context")

            version = self.string(GL_VERSION)
            match = re.match(r"(\d+)\.(\d+)", version)
            if not match or tuple(map(int, match.groups())) < (3, 3):
                self.close()
                raise UnsupportedGL(f"OpenGL 3.3 unavailable (driver reports {version or 'no version'})")
            self.version = version
            self.vendor = self.string(GL_VENDOR)
            self.renderer = self.string(GL_RENDERER)
            self.functions = self.load_gl_functions()

        @staticmethod
        def _valid_proc(address):
            return bool(address) and int(address) not in (1, 2, 3, ctypes.c_void_p(-1).value)

        def string(self, name):
            value = opengl32.glGetString(name)
            return value.decode("ascii", errors="replace") if value else ""

        def load_gl_functions(self):
            signatures = {
                "glCreateShader": (ctypes.c_uint, [ctypes.c_uint]),
                "glShaderSource": (None, [ctypes.c_uint, ctypes.c_int, ctypes.POINTER(ctypes.c_char_p), ctypes.POINTER(ctypes.c_int)]),
                "glCompileShader": (None, [ctypes.c_uint]),
                "glGetShaderiv": (None, [ctypes.c_uint, ctypes.c_uint, ctypes.POINTER(ctypes.c_int)]),
                "glGetShaderInfoLog": (None, [ctypes.c_uint, ctypes.c_int, ctypes.POINTER(ctypes.c_int), ctypes.c_char_p]),
                "glDeleteShader": (None, [ctypes.c_uint]),
                "glCreateProgram": (ctypes.c_uint, []),
                "glAttachShader": (None, [ctypes.c_uint, ctypes.c_uint]),
                "glLinkProgram": (None, [ctypes.c_uint]),
                "glGetProgramiv": (None, [ctypes.c_uint, ctypes.c_uint, ctypes.POINTER(ctypes.c_int)]),
                "glGetProgramInfoLog": (None, [ctypes.c_uint, ctypes.c_int, ctypes.POINTER(ctypes.c_int), ctypes.c_char_p]),
                "glDeleteProgram": (None, [ctypes.c_uint]),
            }
            result = {}
            for name, (restype, argtypes) in signatures.items():
                address = opengl32.wglGetProcAddress(name.encode("ascii"))
                if not self._valid_proc(address):
                    raise UnsupportedGL(f"OpenGL entry point {name} is unavailable")
                function_type = ctypes.WINFUNCTYPE(restype, *argtypes)
                result[name] = function_type(address)
            return result

        def close(self):
            if self.closed:
                return
            self.closed = True
            if self.context:
                opengl32.wglMakeCurrent(None, None)
                opengl32.wglDeleteContext(self.context)
                self.context = None
            if self.legacy:
                opengl32.wglMakeCurrent(None, None)
                opengl32.wglDeleteContext(self.legacy)
                self.legacy = None
            if self.hwnd and self.hdc:
                user32.ReleaseDC(self.hwnd, self.hdc)
                self.hdc = None
            if self.hwnd:
                user32.DestroyWindow(self.hwnd)
                self.hwnd = None
            user32.UnregisterClassW(self.class_name, self.hinstance)

    instance = GLContext.__new__(GLContext)
    try:
        GLContext.__init__(instance)
        return instance
    except Exception:
        instance.close()
        raise


class ShaderCompiler:
    def __init__(self, context):
        self.gl = context.functions
        self.shaders: set[int] = set()
        self.programs: set[int] = set()

    def _log(self, object_id: int, is_program: bool) -> str:
        get_iv = self.gl["glGetProgramiv" if is_program else "glGetShaderiv"]
        get_log = self.gl["glGetProgramInfoLog" if is_program else "glGetShaderInfoLog"]
        length = ctypes.c_int()
        get_iv(object_id, GL_INFO_LOG_LENGTH, ctypes.byref(length))
        if length.value <= 1:
            return ""
        buffer = ctypes.create_string_buffer(min(length.value, 65536))
        written = ctypes.c_int()
        get_log(object_id, len(buffer), ctypes.byref(written), buffer)
        result = buffer.raw[:written.value].decode("utf-8", errors="replace").strip()
        return result if len(result) <= 4000 else result[:4000] + "\n... shader log truncated ..."

    def compile(self, shader_type: int, source: str, label: str) -> int:
        shader = self.gl["glCreateShader"](shader_type)
        if not shader:
            raise ShaderCheckError(f"{label}: glCreateShader failed")
        self.shaders.add(shader)
        encoded = source.encode("utf-8")
        source_pointer = ctypes.c_char_p(encoded)
        source_array = (ctypes.c_char_p * 1)(source_pointer)
        length_array = (ctypes.c_int * 1)(len(encoded))
        self.gl["glShaderSource"](shader, 1, source_array, length_array)
        self.gl["glCompileShader"](shader)
        status = ctypes.c_int()
        self.gl["glGetShaderiv"](shader, GL_COMPILE_STATUS, ctypes.byref(status))
        if not status.value:
            raise ShaderCheckError(f"{label}: compile failed\n{self._log(shader, False)}")
        return shader

    def check_program(self, label: str, vertex_source: str, fragment_source: str) -> None:
        validate_interpolation_interface(label, vertex_source, fragment_source)
        vertex = self.compile(GL_VERTEX_SHADER, vertex_source, f"{label} vertex")
        fragment = self.compile(GL_FRAGMENT_SHADER, fragment_source, f"{label} fragment")
        program = self.gl["glCreateProgram"]()
        if not program:
            raise ShaderCheckError(f"{label}: glCreateProgram failed")
        self.programs.add(program)
        self.gl["glAttachShader"](program, vertex)
        self.gl["glAttachShader"](program, fragment)
        self.gl["glLinkProgram"](program)
        status = ctypes.c_int()
        self.gl["glGetProgramiv"](program, GL_LINK_STATUS, ctypes.byref(status))
        if not status.value:
            raise ShaderCheckError(f"{label}: link failed\n{self._log(program, True)}")
        self.gl["glDeleteProgram"](program)
        self.programs.remove(program)
        self.gl["glDeleteShader"](vertex)
        self.shaders.remove(vertex)
        self.gl["glDeleteShader"](fragment)
        self.shaders.remove(fragment)

    def close(self):
        for program in self.programs:
            self.gl["glDeleteProgram"](program)
        for shader in self.shaders:
            self.gl["glDeleteShader"](shader)
        self.programs.clear()
        self.shaders.clear()


def read_shader(path: Path, label: str, resolver: IncludeResolver) -> str:
    if not path.is_file():
        raise ShaderCheckError(f"missing shader: {path}")
    return resolver.expand(path.read_text(encoding="utf-8"), label)


def read_vanilla_shader(source_root: Path, jar: Path, relative: str, resolver: IncludeResolver) -> str:
    override = source_root / "assets" / "minecraft" / relative
    if override.is_file():
        return read_shader(override, f"resource:{relative}", resolver)
    try:
        with zipfile.ZipFile(jar) as archive:
            source = archive.read(f"assets/minecraft/{relative}").decode("utf-8")
    except (OSError, KeyError, UnicodeDecodeError, zipfile.BadZipFile) as exc:
        raise ShaderCheckError(f"cannot read vanilla shader {relative} from {jar}: {exc}") from exc
    return resolver.expand(source, f"minecraft:{relative}")


def read_minecraft_shader(source_root: Path, jar: Path, relative: str, resolver: IncludeResolver) -> str:
    """Prefer a project override, but fall back to the cached client shader for any missing stage."""
    return read_vanilla_shader(source_root, jar, relative, resolver)


def shader_defines(*names: str) -> tuple[str, ...]:
    definitions = list(names)
    if any(name.startswith("OIT_") for name in definitions) and "OIT" not in definitions:
        definitions.insert(0, "OIT")
    if "OIT" in definitions:
        definitions.extend(("OIT_COEFF_COUNT 8", "OIT_COEFF_ATTACHMENT_COUNT 2", "OIT_WAVELET_RANK 3"))
    return tuple("ALPHA_CUTOUT 0.1" if name == "ALPHA_CUTOUT" else name for name in definitions)


def build_jobs(source_root: Path, jar: Path, resolver: IncludeResolver):
    assets = source_root / "assets"
    entity_vertex = read_minecraft_shader(source_root, jar, "shaders/core/entity.vsh", resolver)
    entity_fragment = read_minecraft_shader(source_root, jar, "shaders/core/entity.fsh", resolver)
    item_fragment = read_minecraft_shader(source_root, jar, "shaders/core/item.fsh", resolver)
    outline_vertex = read_minecraft_shader(source_root, jar, "shaders/core/rendertype_outline.vsh", resolver)
    outline_fragment = read_minecraft_shader(source_root, jar, "shaders/core/rendertype_outline.fsh", resolver)
    item_vertex = read_minecraft_shader(source_root, jar, "shaders/core/item.vsh", resolver)
    screen_vertex = read_minecraft_shader(source_root, jar, "shaders/core/screenquad.vsh", resolver)
    # Minecraft's cross-backend shader uses the Vulkan-style spelling in GLSL source.
    # Native desktop OpenGL 3.3 names the same builtin gl_VertexID.
    screen_vertex = screen_vertex.replace("gl_VertexIndex", "gl_VertexID")

    jobs = []
    entity_variants = (
        (), ("ALPHA_CUTOUT",), ("GLINT",), ("EMISSIVE",), ("NO_OVERLAY",),
        ("NO_CARDINAL_LIGHTING",), ("PER_FACE_LIGHTING",), ("OIT",), ("OIT_ALPHA_ONLY",),
        ("GLINT", "EMISSIVE"), ("GLINT", "PER_FACE_LIGHTING"),
        ("NO_OVERLAY", "GLINT"), ("PER_FACE_LIGHTING", "OIT_ALPHA_ONLY"),
        ("PER_FACE_LIGHTING", "NO_CARDINAL_LIGHTING"),
        ("NO_CARDINAL_LIGHTING", "OIT_ALPHA_ONLY"), ("EMISSIVE", "OIT_ALPHA_ONLY"),
        ("APPLY_TEXTURE_MATRIX",), ("OIT_ACCUMULATE",), ("OIT_ADDITIVE",),
        ("OIT_ALPHA_ONLY", "OIT_TRANSMITTANCE"), ("OIT_ALPHA_ONLY", "OIT_DEPTH_BOUNDS"),
        ("DISSOLVE",), ("DISSOLVE", "GLINT"),
    )
    for variant in entity_variants:
        suffix = "+".join(variant) if variant else "default"
        defines = shader_defines(*variant)
        jobs.append((f"entity [{suffix}]", with_defines(entity_vertex, defines),
                     with_defines(entity_fragment, defines)))

    item_variants = (
        (), ("ALPHA_CUTOUT",), ("GLINT",), ("GLINT", "GLINT_SPECIAL"),
        ("OIT",), ("OIT_ALPHA_ONLY",), ("GLINT", "OIT_ALPHA_ONLY"),
        ("OIT_ACCUMULATE",), ("OIT_ADDITIVE",),
        ("OIT_ALPHA_ONLY", "OIT_TRANSMITTANCE"), ("OIT_ALPHA_ONLY", "OIT_DEPTH_BOUNDS"),
    )
    for variant in item_variants:
        suffix = "+".join(variant) if variant else "default"
        defines = shader_defines(*variant)
        jobs.append((f"item [{suffix}]", with_defines(item_vertex, defines),
                     with_defines(item_fragment, defines)))

    for variant in ((), ("ALPHA_CUTOUT",)):
        suffix = "+".join(variant) if variant else "default"
        defines = shader_defines(*variant)
        jobs.append((f"outline [{suffix}]", with_defines(outline_vertex, defines),
                     with_defines(outline_fragment, defines)))

    post_shaders = sorted(assets.glob("*/shaders/post/*.fsh"))
    if not post_shaders:
        raise ShaderCheckError(f"no custom post-processing fragment shaders found under {assets}")
    for path in post_shaders:
        rel = path.relative_to(assets).as_posix()
        fragment = read_shader(path, rel, resolver)
        jobs.append((f"fullscreen [{rel}]", screen_vertex, fragment))
    return jobs


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    project_root = Path(__file__).resolve().parents[1]
    parser.add_argument("--source-root", type=Path, default=project_root / "src/main/resources",
                        help="resource root (default: project src/main/resources)")
    parser.add_argument("--minecraft-jar", type=Path,
                        default=Path.home() / ".gradle/caches/fabric-loom/26.3/minecraft-client.jar",
                        help="cached Minecraft client jar used for vanilla shaders and include fallback")
    args = parser.parse_args()

    source_root = args.source_root.resolve()
    jar = args.minecraft_jar.resolve()
    if not source_root.is_dir():
        print(f"ERROR: resource root not found: {source_root}", file=sys.stderr)
        return 1
    if not jar.is_file():
        print(f"ERROR: Minecraft client jar not found: {jar}", file=sys.stderr)
        return 1

    context = None
    compiler = None
    try:
        check_interpolation_regression()
        resolver = IncludeResolver(source_root, jar)
        jobs = build_jobs(source_root, jar, resolver)
        context = create_gl_context()
        compiler = ShaderCompiler(context)
        print(f"OpenGL {context.version} | {context.vendor} | {context.renderer}")
        for label, vertex, fragment in jobs:
            compiler.check_program(label, vertex, fragment)
        print(f"PASS: {len(jobs)} GLSL program variants compiled and linked")
        return 0
    except UnsupportedGL as exc:
        print(f"UNSUPPORTED: {exc}", file=sys.stderr)
        return 2
    except (ShaderCheckError, OSError, zipfile.BadZipFile) as exc:
        print(f"FAIL: {exc}", file=sys.stderr)
        return 1
    finally:
        if compiler is not None:
            compiler.close()
        if context is not None:
            context.close()


if __name__ == "__main__":
    raise SystemExit(main())
