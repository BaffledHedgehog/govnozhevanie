#!/usr/bin/env python3
"""Compile and link the project's Minecraft GLSL with a hidden native WGL context."""

from __future__ import annotations

import argparse
import ctypes
import json
import os
import re
import struct
import sys
import zipfile
from pathlib import Path


GL_VERTEX_SHADER = 0x8B31
GL_FRAGMENT_SHADER = 0x8B30
GL_COMPILE_STATUS = 0x8B81
GL_LINK_STATUS = 0x8B82
GL_INFO_LOG_LENGTH = 0x8B84
GL_TRIANGLES = 0x0004
GL_RGBA = 0x1908
GL_UNSIGNED_BYTE = 0x1401
GL_DITHER = 0x0BD0
GL_FRAMEBUFFER = 0x8D40
GL_COLOR_ATTACHMENT0 = 0x8CE0
GL_COLOR_BUFFER_BIT = 0x00004000
GL_FRAMEBUFFER_COMPLETE = 0x8CD5
GL_TEXTURE_2D = 0x0DE1
GL_TEXTURE0 = 0x84C0
GL_UNIFORM_BUFFER = 0x8A11
GL_STATIC_DRAW = 0x88E4
GL_TEXTURE_MIN_FILTER = 0x2801
GL_TEXTURE_MAG_FILTER = 0x2800
GL_NEAREST = 0x2600
GL_RGBA8 = 0x8058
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
    def __init__(self, resource_root: Path, minecraft_jar: Path, dependency_jars: tuple[Path, ...] = ()):
        self.resource_root = resource_root
        self.minecraft_jar = minecraft_jar
        self.dependency_jars = dependency_jars

    def load(self, namespace: str, resource_path: str, *, direct: bool = False) -> str:
        rel = Path("assets") / namespace / "shaders"
        if not direct:
            rel /= "include"
        rel /= Path(resource_path)
        if rel.is_absolute() or ".." in rel.parts:
            raise ShaderCheckError(f"unsafe shader include path: {namespace}:{resource_path}")
        override = self.resource_root / rel
        if override.is_file():
            return override.read_text(encoding="utf-8")
        member = rel.as_posix()
        for jar in (*self.dependency_jars, self.minecraft_jar):
            try:
                with zipfile.ZipFile(jar) as archive:
                    return archive.read(member).decode("utf-8")
            except KeyError:
                continue
        raise ShaderCheckError(f"cannot resolve include <{namespace}:{resource_path}>")

    def expand(self, source: str, label: str, stack: tuple[str, ...] = ()) -> str:
        lines: list[str] = []
        include_re = re.compile(r"^\s*#(include|import)\s*<([a-z0-9_.-]+):([^>]+)>\s*$")
        for line_number, line in enumerate(source.splitlines(), 1):
            match = include_re.match(line)
            if not match:
                if "#include" in line:
                    raise ShaderCheckError(f"unsupported include directive in {label}:{line_number}: {line.strip()}")
                lines.append(line)
                continue
            directive, namespace, resource_path = match.groups()
            key = f"{namespace}:{resource_path}"
            if key in stack:
                chain = " -> ".join((*stack, key))
                raise ShaderCheckError(f"cyclic shader include: {chain}")
            included = self.load(namespace, resource_path, direct=directive == "import")
            lines.append(f"// begin {directive} <{key}> from {label}:{line_number}")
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
                "glUseProgram": (None, [ctypes.c_uint]),
                "glGetUniformLocation": (ctypes.c_int, [ctypes.c_uint, ctypes.c_char_p]),
                "glUniform1f": (None, [ctypes.c_int, ctypes.c_float]),
                "glUniform1i": (None, [ctypes.c_int, ctypes.c_int]),
                "glUniform2i": (None, [ctypes.c_int, ctypes.c_int, ctypes.c_int]),
                "glUniform3f": (None, [ctypes.c_int, ctypes.c_float, ctypes.c_float, ctypes.c_float]),
                "glUniform4f": (None, [ctypes.c_int, ctypes.c_float, ctypes.c_float, ctypes.c_float,
                                       ctypes.c_float]),
                "glUniform2f": (None, [ctypes.c_int, ctypes.c_float, ctypes.c_float]),
                "glUniformMatrix4fv": (None, [ctypes.c_int, ctypes.c_int, ctypes.c_ubyte,
                                              ctypes.POINTER(ctypes.c_float)]),
                "glGetUniformBlockIndex": (ctypes.c_uint, [ctypes.c_uint, ctypes.c_char_p]),
                "glUniformBlockBinding": (None, [ctypes.c_uint, ctypes.c_uint, ctypes.c_uint]),
                "glGetUniformIndices": (None, [ctypes.c_uint, ctypes.c_int, ctypes.POINTER(ctypes.c_char_p),
                                               ctypes.POINTER(ctypes.c_uint)]),
                "glGetActiveUniformsiv": (None, [ctypes.c_uint, ctypes.c_int, ctypes.POINTER(ctypes.c_uint),
                                                  ctypes.c_uint, ctypes.POINTER(ctypes.c_int)]),
                "glGenBuffers": (None, [ctypes.c_int, ctypes.POINTER(ctypes.c_uint)]),
                "glBindBuffer": (None, [ctypes.c_uint, ctypes.c_uint]),
                "glBufferData": (None, [ctypes.c_uint, ctypes.c_ssize_t, ctypes.c_void_p, ctypes.c_uint]),
                "glBindBufferBase": (None, [ctypes.c_uint, ctypes.c_uint, ctypes.c_uint]),
                "glDeleteBuffers": (None, [ctypes.c_int, ctypes.POINTER(ctypes.c_uint)]),
                "glVertexAttrib4f": (None, [ctypes.c_uint, ctypes.c_float, ctypes.c_float,
                                             ctypes.c_float, ctypes.c_float]),
                "glDrawArrays": (None, [ctypes.c_uint, ctypes.c_int, ctypes.c_int]),
                "glReadPixels": (None, [ctypes.c_int, ctypes.c_int, ctypes.c_int, ctypes.c_int,
                                         ctypes.c_uint, ctypes.c_uint, ctypes.c_void_p]),
                "glReadBuffer": (None, [ctypes.c_uint]),
                "glViewport": (None, [ctypes.c_int, ctypes.c_int, ctypes.c_int, ctypes.c_int]),
                "glDisable": (None, [ctypes.c_uint]),
                "glClearColor": (None, [ctypes.c_float, ctypes.c_float, ctypes.c_float, ctypes.c_float]),
                "glClear": (None, [ctypes.c_uint]),
                "glGenVertexArrays": (None, [ctypes.c_int, ctypes.POINTER(ctypes.c_uint)]),
                "glBindVertexArray": (None, [ctypes.c_uint]),
                "glDeleteVertexArrays": (None, [ctypes.c_int, ctypes.POINTER(ctypes.c_uint)]),
                "glGenFramebuffers": (None, [ctypes.c_int, ctypes.POINTER(ctypes.c_uint)]),
                "glBindFramebuffer": (None, [ctypes.c_uint, ctypes.c_uint]),
                "glFramebufferTexture2D": (None, [ctypes.c_uint, ctypes.c_uint, ctypes.c_uint,
                                                  ctypes.c_uint, ctypes.c_int]),
                "glCheckFramebufferStatus": (ctypes.c_uint, [ctypes.c_uint]),
                "glDeleteFramebuffers": (None, [ctypes.c_int, ctypes.POINTER(ctypes.c_uint)]),
                "glGenTextures": (None, [ctypes.c_int, ctypes.POINTER(ctypes.c_uint)]),
                "glBindTexture": (None, [ctypes.c_uint, ctypes.c_uint]),
                "glTexImage2D": (None, [ctypes.c_uint, ctypes.c_int, ctypes.c_int, ctypes.c_int,
                                        ctypes.c_int, ctypes.c_int, ctypes.c_uint, ctypes.c_uint,
                                        ctypes.c_void_p]),
                "glActiveTexture": (None, [ctypes.c_uint]),
                "glTexParameteri": (None, [ctypes.c_uint, ctypes.c_uint, ctypes.c_int]),
                "glDeleteTextures": (None, [ctypes.c_int, ctypes.POINTER(ctypes.c_uint)]),
            }
            result = {}
            for name, (restype, argtypes) in signatures.items():
                address = opengl32.wglGetProcAddress(name.encode("ascii"))
                if not self._valid_proc(address):
                    native_function = getattr(opengl32, name, None)
                    if native_function is None:
                        raise UnsupportedGL(f"OpenGL entry point {name} is unavailable")
                    native_function.restype = restype
                    native_function.argtypes = argtypes
                    result[name] = native_function
                else:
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

    def check_program(self, label: str, vertex_source: str, fragment_source: str,
                      keep: bool = False) -> int:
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
        self.gl["glDeleteShader"](vertex)
        self.shaders.remove(vertex)
        self.gl["glDeleteShader"](fragment)
        self.shaders.remove(fragment)
        if not keep:
            self.gl["glDeleteProgram"](program)
            self.programs.remove(program)
            return 0
        return program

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
    outline_vertex = outline_vertex.replace("gl_VertexIndex", "gl_VertexID")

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

    terrain_vertex = read_minecraft_shader(source_root, jar, "shaders/core/terrain.vsh", resolver)
    terrain_fragment = read_minecraft_shader(source_root, jar, "shaders/core/terrain.fsh", resolver)
    for variant in ((), ("ALPHA_CUTOUT",), ("OIT",), ("OIT_ALPHA_ONLY",)):
        suffix = "+".join(variant) if variant else "default"
        defines = shader_defines(*variant)
        jobs.append((f"terrain [{suffix}]", with_defines(terrain_vertex, defines),
                     with_defines(terrain_fragment, defines)))

    post_shaders = sorted(assets.glob("*/shaders/post/*.fsh"))
    if not post_shaders:
        raise ShaderCheckError(f"no custom post-processing fragment shaders found under {assets}")
    for path in post_shaders:
        rel = path.relative_to(assets).as_posix()
        fragment = read_shader(path, rel, resolver)
        jobs.append((f"fullscreen [{rel}]", screen_vertex, fragment))
    return jobs


def build_sodium_jobs(source_root: Path, minecraft_jar: Path, sodium_jar: Path):
    """Use each real release's includes and pipeline defines, without replacing its UBO layout."""
    with zipfile.ZipFile(sodium_jar) as archive:
        version = json.loads(archive.read("fabric.mod.json"))["version"]
        renderer = archive.read("net/caffeinemc/mods/sodium/client/render/chunk/ShaderChunkRenderer.class")
        legacy = b"USE_VERTEX_COMPRESSION" in renderer
    resolver = IncludeResolver(source_root, minecraft_jar, (sodium_jar,))
    base = source_root / "assets/sodium/shaders/blocks/block_layer_opaque"
    vertex = read_shader(base.with_suffix(".vsh"), "Sodium terrain vertex", resolver)
    fragment = read_shader(base.with_suffix(".fsh"), "Sodium terrain fragment", resolver)
    modes = (("USE_VERTEX_COMPRESSION", "USE_FOG"),) if legacy else ((), ("USE_SPHERICAL_FOG",))
    jobs = []
    for mode in modes:
        for variant in ((), ("ALPHA_CUTOUT 0.5",), ("ALPHA_CUTOUT 0.01",), ("OIT",),
                        ("OIT_ACCUMULATE",), ("OIT_ADDITIVE",), ("OIT_ALPHA_ONLY",),
                        ("OIT_ALPHA_ONLY", "OIT_TRANSMITTANCE"), ("OIT_ALPHA_ONLY", "OIT_DEPTH_BOUNDS")):
            defines = shader_defines(*mode, *variant)
            label = f"Sodium {version} [{' '.join(mode + variant) or 'default'}]"
            jobs.append((label, with_defines(vertex, defines), with_defines(fragment, defines)))
    return jobs


def build_nvidium_jobs(source_root: Path, minecraft_jar: Path, nvidium_jar: Path,
                       sodium_jar: Path):
    """Compile the resource-pack adapter against the selected installed mod shaders."""
    try:
        with zipfile.ZipFile(nvidium_jar) as archive:
            nvidium_version = json.loads(archive.read("fabric.mod.json"))["version"]
        with zipfile.ZipFile(sodium_jar) as archive:
            sodium_version = json.loads(archive.read("fabric.mod.json"))["version"]
    except (KeyError, UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise ShaderCheckError(f"cannot read Nvidium/Sodium mod metadata: {exc}") from exc

    resolver = IncludeResolver(source_root, minecraft_jar, (nvidium_jar, sodium_jar))
    fragment_path = source_root / "assets/nvidium/shaders/terrain/frag.frag"
    fragment = read_shader(fragment_path, "Nvidium terrain fragment adapter", resolver)
    jobs = []
    oit_jobs = []
    oit_variants = ((), ("OIT_ACCUMULATE",), ("OIT_ALPHA_ONLY",))
    for sodium_format in (False, True):
        for fog in (False, True):
            for barycentric in (False, True):
                for cutout in (False, True):
                    for oit in oit_variants:
                        # ShaderLoader.parse injects this constant in addition to config flags.
                        defines = ["TEXTURE_MAX_SCALE 32768"]
                        if sodium_format:
                            defines.append("USE_SODIUM_VERTEX_FORMAT")
                        if fog:
                            defines.append("RENDER_FOG")
                        if barycentric:
                            defines.append("USE_NV_FRAGMENT_SHADER_BARYCENTRIC")
                        if cutout:
                            defines.append("ALPHA_CUTOUT")
                        defines.extend(oit)
                        defines = shader_defines(*defines)
                        suffix = " ".join(defines) or "default"
                        vertex = """#version 460
                        #ifdef RENDER_FOG
                        layout(location = 1) out Interpolants { vec2 v_FragDistance; vec2 uv; vec3 v_colour; } OUT;
                        #else
                        layout(location = 1) out Interpolants { vec2 uv; vec3 v_colour; } OUT;
                        #endif
                        void main() {
                            vec2 p = gl_VertexID == 0 ? vec2(-1.0, -1.0) : gl_VertexID == 1 ? vec2(3.0, -1.0) : vec2(-1.0, 3.0);
                            gl_Position = vec4(p, 0.0, 1.0);
                        }
                        """
                        job = (f"Nvidium {nvidium_version} / Sodium {sodium_version} [{suffix}]",
                               with_defines(vertex, defines), with_defines(fragment, defines))
                        if oit:
                            oit_jobs.append(job)
                        else:
                            jobs.append(job)
    # Keep native OIT include failures last so non-OIT adapter variants still compile.
    return jobs + oit_jobs


def check_phase_history_readback(context, compiler: ShaderCompiler, resolver: IncludeResolver) -> None:
    """Exercise the real shared GLSL state helpers through a 1x1 RGBA8 framebuffer."""
    include = resolver.expand(
        "#include <govnoshevanie2:phase_history.glsl>", "phase helper readback"
    )
    vertex = """#version 330
    void main() {
        vec2 p = gl_VertexID == 0 ? vec2(-1.0, -1.0) :
                 gl_VertexID == 1 ? vec2(3.0, -1.0) : vec2(-1.0, 3.0);
        gl_Position = vec4(p, 0.0, 1.0);
    }
    """
    fragment = """#version 330
    uniform float TestGameTime;
    #define GameTime TestGameTime
    """ + include + """
    uniform int TestMode;
    uniform vec4 Held;
    uniform vec3 Current;
    uniform ivec2 Pixel;
    uniform float Epsilon;
    uniform float UpdateChance;
    uniform vec4 Age;
    layout(location = 0) out vec4 fragColor;
    void main() {
        if (TestMode == 0) {
            fragColor = phase_history_update(Held, Current, Pixel, Epsilon, UpdateChance);
        } else if (TestMode == 1) {
            uint stamp = phase_clock_stamp();
            fragColor = vec4(float(stamp & 255u), float((stamp >> 8u) & 255u),
                float((stamp >> 16u) & 255u), 255.0) / 255.0;
        } else if (TestMode == 2) {
            float seconds = phase_age_seconds(Age);
            fragColor = vec4(seconds / 8.0, 0.0, 0.0, 1.0);
        } else {
            fragColor = vec4(phase_screen_opacity(Age), 0.0, 0.0, 1.0);
        }
    }
    """
    program = compiler.check_program("phase helper GPU readback", vertex, fragment, keep=True)
    gl = context.functions
    vao = ctypes.c_uint()
    framebuffer = ctypes.c_uint()
    texture = ctypes.c_uint()
    gl["glGenVertexArrays"](1, ctypes.byref(vao))
    if not vao.value:
        raise UnsupportedGL("OpenGL could not allocate a VAO for phase helper readback")
    gl["glGenFramebuffers"](1, ctypes.byref(framebuffer))
    gl["glGenTextures"](1, ctypes.byref(texture))
    if not framebuffer.value or not texture.value:
        raise UnsupportedGL("OpenGL could not allocate the phase helper readback framebuffer")
    try:
        gl["glBindVertexArray"](vao.value)
        gl["glBindFramebuffer"](GL_FRAMEBUFFER, framebuffer.value)
        gl["glBindTexture"](GL_TEXTURE_2D, texture.value)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 1, 1, 0, GL_RGBA,
                           GL_UNSIGNED_BYTE, None)
        gl["glFramebufferTexture2D"](GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0,
                                      GL_TEXTURE_2D, texture.value, 0)
        status = gl["glCheckFramebufferStatus"](GL_FRAMEBUFFER)
        if status != GL_FRAMEBUFFER_COMPLETE:
            raise UnsupportedGL(f"RGBA8 1x1 test framebuffer is incomplete (0x{status:04x})")
        gl["glViewport"](0, 0, 1, 1)
        gl["glDisable"](GL_DITHER)
        gl["glReadBuffer"](GL_COLOR_ATTACHMENT0)
        gl["glUseProgram"](program)

        def uniform(name: str) -> int:
            location = gl["glGetUniformLocation"](program, name.encode("ascii"))
            if location < 0:
                raise ShaderCheckError(f"phase helper readback: missing uniform {name}")
            return location

        locations = {name: uniform(name) for name in (
            "TestMode", "TestGameTime", "Held", "Current",
            "Pixel", "Epsilon", "UpdateChance", "Age",
        )}

        def draw(mode: int, game_time: float, held=(0.0, 0.0, 0.0, 0.0),
                 current=(0.0, 0.0, 0.0), chance=0.0,
                 age=(0.0, 0.0, 0.0, 0.0)) -> tuple[float, ...]:
            gl["glUniform1i"](locations["TestMode"], mode)
            gl["glUniform1f"](locations["TestGameTime"], game_time)
            gl["glUniform4f"](locations["Held"], *held)
            gl["glUniform4f"](locations["Age"], *age)
            gl["glUniform2i"](locations["Pixel"], 0, 0)
            gl["glUniform1f"](locations["Epsilon"], 1.0 / 255.0)
            gl["glUniform1f"](locations["UpdateChance"], chance)
            gl["glUniform3f"](locations["Current"], *current)
            gl["glDrawArrays"](GL_TRIANGLES, 0, 3)
            pixel = (ctypes.c_ubyte * 4)()
            gl["glReadPixels"](0, 0, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel)
            return tuple(component / 255.0 for component in pixel)

        def expect(condition: bool, detail: str) -> None:
            if not condition:
                raise ShaderCheckError(f"phase helper GPU readback failed: {detail}")

        time0 = 100.0 / 24000.0
        initial = draw(0, time0, current=(0.2, 0.4, 0.6))
        expect(initial[3] > 0.99 and max(abs(initial[i] - (0.2, 0.4, 0.6)[i])
               for i in range(3)) <= 1.0 / 255.0,
               f"uninitialized pixel captures current color (read {initial})")
        unchanged = draw(0, time0 + 1.0 / 24000.0, held=initial,
                         current=(0.2, 0.4, 0.6), chance=1.0)
        expect(unchanged[3] > 0.99 and unchanged[:3] == initial[:3],
               "unchanged live pixel retains its frozen color")
        released = draw(0, time0 + 2.0 / 24000.0, held=initial,
                        current=(0.8, 0.3, 0.1), chance=1.0)
        expect(0.49 <= released[3] <= 0.51 and
               max(abs(released[i] - (0.8, 0.3, 0.1)[i]) for i in range(3)) <= 1.0 / 255.0,
               "eligible color change permanently releases to live color")
        live_next = draw(0, time0 + 3.0 / 24000.0, held=released,
                         current=(0.1, 0.7, 0.9), chance=1.0)
        expect(0.49 <= live_next[3] <= 0.51 and
               max(abs(live_next[i] - (0.1, 0.7, 0.9)[i]) for i in range(3)) <= 1.0 / 255.0,
               "released pixel remains live on later color changes")
        retained = draw(0, time0 + 4.0 / 24000.0, held=initial,
                        current=(0.8, 0.3, 0.1), chance=0.0)
        expect(retained[3] > 0.99 and retained[:3] == initial[:3],
               "zero random chance retains the frozen pixel")

        packed = draw(1, time0)
        age = (packed[0], packed[1], packed[2], 1.0)
        age_now = draw(2, time0, age=age)[0] * 8.0
        expect(age_now <= 1.0 / 255.0, "clock age starts at zero")
        opacity0 = draw(3, time0, age=age)[0]
        opacity_warmup = draw(3, time0 + 7.0 / 24000.0, age=age)[0]
        opacity_mid = draw(3, time0 + 40.0 / 24000.0, age=age)[0]
        opacity_end = draw(3, time0 + 82.0 / 24000.0, age=age)[0]
        age_mid = draw(2, time0 + 40.0 / 24000.0, age=age)[0] * 8.0
        expect(opacity0 >= 0.99, "screen opacity starts at one")
        expect(0.90 <= opacity_warmup <= 1.0, "fade is held through the 0.35 second warmup")
        expect(0.0 < opacity_mid < opacity_warmup, "screen opacity decreases smoothly mid-fade")
        expect(opacity_end <= 1.0 / 255.0, "screen opacity reaches zero by 4.1 seconds")
        expect(abs(age_mid - 2.0) <= 0.08, "packed timestamp preserves sub-tick elapsed seconds")
        print("PASS: phase history and clock helpers passed 1x1 GPU readback cases")
    finally:
        gl["glUseProgram"](0)
        gl["glBindVertexArray"](0)
        gl["glBindFramebuffer"](GL_FRAMEBUFFER, 0)
        gl["glDeleteVertexArrays"](1, ctypes.byref(vao))
        gl["glDeleteFramebuffers"](1, ctypes.byref(framebuffer))
        gl["glDeleteTextures"](1, ctypes.byref(texture))


def check_scope_control_raster(context, compiler: ShaderCompiler, source_root: Path,
                               jar: Path, resolver: IncludeResolver) -> None:
    """Run the real outline vertex shader and verify its private marker reaches pixel (0, 0)."""
    gl = context.functions
    vertex = read_minecraft_shader(source_root, jar, "shaders/core/rendertype_outline.vsh", resolver)
    vertex = vertex.replace("gl_VertexIndex", "gl_VertexID")
    fragment = read_minecraft_shader(source_root, jar, "shaders/core/rendertype_outline.fsh", resolver)
    program = compiler.check_program("scope control raster readback", vertex, fragment, keep=True)
    vao, framebuffer, texture, sample_texture, uniform_buffer = (ctypes.c_uint() for _ in range(5))
    gl["glGenVertexArrays"](1, ctypes.byref(vao))
    gl["glGenFramebuffers"](1, ctypes.byref(framebuffer))
    gl["glGenTextures"](1, ctypes.byref(texture))
    gl["glGenTextures"](1, ctypes.byref(sample_texture))
    gl["glGenBuffers"](1, ctypes.byref(uniform_buffer))
    if not vao.value or not framebuffer.value or not texture.value or not sample_texture.value or not uniform_buffer.value:
        raise UnsupportedGL("OpenGL could not allocate scope control raster readback objects")
    try:
        gl["glBindVertexArray"](vao.value)
        gl["glBindFramebuffer"](GL_FRAMEBUFFER, framebuffer.value)
        gl["glBindTexture"](GL_TEXTURE_2D, texture.value)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 8, 8, 0, GL_RGBA, GL_UNSIGNED_BYTE, None)
        gl["glFramebufferTexture2D"](GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0,
                                      GL_TEXTURE_2D, texture.value, 0)
        if gl["glCheckFramebufferStatus"](GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE:
            raise UnsupportedGL("scope control raster framebuffer is incomplete")
        gl["glViewport"](0, 0, 8, 8)
        gl["glDisable"](GL_DITHER)
        gl["glActiveTexture"](GL_TEXTURE0)
        gl["glBindTexture"](GL_TEXTURE_2D, sample_texture.value)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        sample_pixel = (ctypes.c_ubyte * 4)(255, 255, 255, 250)
        gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 1, 1, 0, GL_RGBA,
                           GL_UNSIGNED_BYTE, sample_pixel)
        gl["glClearColor"](0.0, 0.0, 0.0, 0.0)
        gl["glClear"](GL_COLOR_BUFFER_BIT)
        gl["glUseProgram"](program)
        sampler = gl["glGetUniformLocation"](program, b"Sampler0")
        gl["glUniform1i"](sampler, 0)
        identity = (ctypes.c_float * 16)(1, 0, 0, 0, 0, 1, 0, 0,
                                          0, 0, 1, 0, 0, 0, 0, 1)
        for name in ("ProjMat", "ModelViewMat"):
            location = gl["glGetUniformLocation"](program, name.encode("ascii"))
            if location >= 0:
                gl["glUniformMatrix4fv"](location, 1, 0, identity)
        block = gl["glGetUniformBlockIndex"](program, b"Globals")
        if block == 0xFFFFFFFF:
            raise ShaderCheckError("scope control raster shader lost its Globals block")
        gl["glUniformBlockBinding"](program, block, 0)
        uniforms = (ctypes.c_float * 32)(*([0.0] * 32))
        screen_size = (ctypes.c_float * 2)(8.0, 8.0)
        screen_size_name = (ctypes.c_char_p * 1)(b"ScreenSize")
        screen_size_index = (ctypes.c_uint * 1)()
        gl["glGetUniformIndices"](program, 1, screen_size_name, screen_size_index)
        if screen_size_index[0] == 0xFFFFFFFF:
            raise ShaderCheckError("scope control Globals.ScreenSize uniform was not found")
        screen_size_offset = ctypes.c_int()
        gl["glGetActiveUniformsiv"](program, 1, screen_size_index, 0x8A3B,
                                    ctypes.byref(screen_size_offset))
        ctypes.memmove(ctypes.byref(uniforms, screen_size_offset.value), screen_size,
                       ctypes.sizeof(screen_size))
        gl["glBindBuffer"](GL_UNIFORM_BUFFER, uniform_buffer.value)
        gl["glBufferData"](GL_UNIFORM_BUFFER, ctypes.sizeof(uniforms),
                            ctypes.cast(uniforms, ctypes.c_void_p), GL_STATIC_DRAW)
        gl["glBindBufferBase"](GL_UNIFORM_BUFFER, 0, uniform_buffer.value)
        gl["glVertexAttrib4f"](1, 17.0 / 255.0, 233.0 / 255.0, 199.0 / 255.0, 1.0)
        gl["glVertexAttrib4f"](0, 0.0, 0.0, 0.0, 1.0)
        gl["glVertexAttrib4f"](2, 0.0, 0.0, 0.0, 1.0)
        gl["glDrawArrays"](GL_TRIANGLES, 0, 6)

        def pixel(x: int, y: int) -> tuple[int, int, int, int]:
            result = (ctypes.c_ubyte * 4)()
            gl["glReadPixels"](x, y, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, result)
            return tuple(result)

        marker = pixel(0, 0)
        clear = pixel(4, 4)
        if marker != (17, 233, 199, 250):
            raise ShaderCheckError(f"scope controller did not rasterize at framebuffer pixel (0, 0): {marker}")
        if clear != (0, 0, 0, 0):
            raise ShaderCheckError(f"scope controller escaped its 2x2 flag square: pixel (4, 4) was {clear}")
        print("PASS: outline vertex shader rasterizes the private scope marker at framebuffer origin")
    finally:
        gl["glUseProgram"](0)
        gl["glBindVertexArray"](0)
        gl["glBindFramebuffer"](GL_FRAMEBUFFER, 0)
        gl["glDeleteVertexArrays"](1, ctypes.byref(vao))
        gl["glDeleteFramebuffers"](1, ctypes.byref(framebuffer))
        gl["glDeleteTextures"](1, ctypes.byref(texture))
        gl["glDeleteTextures"](1, ctypes.byref(sample_texture))
        gl["glDeleteBuffers"](1, ctypes.byref(uniform_buffer))


def check_outline_only_ore_readback(context, compiler: ShaderCompiler, source_root: Path,
                                    jar: Path, resolver: IncludeResolver) -> None:
    """Check the real item and outline fragments against the private pink alpha-250 marker."""
    gl = context.functions
    item_fragment = read_minecraft_shader(source_root, jar, "shaders/core/item.fsh", resolver)
    outline_fragment = read_minecraft_shader(source_root, jar, "shaders/core/rendertype_outline.fsh", resolver)
    item_vertex = """#version 330
    #extension GL_ARB_separate_shader_objects : require
    layout(location = 0) out float sphericalVertexDistance;
    layout(location = 1) out float cylindricalVertexDistance;
    layout(location = 2) out vec4 vertexColor;
    layout(location = 3) out vec4 lightMapColor;
    layout(location = 4) out vec4 overlayColor;
    layout(location = 5) out vec2 texCoord0;
    void main() {
        vec2 p = gl_VertexID == 0 ? vec2(-1.0, -1.0) :
                 gl_VertexID == 1 ? vec2(3.0, -1.0) : vec2(-1.0, 3.0);
        gl_Position = vec4(p, 0.0, 1.0);
        sphericalVertexDistance = 0.0;
        cylindricalVertexDistance = 0.0;
        vertexColor = vec4(1.0, 85.0 / 255.0, 1.0, 1.0);
        lightMapColor = vec4(1.0);
        overlayColor = vec4(0.0, 0.0, 0.0, 1.0);
        texCoord0 = p * 0.5 + 0.5;
    }
    """
    outline_vertex = """#version 330
    #extension GL_ARB_separate_shader_objects : require
    layout(location = 0) out vec4 vertexColor;
    layout(location = 1) out vec2 texCoord0;
    layout(location = 2) out float phaseDistance;
    void main() {
        vec2 p = gl_VertexID == 0 ? vec2(-1.0, -1.0) :
                 gl_VertexID == 1 ? vec2(3.0, -1.0) : vec2(-1.0, 3.0);
        gl_Position = vec4(p, 0.0, 1.0);
        vertexColor = vec4(1.0, 85.0 / 255.0, 1.0, 1.0);
        texCoord0 = p * 0.5 + 0.5;
        phaseDistance = 0.0;
    }
    """
    item_program = compiler.check_program(
        "outline-only ore item readback", item_vertex,
        resolver.expand(item_fragment, "outline-only ore item readback"), keep=True)
    outline_program = compiler.check_program(
        "outline-only ore outline readback", outline_vertex,
        resolver.expand(outline_fragment, "outline-only ore outline readback"), keep=True)
    vao, framebuffer, output_texture, input_texture = (ctypes.c_uint() for _ in range(4))
    transform_buffer, fog_buffer = (ctypes.c_uint() for _ in range(2))
    gl["glGenVertexArrays"](1, ctypes.byref(vao))
    gl["glGenFramebuffers"](1, ctypes.byref(framebuffer))
    gl["glGenTextures"](1, ctypes.byref(output_texture))
    gl["glGenTextures"](1, ctypes.byref(input_texture))
    gl["glGenBuffers"](1, ctypes.byref(transform_buffer))
    gl["glGenBuffers"](1, ctypes.byref(fog_buffer))
    if not all((vao.value, framebuffer.value, output_texture.value, input_texture.value,
                transform_buffer.value, fog_buffer.value)):
        raise UnsupportedGL("OpenGL could not allocate outline-only ore readback objects")
    try:
        gl["glBindVertexArray"](vao.value)
        gl["glBindFramebuffer"](GL_FRAMEBUFFER, framebuffer.value)
        gl["glBindTexture"](GL_TEXTURE_2D, output_texture.value)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 4, 4, 0, GL_RGBA, GL_UNSIGNED_BYTE, None)
        gl["glFramebufferTexture2D"](GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0,
                                      GL_TEXTURE_2D, output_texture.value, 0)
        if gl["glCheckFramebufferStatus"](GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE:
            raise UnsupportedGL("outline-only ore framebuffer is incomplete")

        source_pixels = (ctypes.c_ubyte * (4 * 4 * 4))()
        for x, alpha in ((2, 250), (3, 255)):
            offset = (2 * 4 + x) * 4
            source_pixels[offset:offset + 4] = (255, 255, 255, alpha)
        gl["glActiveTexture"](GL_TEXTURE0)
        gl["glBindTexture"](GL_TEXTURE_2D, input_texture.value)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        gl["glTexParameteri"](GL_TEXTURE_2D, 0x2802, 0x812F)  # CLAMP_TO_EDGE
        gl["glTexParameteri"](GL_TEXTURE_2D, 0x2803, 0x812F)
        gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 4, 4, 0, GL_RGBA,
                           GL_UNSIGNED_BYTE, source_pixels)
        gl["glViewport"](0, 0, 4, 4)
        gl["glDisable"](GL_DITHER)

        # Minecraft's DynamicTransforms std140 layout places ColorModulator after two matrices.
        transforms = (ctypes.c_float * 40)(*([0.0] * 40))
        transforms[32:36] = (1.0, 1.0, 1.0, 1.0)
        gl["glBindBuffer"](GL_UNIFORM_BUFFER, transform_buffer.value)
        gl["glBufferData"](GL_UNIFORM_BUFFER, ctypes.sizeof(transforms), transforms, GL_STATIC_DRAW)
        fog = (ctypes.c_float * 12)(*([0.0] * 12))
        gl["glBindBuffer"](GL_UNIFORM_BUFFER, fog_buffer.value)
        gl["glBufferData"](GL_UNIFORM_BUFFER, ctypes.sizeof(fog), fog, GL_STATIC_DRAW)

        def draw(program: int, *, item: bool) -> tuple[tuple[int, int, int, int], tuple[int, int, int, int]]:
            gl["glBindFramebuffer"](GL_FRAMEBUFFER, framebuffer.value)
            gl["glClearColor"](0.0, 0.0, 0.0, 0.0)
            gl["glClear"](GL_COLOR_BUFFER_BIT)
            gl["glUseProgram"](program)
            dynamic = gl["glGetUniformBlockIndex"](program, b"DynamicTransforms")
            if dynamic == 0xFFFFFFFF:
                raise ShaderCheckError("private ore shader lost its DynamicTransforms block")
            gl["glUniformBlockBinding"](program, dynamic, 0)
            gl["glBindBufferBase"](GL_UNIFORM_BUFFER, 0, transform_buffer.value)
            if item:
                fog_index = gl["glGetUniformBlockIndex"](program, b"Fog")
                if fog_index == 0xFFFFFFFF:
                    raise ShaderCheckError("item shader lost its Fog block")
                gl["glUniformBlockBinding"](program, fog_index, 1)
                gl["glBindBufferBase"](GL_UNIFORM_BUFFER, 1, fog_buffer.value)
            sampler = gl["glGetUniformLocation"](program, b"Sampler0")
            gl["glUniform1i"](sampler, 0)
            gl["glDrawArrays"](GL_TRIANGLES, 0, 3)
            results = []
            for x in (2, 3):
                pixel = (ctypes.c_ubyte * 4)()
                gl["glReadPixels"](x, 2, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel)
                results.append(tuple(pixel))
            return results[0], results[1]

        item_marker, item_ordinary = draw(item_program, item=True)
        if item_marker != (0, 0, 0, 0):
            raise ShaderCheckError(f"alpha-250 private pink item marker was not discarded: {item_marker}")
        if item_ordinary != (255, 85, 255, 255):
            raise ShaderCheckError(f"ordinary alpha-255 pink item changed: {item_ordinary}")

        outline_marker, _ = draw(outline_program, item=False)
        if outline_marker != (255, 85, 255, 255):
            raise ShaderCheckError(f"alpha-250 private pink outline marker did not produce its mask: {outline_marker}")
        # The adapted academy sphere has its own exact RGBA material and translucency.
        warning_offset = (2 * 4 + 2) * 4
        source_pixels[warning_offset:warning_offset + 4] = (255, 142, 50, 249)
        gl["glBindTexture"](GL_TEXTURE_2D, input_texture.value)
        gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 4, 4, 0, GL_RGBA, GL_UNSIGNED_BYTE, source_pixels)
        warning, _ = draw(item_program, item=True)
        if warning != (255, 142, 50, 51):
            raise ShaderCheckError(f"academy sphere lost its orange 20% opacity material: {warning}")
        print("PASS: academy warning sphere preserves orange RGB and 20% opacity")
        print("PASS: private pink alpha-250 ore is hidden in item rendering and emits the lilac outline mask")
    finally:
        gl["glUseProgram"](0)
        gl["glBindVertexArray"](0)
        gl["glBindFramebuffer"](GL_FRAMEBUFFER, 0)
        gl["glDeleteVertexArrays"](1, ctypes.byref(vao))
        gl["glDeleteFramebuffers"](1, ctypes.byref(framebuffer))
        gl["glDeleteTextures"](1, ctypes.byref(output_texture))
        gl["glDeleteTextures"](1, ctypes.byref(input_texture))
        gl["glDeleteBuffers"](1, ctypes.byref(transform_buffer))
        gl["glDeleteBuffers"](1, ctypes.byref(fog_buffer))


def check_scope_composite_readback(context, compiler: ShaderCompiler, source_root: Path,
                                   resolver: IncludeResolver) -> None:
    """Exercise controller gating, team-color scope fill, and bloom bypass in the real composite."""
    gl = context.functions
    shader_path = source_root / "assets/govnoshevanie2/shaders/post/phase_entity_glow_composite.fsh"
    fragment = read_shader(shader_path, "scope composite readback", resolver)
    vertex = """#version 330
    void main() {
        vec2 p = gl_VertexID == 0 ? vec2(-1.0, -1.0) :
                 gl_VertexID == 1 ? vec2(3.0, -1.0) : vec2(-1.0, 3.0);
        gl_Position = vec4(p, 0.0, 1.0);
    }
    """
    program = compiler.check_program("scope composite readback", vertex, fragment, keep=True)
    vao, framebuffer, output_texture, uniform_buffer = (ctypes.c_uint() for _ in range(4))
    inputs = (ctypes.c_uint * 3)()
    gl["glGenVertexArrays"](1, ctypes.byref(vao))
    gl["glGenFramebuffers"](1, ctypes.byref(framebuffer))
    gl["glGenTextures"](1, ctypes.byref(output_texture))
    gl["glGenTextures"](3, inputs)
    gl["glGenBuffers"](1, ctypes.byref(uniform_buffer))
    if not vao.value or not framebuffer.value or not output_texture.value or not all(inputs) or not uniform_buffer.value:
        raise UnsupportedGL("OpenGL could not allocate scope composite readback objects")
    try:
        gl["glBindVertexArray"](vao.value)
        gl["glBindFramebuffer"](GL_FRAMEBUFFER, framebuffer.value)
        gl["glBindTexture"](GL_TEXTURE_2D, output_texture.value)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 4, 4, 0, GL_RGBA, GL_UNSIGNED_BYTE, None)
        gl["glFramebufferTexture2D"](GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0,
                                      GL_TEXTURE_2D, output_texture.value, 0)
        if gl["glCheckFramebufferStatus"](GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE:
            raise UnsupportedGL("scope composite framebuffer is incomplete")

        scene = (ctypes.c_ubyte * 64)()
        bloom = (ctypes.c_ubyte * 64)()
        outline = (ctypes.c_ubyte * 64)()
        for offset in range(0, 64, 4):
            scene[offset:offset + 4] = (26, 13, 38, 255)
            bloom[offset:offset + 4] = (127, 127, 127, 255)
        outline[0:4] = (17, 233, 199, 250)  # Scope control marker at pixel (0, 0).
        target = (2 * 4 + 2) * 4
        outline[target:target + 4] = (255, 85, 255, 255)  # LIGHT_PURPLE team outline at (2, 2).
        images = (scene, bloom, outline)
        gl["glViewport"](0, 0, 4, 4)
        gl["glDisable"](GL_DITHER)
        for unit, texture in enumerate(inputs):
            gl["glActiveTexture"](GL_TEXTURE0 + unit)
            gl["glBindTexture"](GL_TEXTURE_2D, texture)
            gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
            gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
            gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 4, 4, 0, GL_RGBA,
                               GL_UNSIGNED_BYTE, images[unit])
        gl["glFramebufferTexture2D"](GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0,
                                      GL_TEXTURE_2D, inputs[2], 0)
        diagnostic = (ctypes.c_ubyte * 4)()
        gl["glReadPixels"](0, 0, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, diagnostic)
        if tuple(diagnostic) != (17, 233, 199, 250):
            raise ShaderCheckError(f"scope outline control marker upload mismatch: {tuple(diagnostic)}")
        gl["glReadPixels"](2, 2, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, diagnostic)
        if tuple(diagnostic) != (255, 85, 255, 255):
            raise ShaderCheckError(f"scope team-outline marker upload mismatch: {tuple(diagnostic)}")
        gl["glFramebufferTexture2D"](GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0,
                                      GL_TEXTURE_2D, output_texture.value, 0)
        gl["glUseProgram"](program)
        for name, unit in (("SceneSampler", 0), ("BloomSampler", 1), ("OutlineSampler", 2)):
            loc = gl["glGetUniformLocation"](program, name.encode("ascii"))
            gl["glUniform1i"](loc, unit)
        block = gl["glGetUniformBlockIndex"](program, b"Globals")
        gl["glUniformBlockBinding"](program, block, 0)
        uniforms = (ctypes.c_float * 32)(*([0.0] * 32))
        screen_size = (ctypes.c_float * 2)(4.0, 4.0)
        screen_size_name = (ctypes.c_char_p * 1)(b"ScreenSize")
        screen_size_index = (ctypes.c_uint * 1)()
        gl["glGetUniformIndices"](program, 1, screen_size_name, screen_size_index)
        if screen_size_index[0] == 0xFFFFFFFF:
            raise ShaderCheckError("scope composite Globals.ScreenSize uniform was not found")
        screen_size_offset = ctypes.c_int()
        gl["glGetActiveUniformsiv"](program, 1, screen_size_index, 0x8A3B,
                                    ctypes.byref(screen_size_offset))
        ctypes.memmove(ctypes.byref(uniforms, screen_size_offset.value), screen_size,
                       ctypes.sizeof(screen_size))
        gl["glBindBuffer"](GL_UNIFORM_BUFFER, uniform_buffer.value)
        gl["glBufferData"](GL_UNIFORM_BUFFER, ctypes.sizeof(uniforms),
                            ctypes.cast(uniforms, ctypes.c_void_p), GL_STATIC_DRAW)
        gl["glBindBufferBase"](GL_UNIFORM_BUFFER, 0, uniform_buffer.value)

        def draw(control_enabled: bool) -> tuple[int, int, int, int]:
            outline[target:target + 4] = (255, 85, 255, 255)
            if not control_enabled:
                outline[0:4] = (0, 0, 0, 0)
            gl["glActiveTexture"](GL_TEXTURE0 + 2)
            gl["glBindTexture"](GL_TEXTURE_2D, inputs[2])
            gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 4, 4, 0, GL_RGBA,
                               GL_UNSIGNED_BYTE, outline)
            gl["glDrawArrays"](GL_TRIANGLES, 0, 3)
            result = (ctypes.c_ubyte * 4)()
            gl["glReadPixels"](2, 2, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, result)
            return tuple(result)

        scope_pixel = draw(True)
        ordinary_pixel = draw(False)
        # At (2,2) the exact spiral helper is bright. This distinguishes its lilac fill
        # from both the normal scene+bloom value and a scope pixel with bloom added.
        expected_normal = (round((26 / 255 + 127 / 255 * 0.85) * 255),
                           round((13 / 255 + 127 / 255 * 0.85) * 255),
                           round((38 / 255 + 127 / 255 * 0.85) * 255), 255)
        if any(abs(ordinary_pixel[i] - expected_normal[i]) > 1 for i in range(4)):
            raise ShaderCheckError(f"without a scope control pixel normal scene+bloom changed: {ordinary_pixel}")
        if not (26 < scope_pixel[0] < ordinary_pixel[0] and
                13 < scope_pixel[1] < ordinary_pixel[1] and
                38 < scope_pixel[2] < ordinary_pixel[2]):
            raise ShaderCheckError(
                f"scope target did not become lilac scene fill without adding bloom: {scope_pixel}"
            )
        print("PASS: controller gates lilac team-outline fill; normal outline keeps its existing bloom composite")
    finally:
        gl["glUseProgram"](0)
        gl["glBindVertexArray"](0)
        gl["glBindFramebuffer"](GL_FRAMEBUFFER, 0)
        gl["glDeleteVertexArrays"](1, ctypes.byref(vao))
        gl["glDeleteFramebuffers"](1, ctypes.byref(framebuffer))
        gl["glDeleteTextures"](1, ctypes.byref(output_texture))
        gl["glDeleteTextures"](3, inputs)
        gl["glDeleteBuffers"](1, ctypes.byref(uniform_buffer))


def check_reacting_ore_readback(context, compiler: ShaderCompiler, source_root: Path,
                                resolver: IncludeResolver, sodium_jar: Path | None = None,
                                nvidium_jar: Path | None = None) -> None:
    """Check the terrain alpha tag and shared spiral brighten only tagged opaque ore pixels."""
    terrain = (source_root / "assets/minecraft/shaders/core/terrain.fsh").read_text(encoding="utf-8")
    if "int(round(rawTexture.a * 255.0)) == 251" not in terrain or "if (reactingOre) fragColor.rgb = mix" not in terrain:
        raise ShaderCheckError("terrain shader no longer connects the alpha-251 marker to the scope spiral")
    resolver.expand("#include <govnoshevanie2:scope_spiral.glsl>", "ore spiral readback")
    vertex = """#version 330
    void main() {
        vec2 p = gl_VertexID == 0 ? vec2(-1.0, -1.0) :
                 gl_VertexID == 1 ? vec2(3.0, -1.0) : vec2(-1.0, 3.0);
        gl_Position = vec4(p, 0.0, 1.0);
    }
    """
    fragment = """#version 330
    #extension GL_ARB_separate_shader_objects : require
    uniform sampler2D Sampler0;
    #include <govnoshevanie2:scope_spiral.glsl>
    layout(location = 0) out vec4 fragColor;
    void main() {
        ivec2 pixel = ivec2(gl_FragCoord.xy);
        vec4 rawTexture = texelFetch(Sampler0, pixel, 0);
        bool reactingOre = int(round(rawTexture.a * 255.0)) == 251;
        vec4 color = rawTexture;
        color.a = 1.0;
        if (reactingOre) color.rgb = mix(color.rgb, vec3(0.88, 0.42, 1.0),
            scope_spiral(gl_FragCoord.xy, vec2(2.0, 1.0), 0.0));
        fragColor = color;
    }
    """
    label = "vanilla ore marker"
    if nvidium_jar is not None:
        label, _, fragment = build_nvidium_jobs(source_root, resolver.minecraft_jar, nvidium_jar, sodium_jar)[0]
        vertex = """#version 460
        layout(location = 1) out Interpolants { vec2 uv; vec3 v_colour; };
        void main() {
            vec2 p = gl_VertexID == 0 ? vec2(-1,-1) : gl_VertexID == 1 ? vec2(3,-1) : vec2(-1,3);
            gl_Position = vec4(p,0,1); uv = p * 0.5 + 0.5; v_colour = vec3(1);
        }
        """
    elif sodium_jar is not None:
        label, _, fragment = build_sodium_jobs(source_root, resolver.minecraft_jar, sodium_jar)[0]
        vertex = """#version 330
        #extension GL_ARB_separate_shader_objects : require
        layout(location = 0) out vec4 v_Color;
        layout(location = 1) out vec2 v_TexCoord;
        layout(location = 2) out vec2 v_FragDistance;
        layout(location = 3) out float fadeFactor;
        layout(location = 4) noperspective out vec2 gv2_ScopePosition;
        layout(location = 5) flat out float gv2_ScopeTime;
        void main() {
            vec2 p = gl_VertexID == 0 ? vec2(-1,-1) : gl_VertexID == 1 ? vec2(3,-1) : vec2(-1,3);
            gl_Position = vec4(p,0,1);
            v_Color = vec4(1);
            v_TexCoord = p * 0.5 + 0.5;
            v_FragDistance = vec2(0);
            fadeFactor = 1.0;
            gv2_ScopePosition = (p * 0.5) * vec2(2,1) + 0.5;
            gv2_ScopeTime = 0.0;
        }
        """
    program = compiler.check_program(label + " readback", vertex,
                                     resolver.expand(fragment, "reacting ore alpha-tag readback"), keep=True)
    uniform_buffer = ctypes.c_uint()
    vao, framebuffer, output_texture, input_texture = (ctypes.c_uint() for _ in range(4))
    gl = context.functions
    gl["glGenVertexArrays"](1, ctypes.byref(vao))
    gl["glGenFramebuffers"](1, ctypes.byref(framebuffer))
    gl["glGenTextures"](1, ctypes.byref(output_texture))
    gl["glGenTextures"](1, ctypes.byref(input_texture))
    if not vao.value or not framebuffer.value or not output_texture.value or not input_texture.value:
        raise UnsupportedGL("OpenGL could not allocate reacting ore readback objects")
    try:
        gl["glBindVertexArray"](vao.value)
        gl["glBindFramebuffer"](GL_FRAMEBUFFER, framebuffer.value)
        gl["glBindTexture"](GL_TEXTURE_2D, output_texture.value)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 2, 1, 0, GL_RGBA, GL_UNSIGNED_BYTE, None)
        gl["glFramebufferTexture2D"](GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0,
                                      GL_TEXTURE_2D, output_texture.value, 0)
        if gl["glCheckFramebufferStatus"](GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE:
            raise UnsupportedGL("reacting ore framebuffer is incomplete")
        source_pixels = (ctypes.c_ubyte * 8)(100, 70, 80, 251, 100, 70, 80, 255)
        gl["glActiveTexture"](GL_TEXTURE0)
        gl["glBindTexture"](GL_TEXTURE_2D, input_texture.value)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 2, 1, 0, GL_RGBA,
                           GL_UNSIGNED_BYTE, source_pixels)
        gl["glViewport"](0, 0, 2, 1)
        gl["glDisable"](GL_DITHER)
        gl["glUseProgram"](program)
        if sodium_jar is not None:
            block = gl["glGetUniformBlockIndex"](program, b"SceneData" if nvidium_jar else b"u_Globals")
            if block == 0xFFFFFFFF:
                raise ShaderCheckError("Sodium terrain globals are missing")
            uniforms = (ctypes.c_ubyte * 1024)()
            fields = [(b"texelSize" if nvidium_jar else b"u_TexelSize", (0.5, 1.0))]
            if nvidium_jar:
                fields.append((b"screenSize", (1.0, 0.5)))
            for field, values in fields:
                uniform_name = ctypes.c_char_p(field)
                index, offset = ctypes.c_uint(), ctypes.c_int()
                gl["glGetUniformIndices"](program, 1, ctypes.byref(uniform_name), ctypes.byref(index))
                gl["glGetActiveUniformsiv"](program, 1, ctypes.byref(index), 0x8A3B, ctypes.byref(offset))
                if index.value == 0xFFFFFFFF or not 0 <= offset.value <= 1016:
                    raise ShaderCheckError(f"Terrain uniform offset is invalid: {field}")
                struct.pack_into("2f", uniforms, offset.value, *values)
            gl["glGenBuffers"](1, ctypes.byref(uniform_buffer))
            gl["glBindBuffer"](GL_UNIFORM_BUFFER, uniform_buffer.value)
            gl["glBufferData"](GL_UNIFORM_BUFFER, ctypes.sizeof(uniforms), uniforms, GL_STATIC_DRAW)
            gl["glUniformBlockBinding"](program, block, 0)
            gl["glBindBufferBase"](GL_UNIFORM_BUFFER, 0, uniform_buffer.value)
        sampler_name = b"tex_diffuse" if nvidium_jar else b"u_BlockTex" if sodium_jar else b"Sampler0"
        sampler = gl["glGetUniformLocation"](program, sampler_name)
        gl["glUniform1i"](sampler, 0)
        gl["glDrawArrays"](GL_TRIANGLES, 0, 3)
        tagged, ordinary = (ctypes.c_ubyte * 4)(), (ctypes.c_ubyte * 4)()
        gl["glReadPixels"](0, 0, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, tagged)
        gl["glReadPixels"](1, 0, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, ordinary)
        if tuple(ordinary) != (100, 70, 80, 255):
            raise ShaderCheckError(f"ordinary alpha-255 ore changed in the scope readback: {tuple(ordinary)}")
        if not (tagged[0] > 100 and tagged[2] > 80 and tagged[3] >= 250):
            raise ShaderCheckError(f"alpha-251 ore did not gain opaque lilac scope color: {tuple(tagged)}")
        print(f"PASS: {label}: tagged ore gains lilac RGB; ordinary terrain is unchanged")
    finally:
        gl["glUseProgram"](0)
        gl["glBindVertexArray"](0)
        gl["glBindFramebuffer"](GL_FRAMEBUFFER, 0)
        gl["glDeleteVertexArrays"](1, ctypes.byref(vao))
        gl["glDeleteFramebuffers"](1, ctypes.byref(framebuffer))
        gl["glDeleteTextures"](1, ctypes.byref(output_texture))
        gl["glDeleteTextures"](1, ctypes.byref(input_texture))
        if uniform_buffer.value:
            gl["glDeleteBuffers"](1, ctypes.byref(uniform_buffer))


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    project_root = Path(__file__).resolve().parents[1]
    parser.add_argument("--source-root", type=Path, default=project_root / "src/main/resources",
                        help="resource root (default: project src/main/resources)")
    parser.add_argument("--minecraft-jar", type=Path,
                        default=Path.home() / ".gradle/caches/fabric-loom/26.3/minecraft-client.jar",
                        help="cached Minecraft client jar used for vanilla shaders and include fallback")
    parser.add_argument("--sodium-jar", type=Path, action="append", default=[],
                        help="real Sodium release jar to compile against; repeat for a version matrix")
    parser.add_argument("--nvidium-jar", type=Path,
                        help="installed Nvidium jar for compiling its resource-pack shader adapter")
    args = parser.parse_args()

    source_root = args.source_root.resolve()
    jar = args.minecraft_jar.resolve()
    if not source_root.is_dir():
        print(f"ERROR: resource root not found: {source_root}", file=sys.stderr)
        return 1
    if not jar.is_file():
        print(f"ERROR: Minecraft client jar not found: {jar}", file=sys.stderr)
        return 1
    sodium_jars = [path.resolve() for path in args.sodium_jar]
    nvidium_jar = args.nvidium_jar.resolve() if args.nvidium_jar else None
    if nvidium_jar is not None and not sodium_jars:
        sodium_jars = sorted(nvidium_jar.parent.glob("sodium-fabric*.jar"))
        if len(sodium_jars) != 1:
            print("ERROR: --nvidium-jar needs one sibling sodium-fabric jar or an explicit --sodium-jar",
                  file=sys.stderr)
            return 1
        sodium_jars = [path.resolve() for path in sodium_jars]
    for dependency in (*sodium_jars, *((nvidium_jar,) if nvidium_jar else ())):
        if not dependency.is_file():
            print(f"ERROR: shader dependency jar not found: {dependency}", file=sys.stderr)
            return 1

    context = None
    compiler = None
    nvidium_oit_failures = []
    try:
        check_interpolation_regression()
        resolver = IncludeResolver(source_root, jar)
        jobs = build_jobs(source_root, jar, resolver)
        for sodium_jar in sodium_jars:
            jobs.extend(build_sodium_jobs(source_root, jar, sodium_jar))
            if nvidium_jar is not None:
                jobs.extend(build_nvidium_jobs(source_root, jar, nvidium_jar, sodium_jar))
        context = create_gl_context()
        compiler = ShaderCompiler(context)
        print(f"OpenGL {context.version} | {context.vendor} | {context.renderer}")
        for label, vertex, fragment in jobs:
            try:
                compiler.check_program(label, vertex, fragment)
            except ShaderCheckError as exc:
                if label.startswith("Nvidium") and "OIT " in label:
                    nvidium_oit_failures.append((label, str(exc)))
                    continue
                raise
        check_scope_control_raster(context, compiler, source_root, jar, resolver)
        check_outline_only_ore_readback(context, compiler, source_root, jar, resolver)
        check_scope_composite_readback(context, compiler, source_root, resolver)
        check_reacting_ore_readback(context, compiler, source_root, resolver)
        for sodium_jar in sodium_jars:
            check_reacting_ore_readback(context, compiler, source_root, resolver, sodium_jar)
            if nvidium_jar is not None:
                check_reacting_ore_readback(context, compiler, source_root, resolver, sodium_jar, nvidium_jar)
        check_phase_history_readback(context, compiler, resolver)
        if nvidium_oit_failures:
            label, detail = nvidium_oit_failures[0]
            diagnostic = next((line.strip() for line in detail.splitlines() if "error C" in line),
                              detail.splitlines()[0])
            print(f"FAIL: {len(nvidium_oit_failures)} Nvidium OIT variants failed; first: {label}: {diagnostic}",
                  file=sys.stderr)
            return 1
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
