#!/usr/bin/env python3
"""Compile and link the project's Minecraft GLSL with a hidden native WGL context."""

from __future__ import annotations

import argparse
import ctypes
import json
import math
import os
import re
import struct
import sys
import zipfile
import zlib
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
GL_ARRAY_BUFFER = 0x8892
GL_STATIC_DRAW = 0x88E4
GL_FLOAT = 0x1406
GL_TEXTURE_MIN_FILTER = 0x2801
GL_TEXTURE_MAG_FILTER = 0x2800
GL_NEAREST = 0x2600
GL_LINEAR = 0x2601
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


def create_gl_context(major=3, minor=3):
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
                attrs = (ctypes.c_int * 7)(0x2091, major, 0x2092, minor, 0x9126, 0x00000001, 0)
                modern = create_context(self.hdc, None, attrs)
                if modern:
                    opengl32.wglMakeCurrent(None, None)
                    self.context = modern
                    if not opengl32.wglMakeCurrent(self.hdc, modern):
                        self.close()
                        raise UnsupportedGL(f"WGL could not activate an OpenGL {major}.{minor} context")

            version = self.string(GL_VERSION)
            match = re.match(r"(\d+)\.(\d+)", version)
            if not match or tuple(map(int, match.groups())) < (major, minor):
                self.close()
                raise UnsupportedGL(f"OpenGL {major}.{minor} unavailable (driver reports {version or 'no version'})")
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
                "glEnableVertexAttribArray": (None, [ctypes.c_uint]),
                "glVertexAttribPointer": (None, [ctypes.c_uint, ctypes.c_int, ctypes.c_uint,
                                                   ctypes.c_ubyte, ctypes.c_int, ctypes.c_void_p]),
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
    text_vertex = read_minecraft_shader(source_root, jar, "shaders/core/text.vsh", resolver)
    text_fragment = read_minecraft_shader(source_root, jar, "shaders/core/text.fsh", resolver)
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

    text_variants = ((), ("IS_GUI",), ("IS_SEE_THROUGH",), ("IS_GUI", "IS_GRAYSCALE"),
                     ("OIT",), ("OIT_ALPHA_ONLY",))
    for variant in text_variants:
        suffix = "+".join(variant) if variant else "default"
        defines = shader_defines(*variant)
        jobs.append((f"text [{suffix}]", with_defines(text_vertex, defines),
                     with_defines(text_fragment, defines)))

    terrain_vertex = read_minecraft_shader(source_root, jar, "shaders/core/terrain.vsh", resolver)
    terrain_fragment = read_minecraft_shader(source_root, jar, "shaders/core/terrain.fsh", resolver)
    for variant in ((), ("ALPHA_CUTOUT",), ("OIT",), ("OIT_ALPHA_ONLY",)):
        suffix = "+".join(variant) if variant else "default"
        defines = shader_defines(*variant)
        jobs.append((f"terrain [{suffix}]", with_defines(terrain_vertex, defines),
                     with_defines(terrain_fragment, defines)))

    oit_composite = read_minecraft_shader(source_root, jar, "shaders/core/oit_composite.fsh", resolver)
    jobs.append(("sky transparency composite", screen_vertex,
                 with_defines(oit_composite, shader_defines("OIT"))))

    post_shaders = sorted(assets.glob("*/shaders/post/*.fsh"))
    if not post_shaders:
        raise ShaderCheckError(f"no custom post-processing fragment shaders found under {assets}")
    for path in post_shaders:
        rel = path.relative_to(assets).as_posix()
        fragment = read_shader(path, rel, resolver)
        jobs.append((f"fullscreen [{rel}]", screen_vertex, fragment))
        if rel == "govnoshevanie2/shaders/post/phantom_sky.fsh":
            jobs.append(("fullscreen sky client compatibility", screen_vertex,
                         with_defines(fragment, ("GV2_SKY_COMPAT",))))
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
    unmatched_varyings = interface_qualifiers(fragment, "in").keys() - interface_qualifiers(vertex, "out").keys()
    if unmatched_varyings:
        raise ShaderCheckError(
            f"Sodium terrain adapter declares fragment inputs without vertex outputs at locations "
            f"{sorted(unmatched_varyings)}"
        )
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
    """Render and verify the centered 2x2 native scope controller marker."""
    # Keep the centered controller outside the black-hole packet's reserved
    # 57x18 corner region; an 8x8 target puts every controller pixel inside it.
    gl = context.functions
    vertex = read_minecraft_shader(source_root, jar, "shaders/core/rendertype_outline.vsh", resolver)
    vertex = vertex.replace("gl_VertexIndex", "gl_VertexID")
    # Match Minecraft's indexed quad triangles: vertices 0,1,2,2,3,0.
    vertex = vertex.replace(
        "int vertex = gl_VertexID & 3;",
        "int vertex = gl_VertexID == 3 ? 2 : (gl_VertexID == 4 ? 3 : (gl_VertexID == 5 ? 0 : gl_VertexID));",
    )
    fragment = read_minecraft_shader(source_root, jar, "shaders/core/rendertype_outline.fsh", resolver)
    program = compiler.check_program("scope controller raster readback", vertex, fragment, keep=True)
    vao, framebuffer, texture, sample_texture, uniform_buffer = (ctypes.c_uint() for _ in range(5))
    gl["glGenVertexArrays"](1, ctypes.byref(vao))
    gl["glGenFramebuffers"](1, ctypes.byref(framebuffer))
    gl["glGenTextures"](1, ctypes.byref(texture))
    gl["glGenTextures"](1, ctypes.byref(sample_texture))
    gl["glGenBuffers"](1, ctypes.byref(uniform_buffer))
    if not all((vao.value, framebuffer.value, texture.value, sample_texture.value, uniform_buffer.value)):
        raise UnsupportedGL("OpenGL could not allocate scope controller readback objects")
    try:
        gl["glBindVertexArray"](vao.value)
        gl["glBindFramebuffer"](GL_FRAMEBUFFER, framebuffer.value)
        gl["glBindTexture"](GL_TEXTURE_2D, texture.value)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 128, 64, 0, GL_RGBA, GL_UNSIGNED_BYTE, None)
        gl["glFramebufferTexture2D"](GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0,
                                      GL_TEXTURE_2D, texture.value, 0)
        if gl["glCheckFramebufferStatus"](GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE:
            raise UnsupportedGL("scope controller framebuffer is incomplete")
        gl["glViewport"](0, 0, 128, 64)
        gl["glDisable"](GL_DITHER)
        gl["glActiveTexture"](GL_TEXTURE0)
        gl["glBindTexture"](GL_TEXTURE_2D, sample_texture.value)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        sample_pixel = (ctypes.c_ubyte * 4)(255, 255, 255, 250)
        gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 1, 1, 0, GL_RGBA,
                           GL_UNSIGNED_BYTE, sample_pixel)
        gl["glUseProgram"](program)
        sampler = gl["glGetUniformLocation"](program, b"Sampler0")
        gl["glUniform1i"](sampler, 0)

        globals_block = gl["glGetUniformBlockIndex"](program, b"Globals")
        projection_block = gl["glGetUniformBlockIndex"](program, b"Projection")
        if 0xFFFFFFFF in (globals_block, projection_block):
            raise ShaderCheckError("scope controller lost Globals or Projection uniform block")
        gl["glUniformBlockBinding"](program, globals_block, 0)
        gl["glUniformBlockBinding"](program, projection_block, 0)
        screen_name = (ctypes.c_char_p * 1)(b"ScreenSize")
        screen_index = (ctypes.c_uint * 1)()
        gl["glGetUniformIndices"](program, 1, screen_name, screen_index)
        if screen_index[0] == 0xFFFFFFFF:
            raise ShaderCheckError("scope controller Globals.ScreenSize uniform was not found")
        screen_offset = ctypes.c_int()
        gl["glGetActiveUniformsiv"](program, 1, screen_index, 0x8A3B, ctypes.byref(screen_offset))
        gl["glBindBuffer"](GL_UNIFORM_BUFFER, uniform_buffer.value)

        def pixel(x: int, y: int) -> tuple[int, int, int, int]:
            result = (ctypes.c_ubyte * 4)()
            gl["glReadPixels"](x, y, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, result)
            return tuple(result)

        gl["glVertexAttrib4f"](1, 17.0 / 255.0, 233.0 / 255.0, 199.0 / 255.0, 1.0)
        gl["glVertexAttrib4f"](0, 0.0, 0.0, 0.0, 1.0)
        gl["glVertexAttrib4f"](2, 0.0, 0.0, 0.0, 1.0)
        uniforms = (ctypes.c_float * 32)(*([0.0] * 32))
        screen_size = (ctypes.c_float * 2)(128.0, 64.0)
        ctypes.memmove(ctypes.byref(uniforms, screen_offset.value), screen_size, ctypes.sizeof(screen_size))
        gl["glBufferData"](GL_UNIFORM_BUFFER, ctypes.sizeof(uniforms),
                            ctypes.cast(uniforms, ctypes.c_void_p), GL_STATIC_DRAW)
        gl["glBindBufferBase"](GL_UNIFORM_BUFFER, 0, uniform_buffer.value)
        gl["glClearColor"](0.0, 0.0, 0.0, 0.0)
        gl["glClear"](GL_COLOR_BUFFER_BIT)
        gl["glDrawArrays"](GL_TRIANGLES, 0, 6)
        marker = (17, 233, 199, 250)
        for point in ((63, 31), (64, 31), (63, 32), (64, 32)):
            if pixel(*point) != marker:
                raise ShaderCheckError(f"native controller marker changed at {point}: {pixel(*point)}")
        for point in ((0, 0), (62, 31), (65, 32), (64, 33)):
            if pixel(*point) != (0, 0, 0, 0):
                raise ShaderCheckError(f"controller escaped its centered 2x2 flag square at {point}: {pixel(*point)}")
        print("PASS: centered native controller emits the same marker in all four reserved pixels")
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
    """Render the actual private marker PNG through item and outline fragment shaders."""
    gl = context.functions
    item_fragment = read_minecraft_shader(source_root, jar, "shaders/core/item.fsh", resolver)
    outline_fragment = read_minecraft_shader(source_root, jar, "shaders/core/rendertype_outline.fsh", resolver)
    # Inject a scalar clock only in this readback; the game binds Globals itself.
    outline_fragment = resolver.expand(outline_fragment, "outline clock readback")
    outline_fragment = outline_fragment.replace("float GameTime;", "float UnusedGameTime;")
    outline_fragment = outline_fragment.replace("#version 330", "#version 330\nuniform float TestGameTime;\n#define GameTime TestGameTime", 1)
    item_vertex = """#version 330
    #extension GL_ARB_separate_shader_objects : require
    uniform vec4 TestVertexColor;
    layout(location = 0) out float sphericalVertexDistance;
    layout(location = 1) out float cylindricalVertexDistance;
    layout(location = 2) out vec4 vertexColor;
    layout(location = 3) out vec4 lightMapColor;
    layout(location = 4) out vec4 overlayColor;
    layout(location = 5) out vec2 texCoord0;
    layout(location = 7) out vec2 laserPlaneCoord;
    layout(location = 8) flat out ivec3 laserParameters;
    void main() {
        vec2 p = gl_VertexID == 0 ? vec2(-1.0, -1.0) :
                 gl_VertexID == 1 ? vec2(3.0, -1.0) : vec2(-1.0, 3.0);
        gl_Position = vec4(p, 0.0, 1.0);
        sphericalVertexDistance = 0.0;
        cylindricalVertexDistance = 0.0;
        vertexColor = TestVertexColor;
        lightMapColor = vec4(1.0);
        overlayColor = vec4(0.0, 0.0, 0.0, 1.0);
        texCoord0 = p * 0.5 + 0.5;
        laserPlaneCoord = vec2(0.0, p.x * 2.0 - 0.5);
        laserParameters = ivec3(round(TestVertexColor.rgb * 255.0));
    }
    """
    outline_vertex = """#version 330
    #extension GL_ARB_separate_shader_objects : require
    uniform vec4 TestVertexColor;
    layout(location = 0) out vec4 vertexColor;
    layout(location = 1) out vec2 texCoord0;
    layout(location = 2) out float phaseDistance;
    layout(location = 3) flat out int holeDataIndex;
    layout(location = 4) out float holeDataValue;
    void main() {
        vec2 p = gl_VertexID == 0 ? vec2(-1.0, -1.0) :
                 gl_VertexID == 1 ? vec2(3.0, -1.0) : vec2(-1.0, 3.0);
        gl_Position = vec4(p, 0.0, 1.0);
        vertexColor = TestVertexColor;
        texCoord0 = p * 0.5 + 0.5;
        phaseDistance = 0.0;
        holeDataIndex = -1;
        holeDataValue = 0.0;
    }
    """
    item_program = compiler.check_program(
        "outline-only ore item readback", item_vertex,
        resolver.expand(item_fragment, "outline-only ore item readback"), keep=True)
    outline_program = compiler.check_program(
        "outline-only ore outline readback", outline_vertex,
        resolver.expand(outline_fragment, "outline-only ore outline readback"), keep=True)
    glow_extract_fragment = read_shader(
        source_root / "assets/govnoshevanie2/shaders/post/phase_entity_glow_extract.fsh",
        "miner laser glow extract readback", resolver)
    outline_filter_fragment = read_shader(
        source_root / "assets/govnoshevanie2/shaders/post/phase_entity_outline_filter.fsh",
        "miner laser outline filter readback", resolver)
    post_vertex = """#version 330
    #extension GL_ARB_separate_shader_objects : require
    void main() {
        vec2 p = gl_VertexID == 0 ? vec2(-1.0, -1.0) :
                 gl_VertexID == 1 ? vec2(3.0, -1.0) : vec2(-1.0, 3.0);
        gl_Position = vec4(p, 0.0, 1.0);
    }
    """
    glow_extract_program = compiler.check_program(
        "miner laser glow extract readback", post_vertex, glow_extract_fragment, keep=True)
    outline_filter_program = compiler.check_program(
        "miner laser outline filter readback", post_vertex, outline_filter_fragment, keep=True)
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
        gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 8, 32, 0, GL_RGBA, GL_UNSIGNED_BYTE, None)
        gl["glFramebufferTexture2D"](GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0,
                                      GL_TEXTURE_2D, output_texture.value, 0)
        if gl["glCheckFramebufferStatus"](GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE:
            raise UnsupportedGL("outline-only ore framebuffer is incomplete")

        marker_model = json.loads((source_root / "assets/govnoshevanie2/models/item/scope_ore_marker.json").read_text(encoding="utf-8"))
        marker_name = marker_model["textures"]["marker"]
        if not marker_name.startswith("govnoshevanie2:"):
            raise ShaderCheckError(f"private ore marker has unexpected texture namespace: {marker_name}")
        marker_relative = Path(marker_name.split(":", 1)[1] + ".png")
        if marker_relative.is_absolute() or ".." in marker_relative.parts:
            raise ShaderCheckError(f"unsafe private ore marker texture path: {marker_name}")
        texture_relative = Path("assets/govnoshevanie2/textures") / marker_relative
        marker_path = source_root / texture_relative
        if not marker_path.is_file():
            project_root = Path(__file__).resolve().parents[1]
            generated_roots = (project_root / "build/resources/main", project_root / "bin/main")
            marker_path = next((root / texture_relative for root in generated_roots
                                if (root / texture_relative).is_file()), marker_path)
        png = marker_path.read_bytes()
        if not png.startswith(b"\x89PNG\r\n\x1a\n"):
            raise ShaderCheckError(f"private ore marker texture is not PNG: {marker_path}")
        width = height = bit_depth = color_type = None
        compressed = bytearray()
        cursor = 8
        while cursor < len(png):
            length = struct.unpack_from(">I", png, cursor)[0]
            kind = png[cursor + 4:cursor + 8]
            data = png[cursor + 8:cursor + 8 + length]
            cursor += length + 12
            if kind == b"IHDR":
                width, height, bit_depth, color_type = struct.unpack_from(">IIBB", data)
            elif kind == b"IDAT":
                compressed.extend(data)
            elif kind == b"IEND":
                break
        if (width, height, bit_depth, color_type) != (16, 16, 8, 6):
            raise ShaderCheckError("generated scope-control texture must remain 16x16 RGBA8")
        decoded = zlib.decompress(compressed)
        row_bytes = width * 4
        if len(decoded) != height * (row_bytes + 1):
            raise ShaderCheckError("generated scope-control texture has an invalid decoded size")
        for row in range(height):
            offset = row * (row_bytes + 1)
            if decoded[offset] != 0:
                raise ShaderCheckError("generated scope-control texture must use PNG filter 0")
            if any(decoded[offset + 1 + column:offset + 5 + column] != bytes((255, 255, 255, 250))
                   for column in range(0, row_bytes, 4)):
                raise ShaderCheckError("generated scope-control texels must remain white with alpha 250")
        marker_pixel = decoded[1:5]
        source_pixels = (ctypes.c_ubyte * (4 * 4 * 4))()
        marker_offset = (2 * 4 + 2) * 4
        source_pixels[marker_offset:marker_offset + 4] = marker_pixel
        # A normal semitransparent texture may use alpha 251; it must render unchanged.
        ordinary_offset = (2 * 4 + 3) * 4
        source_pixels[ordinary_offset:ordinary_offset + 4] = (100, 70, 80, 251)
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

        def upload() -> None:
            gl["glActiveTexture"](GL_TEXTURE0)
            gl["glBindTexture"](GL_TEXTURE_2D, input_texture.value)
            gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 4, 4, 0, GL_RGBA,
                               GL_UNSIGNED_BYTE, source_pixels)

        def draw(program: int, *, item: bool, sampler_name: str = "Sampler0",
                 vertex_color: tuple[int, int, int] = (255, 85, 255), game_time: float = 0.0) -> tuple[tuple[int, int, int, int], tuple[int, int, int, int]]:
            gl["glBindFramebuffer"](GL_FRAMEBUFFER, framebuffer.value)
            # Keep material samples outside the reserved black-hole packet rows.
            sample_y = 22 if program == outline_program else 2
            gl["glViewport"](0, sample_y - 2, 4, 4)
            gl["glClearColor"](0.0, 0.0, 0.0, 0.0)
            gl["glClear"](GL_COLOR_BUFFER_BIT)
            gl["glUseProgram"](program)
            dynamic = gl["glGetUniformBlockIndex"](program, b"DynamicTransforms")
            if dynamic != 0xFFFFFFFF:
                gl["glUniformBlockBinding"](program, dynamic, 0)
                gl["glBindBufferBase"](GL_UNIFORM_BUFFER, 0, transform_buffer.value)
            if item:
                fog_index = gl["glGetUniformBlockIndex"](program, b"Fog")
                if fog_index == 0xFFFFFFFF:
                    raise ShaderCheckError("item shader lost its Fog block")
                gl["glUniformBlockBinding"](program, fog_index, 1)
                gl["glBindBufferBase"](GL_UNIFORM_BUFFER, 1, fog_buffer.value)
            sampler = gl["glGetUniformLocation"](program, sampler_name.encode("ascii"))
            if sampler >= 0:
                gl["glUniform1i"](sampler, 0)
            test_color = gl["glGetUniformLocation"](program, b"TestVertexColor")
            if test_color >= 0:
                gl["glUniform4f"](test_color, *(channel / 255.0 for channel in vertex_color), 1.0)
            test_time = gl["glGetUniformLocation"](program, b"TestGameTime")
            if test_time >= 0:
                gl["glUniform1f"](test_time, game_time)
            gl["glDrawArrays"](GL_TRIANGLES, 0, 3)
            results = []
            for x in (2, 3):
                pixel = (ctypes.c_ubyte * 4)()
                gl["glReadPixels"](x, sample_y, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel)
                results.append(tuple(pixel))
            return results[0], results[1]

        item_marker, item_ordinary = draw(item_program, item=True)
        if item_marker != (0, 0, 0, 0):
            raise ShaderCheckError(f"alpha-250 private pink item marker was not discarded: {item_marker}")
        if item_ordinary != (100, 23, 80, 251):
            raise ShaderCheckError(f"ordinary semitransparent alpha-251 item changed: {item_ordinary}")

        source_pixels[marker_offset:marker_offset + 4] = (255, 35, 30, 255)
        source_pixels[ordinary_offset:ordinary_offset + 4] = (255, 35, 30, 255)
        upload()
        white_core, colored_edge = draw(item_program, item=True, vertex_color=(255, 35, 30))
        if white_core != (254, 1, 255, 254):
            raise ShaderCheckError(f"laser core did not receive the exact bloom signature: {white_core}")
        if colored_edge != (0, 0, 0, 0):
            raise ShaderCheckError(f"opaque laser ribbon remains outside the luminous core: {colored_edge}")
        print("PASS: uniform sprite has one shader-drawn core; the outer ribbon does not hide the scene")

        material_cases = (
            ((255, 35, 30, 255), (251, 64, 64), 1),
            ((15, 225, 255, 255), (250, 64, 64), 2),
            ((255, 235, 36, 255), (249, 64, 64), 3),
            ((14, 52, 91, 255), (160, 64, 64), 5),
            ((254, 35, 30, 255), (255, 128, 254), 40),
        )
        for material, tint, code in material_cases:
            source_pixels[marker_offset:marker_offset + 4] = material
            upload()
            ordinary_rgb, _ = draw(item_program, item=True, vertex_color=(255, 255, 255))
            if ordinary_rgb[3] != 255:
                raise ShaderCheckError(f"ordinary RGB lookalike received beam marker {code}: {ordinary_rgb}")
            expected_intensity = tint[1] if code == 40 else 112 if code in (1, 3, 44) else 255
            tagged, _ = draw(item_program, item=True, vertex_color=tint)
            if tagged != (254, code, expected_intensity, 254):
                raise ShaderCheckError(f"private tint {tint} did not select beam material {code}: {tagged}")
        print("PASS: private model tints reject ordinary RGB lookalikes and admit each beam material")

        # Former low-alpha IDs and a forged-looking alpha-254 payload are ordinary
        # item pixels. Only the complete marker signature may reach bloom passes.
        for alpha in (1, 2, 4, *range(16, 36)):
            source_pixels[marker_offset:marker_offset + 4] = (254, 1, 255, alpha)
            upload()
            ordinary_alpha, _ = draw(item_program, item=True, vertex_color=(255, 255, 255))
            if ordinary_alpha != (254, 1, 255, alpha):
                raise ShaderCheckError(f"ordinary low alpha {alpha} was changed: {ordinary_alpha}")
        source_pixels[marker_offset:marker_offset + 4] = (254, 1, 255, 254)
        upload()
        forged_tag, _ = draw(item_program, item=True, vertex_color=(255, 255, 255))
        if forged_tag != (254, 1, 255, 255):
            raise ShaderCheckError(f"ordinary alpha-254 item retained the reserved marker: {forged_tag}")
        print("PASS: ordinary low-alpha IDs survive; ordinary alpha-254 RGB is unmarked")
        source_pixels[marker_offset:marker_offset + 4] = marker_pixel
        source_pixels[ordinary_offset:ordinary_offset + 4] = (100, 70, 80, 251)
        upload()

        outline_marker, _ = draw(outline_program, item=False)
        if outline_marker != (255, 85, 255, 248):
            raise ShaderCheckError(f"alpha-250 private pink outline marker did not produce its mask: {outline_marker}")

        source_pixels[marker_offset:marker_offset + 4] = (255, 142, 50, 244)
        upload()
        for start in (1000, 23998):
            for elapsed in (0, .5, 2, 4, 5, 6):
                ray_mask, _ = draw(outline_program, item=False,
                                   vertex_color=(253, start >> 8, start & 255),
                                   game_time=((start + elapsed) % 24000) / 24000)
                expected_opacity = round(max(0, 1 - elapsed / 5) * 255)
                if ray_mask[3] != 244 or abs(ray_mask[2] - expected_opacity) > 2:
                    raise ShaderCheckError(f"orange ray fade failed at {start}+{elapsed}: {ray_mask}, expected {expected_opacity}")
        print("PASS: orange ray fractional five-tick fade, including clock rollover")

        # Lime remains the beam's ordinary item texture, but it no longer enters the
        # through-wall outline target or the custom entity bloom path.
        beam_pixel = (105, 218, 82, 254)
        beam_offset = (2 * 4 + 2) * 4
        source_pixels[beam_offset:beam_offset + 4] = beam_pixel
        upload()
        glow, _ = draw(glow_extract_program, item=False, sampler_name="OutlineSampler")
        if glow != (0, 0, 0, 0):
            raise ShaderCheckError(f"ordinary lime outline unexpectedly entered the phase bloom: {glow}")

        filtered_lime, _ = draw(outline_filter_program, item=False, sampler_name="InSampler")
        if filtered_lime != beam_pixel:
            raise ShaderCheckError(f"ordinary lime outline was altered by the outline filter: {filtered_lime}")

        source_pixels[beam_offset:beam_offset + 4] = (105, 218, 82, 253)
        upload()
        unrelated_alpha, _ = draw(glow_extract_program, item=False, sampler_name="OutlineSampler")
        if unrelated_alpha != (0, 0, 0, 0):
            raise ShaderCheckError(f"alpha-253 green outline leaked into the phase bloom: {unrelated_alpha}")
        if any(marker in source for source in (outline_fragment, glow_extract_fragment, outline_filter_fragment)
               for marker in ("MINER_LASER", "minerLaser")):
            raise ShaderCheckError("a private miner-laser outline/bloom shader marker remains")
        # The adapted academy sphere has its own exact RGBA material and translucency.
        warning_offset = (2 * 4 + 2) * 4
        source_pixels[warning_offset:warning_offset + 4] = (255, 142, 50, 249)
        gl["glBindTexture"](GL_TEXTURE_2D, input_texture.value)
        gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 4, 4, 0, GL_RGBA, GL_UNSIGNED_BYTE, source_pixels)
        warning, _ = draw(item_program, item=True)
        if warning != (255, 142, 50, 51):
            raise ShaderCheckError(f"academy sphere lost its orange 20% opacity material: {warning}")
        print("PASS: academy warning sphere preserves orange RGB and 20% opacity")
        print("PASS: real private ore marker PNG is hidden in item rendering and emits the lilac outline mask")
        print("PASS: miner laser adds no team-outline marker; ordinary lime outlines and phase filtering remain intact")
        print("PASS: ordinary semitransparent alpha-251 item keeps its original pixels")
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


def check_nexus_portal_uv_readback(context, compiler: ShaderCompiler, source_root: Path,
                                   jar: Path, resolver: IncludeResolver) -> None:
    """Read the actual item.vsh portal UV output for several batched item poses."""
    gl = context.functions
    vertex_source = read_minecraft_shader(source_root, jar, "shaders/core/item.vsh", resolver)
    fragment_source = """#version 330
    #extension GL_ARB_separate_shader_objects : require
    layout(location = 12) in vec2 nexusPortalUv;
    layout(location = 14) flat in vec2 nexusCacheOrigin;
    layout(location = 15) flat in int nexusPortalMaterial;
    uniform int Mode;
    layout(location = 0) out vec4 fragColor;
    void main() { fragColor = Mode==0?vec4(nexusPortalUv,0,1):vec4(abs(nexusCacheOrigin),float(nexusPortalMaterial),1); }
    """
    program = compiler.check_program("Nexus portal item UV readback", vertex_source, fragment_source, keep=True)
    vao, vbo, dynamic_buffer, projection_buffer, framebuffer, output_texture, atlas = (
        ctypes.c_uint() for _ in range(7))
    for name, value in (("glGenVertexArrays", vao), ("glGenBuffers", vbo),
                        ("glGenBuffers", dynamic_buffer), ("glGenBuffers", projection_buffer),
                        ("glGenFramebuffers", framebuffer), ("glGenTextures", output_texture),
                        ("glGenTextures", atlas)):
        gl[name](1, ctypes.byref(value))
    if not all(value.value for value in (vao, vbo, dynamic_buffer, projection_buffer,
                                         framebuffer, output_texture, atlas)):
        raise UnsupportedGL("OpenGL could not allocate Nexus portal UV readback objects")

    identity = (ctypes.c_float * 16)(
        1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1)
    dynamic_data = (ctypes.c_float * 40)(
        *identity, *identity, 1, 1, 1, 1, 0, 0, 0, 0)
    projection_data = (ctypes.c_float * 16)(*identity)
    model=json.loads((source_root/'assets/govnoshevanie2/models/item/nexus_portal_surface.json').read_text())
    uv=model['elements'][0]['faces']['up']['uv']
    uv_low, uv_high = uv[0]/16.0,uv[2]/16.0
    corners = ((0.0, 0.0, uv_low, uv_low), (1.0, 0.0, uv_high, uv_low),
               (1.0, 1.0, uv_high, uv_high), (0.0, 0.0, uv_low, uv_low),
               (1.0, 1.0, uv_high, uv_high), (0.0, 1.0, uv_low, uv_high))
    theta, tilt = 0.71, 0.94
    poses = (
        ("vertical", (1.0, 0.0, 0.0), (0.0, 1.0, 0.0)),
        ("rotated-oblique", (math.cos(theta), math.sin(theta), 0.0),
         (-math.sin(theta) * math.cos(tilt), math.cos(theta) * math.cos(tilt), math.sin(tilt))),
    )
    try:
        gl["glBindVertexArray"](vao.value)
        gl["glBindFramebuffer"](GL_FRAMEBUFFER, framebuffer.value)
        gl["glBindTexture"](GL_TEXTURE_2D, output_texture.value)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 32, 32, 0, GL_RGBA, GL_UNSIGNED_BYTE, None)
        gl["glFramebufferTexture2D"](GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0,
                                      GL_TEXTURE_2D, output_texture.value, 0)
        if gl["glCheckFramebufferStatus"](GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE:
            raise UnsupportedGL("Nexus portal UV framebuffer is incomplete")
        from PIL import Image
        atlas_image=Image.open(source_root/'assets/govnoshevanie2/textures/item/nexus_portal_surface.png').convert('RGBA')
        atlas_pixels=(ctypes.c_ubyte*(atlas_image.width*atlas_image.height*4)).from_buffer_copy(atlas_image.tobytes())
        gl["glActiveTexture"](GL_TEXTURE0)
        gl["glBindTexture"](GL_TEXTURE_2D, atlas.value)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, atlas_image.width, atlas_image.height, 0, GL_RGBA,
                            GL_UNSIGNED_BYTE, atlas_pixels)
        gl["glUseProgram"](program)
        gl['glVertexAttrib4f'](1,31/255,149/255,211/255,1)
        mode=gl['glGetUniformLocation'](program,b'Mode')
        sampler = gl["glGetUniformLocation"](program, b"Sampler0")
        if sampler >= 0:
            gl["glUniform1i"](sampler, 0)
        for block_name, binding in ((b"DynamicTransforms", 0), (b"Projection", 1)):
            block = gl["glGetUniformBlockIndex"](program, block_name)
            if block == 0xFFFFFFFF:
                raise ShaderCheckError(f"Nexus portal item readback has no active {block_name.decode()} block")
            gl["glUniformBlockBinding"](program, block, binding)
        gl["glBindBuffer"](GL_UNIFORM_BUFFER, dynamic_buffer.value)
        gl["glBufferData"](GL_UNIFORM_BUFFER, ctypes.sizeof(dynamic_data), dynamic_data,
                            GL_STATIC_DRAW)
        gl["glBindBufferBase"](GL_UNIFORM_BUFFER, 0, dynamic_buffer.value)
        gl["glBindBuffer"](GL_UNIFORM_BUFFER, projection_buffer.value)
        gl["glBufferData"](GL_UNIFORM_BUFFER, ctypes.sizeof(projection_data), projection_data,
                            GL_STATIC_DRAW)
        gl["glBindBufferBase"](GL_UNIFORM_BUFFER, 1, projection_buffer.value)
        gl["glBindBuffer"](GL_ARRAY_BUFFER, vbo.value)
        gl["glEnableVertexAttribArray"](0)
        gl["glVertexAttribPointer"](0, 3, GL_FLOAT, 0, 5 * ctypes.sizeof(ctypes.c_float), None)
        gl["glEnableVertexAttribArray"](2)
        gl["glVertexAttribPointer"](2, 2, GL_FLOAT, 0, 5 * ctypes.sizeof(ctypes.c_float),
                                     ctypes.c_void_p(3 * ctypes.sizeof(ctypes.c_float)))
        gl["glViewport"](0, 0, 32, 32)
        gl["glDisable"](GL_DITHER)
        for name, axis_u, axis_v in poses:
            gl['glUniform1i'](mode,0)
            normal = (axis_u[1] * axis_v[2] - axis_u[2] * axis_v[1],
                      axis_u[2] * axis_v[0] - axis_u[0] * axis_v[2],
                      axis_u[0] * axis_v[1] - axis_u[1] * axis_v[0])
            matrix_rows = ((*axis_u, 0.0), (*axis_v, 0.0), (*normal, 0.0), (0.0, 0.0, 0.0, 1.0))
            matrix = (ctypes.c_float * 16)(*(matrix_rows[row][column]
                for column in range(4) for row in range(4)))
            values = []
            for u, v, tex_u, tex_v in corners:
                values.extend(((u - 0.5) * 1.8 * axis_u[0] + (v - 0.5) * 1.8 * axis_v[0],
                               (u - 0.5) * 1.8 * axis_u[1] + (v - 0.5) * 1.8 * axis_v[1],
                               (u - 0.5) * 1.8 * axis_u[2] + (v - 0.5) * 1.8 * axis_v[2],
                               tex_u, tex_v))
            vertex_data = (ctypes.c_float * len(values))(*values)
            gl["glBindBuffer"](GL_UNIFORM_BUFFER, dynamic_buffer.value)
            dynamic_values = (ctypes.c_float * 40)(
                *matrix, *identity, 1, 1, 1, 1, 0, 0, 0, 0)
            gl["glBufferData"](GL_UNIFORM_BUFFER, ctypes.sizeof(dynamic_values), dynamic_values,
                                GL_STATIC_DRAW)
            gl["glBindBuffer"](GL_ARRAY_BUFFER, vbo.value)
            gl["glBufferData"](GL_ARRAY_BUFFER, ctypes.sizeof(vertex_data), vertex_data, GL_STATIC_DRAW)
            gl["glClearColor"](0.0, 0.0, 0.0, 0.0)
            gl["glClear"](GL_COLOR_BUFFER_BIT)
            gl["glDrawArrays"](GL_TRIANGLES, 0, 6)
            pixels = (ctypes.c_ubyte * (32 * 32 * 4))()
            gl["glReadPixels"](0, 0, 32, 32, GL_RGBA, GL_UNSIGNED_BYTE, pixels)

            def pixel(x: int, y: int) -> tuple[int, int]:
                offset = (y * 32 + x) * 4
                return pixels[offset], pixels[offset + 1]

            left, right = pixel(5, 16), pixel(26, 16)
            bottom, top = pixel(16, 5), pixel(16, 26)
            center = pixel(16, 16)
            if left[0] > 45 or right[0] < 210 or right[0] - left[0] < 165:
                raise ShaderCheckError(f"Nexus portal UV U axis collapsed for {name}: {left} -> {right}")
            if bottom[1] > 45 or top[1] < 210 or top[1] - bottom[1] < 165:
                raise ShaderCheckError(f"Nexus portal UV V axis collapsed for {name}: {bottom} -> {top}")
            if any(abs(value - 128) > 24 for value in center):
                raise ShaderCheckError(f"Nexus portal UV center is not (0.5,0.5) for {name}: {center}")
            gl['glUniform1i'](mode,1);gl['glDrawArrays'](GL_TRIANGLES,0,6)
            marker=(ctypes.c_ubyte*4)();gl['glReadPixels'](16,16,1,1,GL_RGBA,GL_UNSIGNED_BYTE,marker)
            if marker[2]<250 or marker[0]>1 or marker[1]>1:
                raise ShaderCheckError(f'Nexus cache material/origin invalid for {name}: {list(marker)}')
        print("PASS: actual item.vsh preserves both Nexus portal UV axes across 2 batched item poses")
    finally:
        gl["glUseProgram"](0)
        gl["glBindVertexArray"](0)
        gl["glBindFramebuffer"](GL_FRAMEBUFFER, 0)
        gl["glDeleteVertexArrays"](1, ctypes.byref(vao))
        gl["glDeleteBuffers"](1, ctypes.byref(vbo))
        gl["glDeleteBuffers"](1, ctypes.byref(dynamic_buffer))
        gl["glDeleteBuffers"](1, ctypes.byref(projection_buffer))
        gl["glDeleteFramebuffers"](1, ctypes.byref(framebuffer))
        gl["glDeleteTextures"](1, ctypes.byref(output_texture))
        gl["glDeleteTextures"](1, ctypes.byref(atlas))


def read_scope_png(path: Path) -> tuple[int, int, bytes]:
    """Decode the generated scope PNG using only the checker standard library."""
    data = path.read_bytes()
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise ShaderCheckError(f"generated scope overlay is not a PNG: {path}")
    width = height = bit_depth = color_type = None
    compressed = bytearray()
    palette = transparency = None
    offset = 8
    while offset < len(data):
        length = struct.unpack_from(">I", data, offset)[0]
        kind = data[offset + 4:offset + 8]
        payload = data[offset + 8:offset + 8 + length]
        offset += 12 + length
        if kind == b"IHDR":
            width, height, bit_depth, color_type, compression, filtering, interlace = struct.unpack(">IIBBBBB", payload)
            if bit_depth != 8 or interlace != 0 or compression != 0 or filtering != 0:
                raise ShaderCheckError("generated scope PNG must use non-interlaced 8-bit PNG encoding")
        elif kind == b"IDAT":
            compressed.extend(payload)
        elif kind == b"PLTE":
            palette = payload
        elif kind == b"tRNS":
            transparency = payload
        elif kind == b"IEND":
            break
    channels = {2: 3, 3: 1, 6: 4}.get(color_type)
    if width != 256 or height != 256 or channels is None or (color_type == 3 and not palette):
        raise ShaderCheckError("generated scope PNG must be a 256x256 RGB, indexed, or RGBA image")
    raw = zlib.decompress(compressed)
    stride = width * channels
    rows: list[bytes] = []
    prior = bytearray(stride)
    cursor = 0
    for _ in range(height):
        filter_type = raw[cursor]
        cursor += 1
        row = bytearray(raw[cursor:cursor + stride])
        cursor += stride
        for i in range(stride):
            left = row[i - channels] if i >= channels else 0
            above = prior[i]
            upper_left = prior[i - channels] if i >= channels else 0
            if filter_type == 1:
                row[i] = (row[i] + left) & 255
            elif filter_type == 2:
                row[i] = (row[i] + above) & 255
            elif filter_type == 3:
                row[i] = (row[i] + ((left + above) >> 1)) & 255
            elif filter_type == 4:
                p = left + above - upper_left
                pa, pb, pc = abs(p - left), abs(p - above), abs(p - upper_left)
                predictor = left if pa <= pb and pa <= pc else above if pb <= pc else upper_left
                row[i] = (row[i] + predictor) & 255
            elif filter_type != 0:
                raise ShaderCheckError(f"unsupported PNG filter {filter_type} in scope overlay")
        rows.append(bytes(row))
        prior = row
    rgba = bytearray(width * height * 4)
    for y, row in enumerate(rows):
        for x in range(width):
            dst = (y * width + x) * 4
            if color_type == 6:
                rgba[dst:dst + 4] = row[x * 4:x * 4 + 4]
            elif color_type == 2:
                rgba[dst:dst + 3] = row[x * 3:x * 3 + 3]
                rgba[dst + 3] = 255
            else:
                index = row[x]
                rgba[dst:dst + 3] = palette[index * 3:index * 3 + 3]
                rgba[dst + 3] = transparency[index] if transparency and index < len(transparency) else 255
    return width, height, bytes(rgba)


def check_scope_zoom_readback(context, compiler: ShaderCompiler, source_root: Path) -> None:
    """Verify pixel-exact scene preservation and native spyglass texel mapping."""
    fragment_path = source_root / "assets/govnoshevanie2/shaders/post/scope_zoom.fsh"
    fragment = fragment_path.read_text(encoding="utf-8")
    effect = json.loads((source_root / "assets/govnoshevanie2/post_effect/scope_zoom.json").read_text(encoding="utf-8"))
    texture_inputs = [value for value in effect["passes"][0]["inputs"] if "location" in value]
    expected_input = {"sampler_name": "Scope", "location": "govnoshevanie2:spyglass_scope",
                      "width": 256, "height": 256, "bilinear": False}
    if texture_inputs != [expected_input]:
        raise ShaderCheckError("scope post effect must point-sample the generated native 256x256 overlay")
    generated_scope = source_root.parents[2] / "build/resources/main/assets/govnoshevanie2/textures/effect/spyglass_scope.png"
    scope_width, scope_height, scope_pixels = read_scope_png(generated_scope)
    required_shader_ops = (
        "texelFetch(InSampler, pixel, 0)", "texelFetch(ScopeSampler, sourcePixel, 0)",
        "int(float(min(screenSize.x, screenSize.y)) * 1.125)",
        "screenSize.y - 1 - pixel.y", "sourcePixel.y = min(255",
    )
    if any(operation not in fragment for operation in required_shader_ops) or "fovPayload" in fragment or "crop" in fragment:
        raise ShaderCheckError("scope shader must preserve same-pixel scene color and map the native centered overlay")
    vertex = """#version 330
    void main() {
        vec2 p = gl_VertexID == 0 ? vec2(-1.0, -1.0) :
                 gl_VertexID == 1 ? vec2(3.0, -1.0) : vec2(-1.0, 3.0);
        gl_Position = vec4(p, 0.0, 1.0);
    }
    """
    program = compiler.check_program("scope native overlay readback", vertex, fragment, keep=True)
    gl = context.functions
    vao, framebuffer, output_texture, input_texture, scope_texture = (ctypes.c_uint() for _ in range(5))
    gl["glGenVertexArrays"](1, ctypes.byref(vao))
    gl["glGenFramebuffers"](1, ctypes.byref(framebuffer))
    gl["glGenTextures"](1, ctypes.byref(output_texture))
    gl["glGenTextures"](1, ctypes.byref(input_texture))
    gl["glGenTextures"](1, ctypes.byref(scope_texture))
    if not all((vao.value, framebuffer.value, output_texture.value, input_texture.value, scope_texture.value)):
        raise UnsupportedGL("OpenGL could not allocate scope native overlay readback objects")
    try:
        gl["glBindVertexArray"](vao.value)
        gl["glBindFramebuffer"](GL_FRAMEBUFFER, framebuffer.value)
        gl["glActiveTexture"](GL_TEXTURE0)
        gl["glBindTexture"](GL_TEXTURE_2D, output_texture.value)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        gl["glFramebufferTexture2D"](GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, output_texture.value, 0)
        gl["glBindTexture"](GL_TEXTURE_2D, input_texture.value)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        gl["glActiveTexture"](GL_TEXTURE0 + 1)
        gl["glBindTexture"](GL_TEXTURE_2D, scope_texture.value)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        scope_upload = (ctypes.c_ubyte * len(scope_pixels)).from_buffer_copy(scope_pixels)
        gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, scope_width, scope_height, 0, GL_RGBA,
                           GL_UNSIGNED_BYTE, scope_upload)
        gl["glActiveTexture"](GL_TEXTURE0)
        gl["glUseProgram"](program)
        gl["glUniform1i"](gl["glGetUniformLocation"](program, b"InSampler"), 0)
        gl["glUniform1i"](gl["glGetUniformLocation"](program, b"ScopeSampler"), 1)
        gl["glDisable"](GL_DITHER)

        for width, height in ((960, 540), (540, 960)):
            gl["glBindTexture"](GL_TEXTURE_2D, output_texture.value)
            gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, None)
            if gl["glCheckFramebufferStatus"](GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE:
                raise UnsupportedGL("scope native overlay framebuffer is incomplete")
            gl["glActiveTexture"](GL_TEXTURE0)
            gl["glBindTexture"](GL_TEXTURE_2D, input_texture.value)
            source = bytearray(width * height * 4)
            for y in range(height):
                for x in range(width):
                    offset = (y * width + x) * 4
                    source[offset:offset + 4] = bytes((x & 255, y & 255, (x * 13 + y * 7) & 255, 255))
            upload = (ctypes.c_ubyte * len(source)).from_buffer_copy(source)
            gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, upload)
            gl["glFramebufferTexture2D"](GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, output_texture.value, 0)
            if gl["glCheckFramebufferStatus"](GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE:
                raise UnsupportedGL("scope native overlay framebuffer is incomplete")
            gl["glViewport"](0, 0, width, height)
            gl["glDrawArrays"](GL_TRIANGLES, 0, 3)

            extent = int(min(width, height) * 1.125)
            origin_x, origin_y = int((width - extent) / 2), int((height - extent) / 2)
            test_points = {
                (0, 0), (width - 1, height - 1), (width // 2, height // 2),
                (max(0, origin_x - 1), height // 2), (max(0, origin_x), height // 2),
                (min(width - 1, origin_x + extent - 1), height // 2),
                (min(width - 1, origin_x + extent), height // 2),
                (width // 2, max(0, origin_y)),
                (width // 2, min(height - 1, origin_y + extent - 1)),
            }
            for x, y in test_points:
                top_y = height - 1 - y
                local_x, local_y = x - origin_x, top_y - origin_y
                if local_x < 0 or local_y < 0 or local_x >= extent or local_y >= extent:
                    expected = (0, 0, 0, 255)
                else:
                    sx = min(255, ((local_x * 2 + 1) * scope_width) // (extent * 2))
                    sy = min(255, ((local_y * 2 + 1) * scope_height) // (extent * 2))
                    texel = (sy * scope_width + sx) * 4
                    alpha = scope_pixels[texel + 3] / 255.0
                    world = (x & 255, y & 255, (x * 13 + y * 7) & 255)
                    expected = tuple(round(world[i] * (1.0 - alpha) + scope_pixels[texel + i] * alpha)
                                     for i in range(3)) + (255,)
                actual_buffer = (ctypes.c_ubyte * 4)()
                gl["glReadPixels"](x, y, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, actual_buffer)
                actual = tuple(actual_buffer)
                if any(abs(a - e) > 1 for a, e in zip(actual, expected)):
                    raise ShaderCheckError(
                        f"scope overlay {width}x{height} at {(x, y)} sampled {actual}, expected {expected}"
                    )
        print("PASS: scope overlay preserves same-pixel scene color and point-samples native PNG in landscape and portrait")
    finally:
        gl["glUseProgram"](0)
        gl["glBindVertexArray"](0)
        gl["glBindFramebuffer"](GL_FRAMEBUFFER, 0)
        gl["glDeleteVertexArrays"](1, ctypes.byref(vao))
        gl["glDeleteFramebuffers"](1, ctypes.byref(framebuffer))
        gl["glDeleteTextures"](1, ctypes.byref(output_texture))
        gl["glDeleteTextures"](1, ctypes.byref(input_texture))
        gl["glDeleteTextures"](1, ctypes.byref(scope_texture))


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
        gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 8, 8, 0, GL_RGBA, GL_UNSIGNED_BYTE, None)
        gl["glFramebufferTexture2D"](GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0,
                                      GL_TEXTURE_2D, output_texture.value, 0)
        if gl["glCheckFramebufferStatus"](GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE:
            raise UnsupportedGL("scope composite framebuffer is incomplete")

        scene = (ctypes.c_ubyte * 256)()
        bloom = (ctypes.c_ubyte * 256)()
        outline = (ctypes.c_ubyte * 256)()
        for offset in range(0, 256, 4):
            scene[offset:offset + 4] = (26, 13, 38, 255)
            bloom[offset:offset + 4] = (127, 127, 127, 255)
        header_pixels = tuple(((y * 8 + x) * 4) for x, y in ((3, 3), (4, 3), (3, 4), (4, 4)))
        for offset in header_pixels:
            outline[offset:offset + 4] = (17, 233, 199, 250)
        target = (5 * 8 + 4) * 4
        outline[target:target + 4] = (255, 85, 255, 255)  # LIGHT_PURPLE team outline outside the reservation.
        ore_target = (5 * 8 + 5) * 4
        outline[ore_target:ore_target + 4] = (255, 85, 255, 248)  # Active-only private ore mask.
        images = (scene, bloom, outline)
        gl["glViewport"](0, 0, 8, 8)
        gl["glDisable"](GL_DITHER)
        for unit, texture in enumerate(inputs):
            gl["glActiveTexture"](GL_TEXTURE0 + unit)
            gl["glBindTexture"](GL_TEXTURE_2D, texture)
            gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
            gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
            gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 8, 8, 0, GL_RGBA,
                               GL_UNSIGNED_BYTE, images[unit])
        gl["glFramebufferTexture2D"](GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0,
                                      GL_TEXTURE_2D, inputs[2], 0)
        diagnostic = (ctypes.c_ubyte * 4)()
        gl["glReadPixels"](3, 3, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, diagnostic)
        if tuple(diagnostic) != (17, 233, 199, 250):
            raise ShaderCheckError(f"scope outline control marker upload mismatch: {tuple(diagnostic)}")
        gl["glReadPixels"](4, 5, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, diagnostic)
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
        screen_size = (ctypes.c_float * 2)(8.0, 8.0)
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

        def draw(control_enabled: bool, x: int = 4, y: int = 5) -> tuple[int, int, int, int]:
            outline[target:target + 4] = (255, 85, 255, 255)
            if not control_enabled:
                for offset in header_pixels:
                    outline[offset:offset + 4] = (0, 0, 0, 0)
            else:
                for offset in header_pixels:
                    outline[offset:offset + 4] = (17, 233, 199, 250)
            gl["glActiveTexture"](GL_TEXTURE0 + 2)
            gl["glBindTexture"](GL_TEXTURE_2D, inputs[2])
            gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 8, 8, 0, GL_RGBA,
                               GL_UNSIGNED_BYTE, outline)
            gl["glDrawArrays"](GL_TRIANGLES, 0, 3)
            result = (ctypes.c_ubyte * 4)()
            gl["glReadPixels"](x, y, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, result)
            return tuple(result)

        center_scene = draw(True, 3, 3)
        if center_scene != (round((26 / 255 + 127 / 255 * 0.85) * 255),
                            round((13 / 255 + 127 / 255 * 0.85) * 255),
                            round((38 / 255 + 127 / 255 * 0.85) * 255), 255):
            raise ShaderCheckError(f"scope composite altered center scene for the controller marker: {center_scene}")
        for point in ((4, 3), (3, 4), (4, 4)):
            if draw(True, *point) != center_scene:
                raise ShaderCheckError(f"scope composite altered scene under reserved marker pixel {point}")
        scope_pixel = draw(True)
        ordinary_pixel = draw(False)
        inactive_header = draw(False, 3, 3)
        ore_pixel = draw(False, 5, 5)
        # At (4,4) the exact spiral helper is bright. This distinguishes its lilac fill
        # from both the normal scene+bloom value and a scope pixel with bloom added.
        expected_normal = (round((26 / 255 + 127 / 255 * 0.85) * 255),
                           round((13 / 255 + 127 / 255 * 0.85) * 255),
                           round((38 / 255 + 127 / 255 * 0.85) * 255), 255)
        if any(abs(ordinary_pixel[i] - expected_normal[i]) > 1 for i in range(4)):
            raise ShaderCheckError(f"without a scope control pixel normal scene+bloom changed: {ordinary_pixel}")
        if inactive_header == (17, 233, 199, 250):
            raise ShaderCheckError("scope composite leaked the controller header while inactive")
        if not (26 < scope_pixel[0] < ordinary_pixel[0] and
                13 < scope_pixel[1] < ordinary_pixel[1] and
                38 < scope_pixel[2] < ordinary_pixel[2]):
            raise ShaderCheckError(
                f"scope target did not become lilac scene fill without adding bloom: {scope_pixel}"
            )
        if not (26 < ore_pixel[0] < ordinary_pixel[0] and
                13 < ore_pixel[1] < ordinary_pixel[1] and
                38 < ore_pixel[2] < ordinary_pixel[2]):
            raise ShaderCheckError(
                f"private ore mask was not highlighted without a controller pixel: {ore_pixel}"
            )
        print("PASS: controller gates lilac team-outline fill; normal outline keeps its existing bloom composite")
        print("PASS: active-only private ore mask remains lilac without relying on the controller gate")
    finally:
        gl["glUseProgram"](0)
        gl["glBindVertexArray"](0)
        gl["glBindFramebuffer"](GL_FRAMEBUFFER, 0)
        gl["glDeleteVertexArrays"](1, ctypes.byref(vao))
        gl["glDeleteFramebuffers"](1, ctypes.byref(framebuffer))
        gl["glDeleteTextures"](1, ctypes.byref(output_texture))
        gl["glDeleteTextures"](3, inputs)
        gl["glDeleteBuffers"](1, ctypes.byref(uniform_buffer))


def check_terrain_ore_marker_disabled(source_root: Path) -> None:
    """Reject global alpha-based ore effects; private scope displays own their outline state."""
    paths = (
        source_root / "assets/minecraft/shaders/core/terrain.fsh",
        source_root / "assets/sodium/shaders/blocks/block_layer_opaque.fsh",
        source_root / "assets/nvidium/shaders/terrain/frag.frag",
    )
    for path in paths:
        source = path.read_text(encoding="utf-8")
        if "scope_spiral" in source or "reactingOre" in source:
            raise ShaderCheckError(f"global ore-alpha effect remains in terrain shader: {path}")
    sodium = paths[1].read_text(encoding="utf-8")
    nvidium = paths[2].read_text(encoding="utf-8")
    if "laser_unmark_ordinary_color(fragColor)" not in sodium or "laser_unmark_ordinary_color(fragColor)" not in nvidium:
        raise ShaderCheckError("Sodium/Nvidium terrain can forward an ordinary alpha254 laser signature")
    if "#ifndef OIT_ACCUMULATE" not in sodium or "#ifndef OIT_ACCUMULATE" not in nvidium:
        raise ShaderCheckError("terrain metadata sanitizer must not change accumulated OIT output")
    print("PASS: ordinary terrain alpha cannot activate the scope spiral while idle")


def check_laser_bloom_marker_readback(context, compiler: ShaderCompiler,
                                     source_root: Path, resolver: IncludeResolver) -> None:
    """Exercise the exact laser metadata gate and restoration in the production passes."""
    vertex = """#version 330
    void main() {
        vec2 p = gl_VertexID == 0 ? vec2(-1.0, -1.0) :
                 gl_VertexID == 1 ? vec2(3.0, -1.0) : vec2(-1.0, 3.0);
        gl_Position = vec4(p, 0.0, 1.0);
    }
    """
    extract_source = read_shader(
        source_root / "assets/govnoshevanie2/shaders/post/laser_bloom_extract.fsh",
        "laser bloom extract readback", resolver)
    composite_source = read_shader(
        source_root / "assets/govnoshevanie2/shaders/post/laser_bloom_composite.fsh",
        "laser bloom composite readback", resolver)
    extract = compiler.check_program("laser bloom extract marker readback", vertex, extract_source, keep=True)
    composite = compiler.check_program("laser bloom composite marker readback", vertex, composite_source, keep=True)
    combine_source=read_shader(source_root / "assets/govnoshevanie2/shaders/post/laser_bloom_combine.fsh",
                               "laser bloom exposure readback", resolver)
    combine=compiler.check_program("laser bloom exposure readback",vertex,combine_source,keep=True)
    gl = context.functions
    vao, framebuffer = ctypes.c_uint(), ctypes.c_uint()
    textures = (ctypes.c_uint * 4)()
    gl["glGenVertexArrays"](1, ctypes.byref(vao))
    gl["glGenFramebuffers"](1, ctypes.byref(framebuffer))
    gl["glGenTextures"](4, textures)
    if not vao.value or not framebuffer.value or not all(textures):
        raise UnsupportedGL("OpenGL could not allocate laser bloom readback objects")
    try:
        gl["glBindVertexArray"](vao.value)
        gl["glBindFramebuffer"](GL_FRAMEBUFFER, framebuffer.value)
        gl["glBindTexture"](GL_TEXTURE_2D, textures[3])
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 1, 1, 0, GL_RGBA, GL_UNSIGNED_BYTE, None)
        gl["glFramebufferTexture2D"](GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0,
                                      GL_TEXTURE_2D, textures[3], 0)
        if gl["glCheckFramebufferStatus"](GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE:
            raise UnsupportedGL("laser bloom marker framebuffer is incomplete")
        gl["glViewport"](0, 0, 1, 1)
        gl["glDisable"](GL_DITHER)
        for unit in range(3):
            gl["glActiveTexture"](GL_TEXTURE0 + unit)
            gl["glBindTexture"](GL_TEXTURE_2D, textures[unit])
            gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
            gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)

        def draw(program: int, scene_pixel: tuple[int, int, int, int], depth: int,
                 bloom_pixel=(0, 0, 0, 0)) -> tuple[int, int, int, int]:
            gl["glUseProgram"](program)
            gl["glBindFramebuffer"](GL_FRAMEBUFFER, framebuffer.value)
            gl["glFramebufferTexture2D"](GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0,
                                          GL_TEXTURE_2D, textures[3], 0)
            for unit, name in enumerate(("SceneSampler", "DepthSampler", "BloomSampler")):
                location = gl["glGetUniformLocation"](program, name.encode("ascii"))
                if location >= 0:
                    gl["glUniform1i"](location, unit)
            for name in (b"SmallBloomSampler",b"NearBloomSampler"):
                location=gl["glGetUniformLocation"](program,name)
                if location>=0:gl["glUniform1i"](location,0)
            inputs = (scene_pixel, (depth, 0, 0, 255), bloom_pixel)
            for unit, pixel in enumerate(inputs):
                gl["glActiveTexture"](GL_TEXTURE0 + unit)
                data = (ctypes.c_ubyte * 4)(*pixel)
                gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 1, 1, 0, GL_RGBA,
                                    GL_UNSIGNED_BYTE, data)
            gl["glDrawArrays"](GL_TRIANGLES, 0, 3)
            result = (ctypes.c_ubyte * 4)()
            gl["glReadPixels"](0, 0, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, result)
            return tuple(result)

        for effect_id in (1, 2, 3, *range(5, 25), 40, 41, 44, 45):
            marker = (254, effect_id, 255, 254)
            extracted = draw(extract, marker, 255)
            if not any(extracted[:3]):
                raise ShaderCheckError(f"valid laser marker ID {effect_id} did not extract: {extracted}")
        for ordinary in ((254, 1, 255, 255), (253, 1, 255, 255), (253, 1, 255, 254), (252, 1, 255, 254), (254, 250, 255, 254),
                         (20, 1, 255, 254), (254, 0, 255, 254),
                         (254, 4, 255, 254),
                         *((254, 1, 255, alpha) for alpha in (1, 2, 4, *range(16, 36)))):
            extracted = draw(extract, ordinary, 255)
            if any(extracted[:3]):
                raise ShaderCheckError(f"ordinary RGBA pixel entered laser bloom extraction: {ordinary} -> {extracted}")
        if any(draw(extract, (254, 1, 255, 254), 0)[:3]):
            raise ShaderCheckError("sky/clear-depth pixel entered laser bloom extraction")

        restored_gradient = draw(composite, (254, 1, 204, 254), 255)
        if restored_gradient != (204, 204, 204, 255):
            raise ShaderCheckError(f"physical link coverage was not restored over its underlay: {restored_gradient}")
        for material in (1, 3, 44):
            edge = draw(composite, (254, material, 8, 254), 255)
            core = draw(composite, (254, material, 255, 254), 255)
            if edge != (8, 8, 8, 255) or core != (255, 255, 255, 255):
                raise ShaderCheckError(f"link material {material} does not share the physical core profile: {edge}/{core}")
        for material in (2, 5, 24):
            edge = draw(composite, (254, material, 8, 254), 255)
            core = draw(composite, (254, material, 255, 254), 255)
            far_edge = draw(composite, (254, material, 8, 254), 64)
            if max(edge[:3]) != 255 or max(edge[:3]) - min(edge[:3]) < 80:
                raise ShaderCheckError(f"laser material {material} has a dark or colorless near edge: {edge}")
            if core != (255, 255, 255, 255) or far_edge != edge:
                raise ShaderCheckError(f"laser material {material} lost its white core or changed with depth: {core}/{far_edge}")
        linked_core = draw(composite, (254, 44, 255, 254), 255)
        if linked_core != (255, 255, 255, 255):
            raise ShaderCheckError(f"linked barrel green core was not restored: {linked_core}")
        phantom_core = draw(composite, (254, 45, 20, 254), 255)
        if phantom_core != (12, 6, 20, 255):
            raise ShaderCheckError(f"phantom miner core was not kept faint purple: {phantom_core}")
        linked_glow = draw(extract, (254, 44, 255, 254), 255)
        phantom_glow = draw(extract, (254, 45, 255, 254), 255)
        if linked_glow != (98, 255, 135, 255) or phantom_glow != (39, 27, 51, 51):
            raise ShaderCheckError(f"new beam bloom strengths are not isolated: green={linked_glow}, phantom={phantom_glow}")
        restored_star = draw(composite, (254, 40, 204, 254), 255)
        if restored_star[:3] != (204, 28, 24) or restored_star[3] != 255:
            raise ShaderCheckError(f"casting-star pulse/fog brightness was not restored: {restored_star}")
        ordinary_sky = (24, 18, 30, 255)
        if draw(composite, ordinary_sky, 0) != ordinary_sky:
            raise ShaderCheckError("unmarked sky changed when the bloom texture was black")
        for hue in ((255,35,30),(255,235,36),(15,225,255)):
            # Bloom targets carry sqrt-encoded radiance, not linear display RGB.
            encoded_hue=tuple(round(255*math.sqrt(channel/255)) for channel in hue)
            combined=draw(combine,(*encoded_hue,255),255)
            if combined[3]!=255 or any(abs(combined[i]-hue[i])>1 for i in range(3)):
                raise ShaderCheckError(f"RGBA8 bloom combine clipped its hue at high exposure: {hue} -> {combined}")
            exposed=draw(composite,(0,0,0,255),255,(*hue,221))
            expected=tuple(round(channel*221/255) for channel in hue)
            if any(abs(exposed[i]-expected[i])>1 for i in range(3)):
                raise ShaderCheckError(f"strong bloom changed its hue: {hue} -> {exposed}")
        # A phantom marker overwrites its scene pixel, so the composite restores
        # a translucent-looking core from adjacent background pixels. A closer
        # reversed-depth sample must not leak across the beam's visible edge.
        gl["glBindFramebuffer"](GL_FRAMEBUFFER, framebuffer.value)
        gl["glBindTexture"](GL_TEXTURE_2D, textures[3])
        gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 9, 9, 0, GL_RGBA, GL_UNSIGNED_BYTE, None)
        gl["glFramebufferTexture2D"](GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, textures[3], 0)
        if gl["glCheckFramebufferStatus"](GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE:
            raise UnsupportedGL("phantom translucent-core framebuffer is incomplete")
        background=(220,220,220,255)
        scene_pixels=bytearray(background*81)
        depth_pixels=bytearray((0,0,0,255)*81)
        for y in range(3,6):
            for x in range(3,6):
                offset=(y*9+x)*4
                scene_pixels[offset:offset+4]=(254,45,20,254)
                depth_pixels[offset:offset+4]=(128,0,0,255)
        depth_pixels[(4*9+2)*4:(4*9+2)*4+4]=(255,0,0,255) # closer foreground at radius 2 is excluded
        gl["glUseProgram"](composite)
        for unit, name in enumerate((b"SceneSampler",b"DepthSampler",b"BloomSampler")):
            location=gl["glGetUniformLocation"](composite,name)
            if location>=0:gl["glUniform1i"](location,unit)
        for unit, pixels in enumerate((scene_pixels,depth_pixels,bytearray((0,0,0,0)*81))):
            payload=(ctypes.c_ubyte*len(pixels)).from_buffer_copy(pixels)
            gl["glActiveTexture"](GL_TEXTURE0+unit)
            gl["glBindTexture"](GL_TEXTURE_2D,textures[unit])
            gl["glTexImage2D"](GL_TEXTURE_2D,0,GL_RGBA8,9,9,0,GL_RGBA,GL_UNSIGNED_BYTE,payload)
        gl["glViewport"](0,0,9,9)
        gl["glUseProgram"](composite)
        gl["glDrawArrays"](GL_TRIANGLES,0,3)
        translucent=(ctypes.c_ubyte*4)()
        gl["glReadPixels"](4,4,1,1,GL_RGBA,GL_UNSIGNED_BYTE,translucent)
        if tuple(translucent)!=(215,208,223,255):
            raise ShaderCheckError(f"phantom core did not retain a light underlay at 8% opacity: {tuple(translucent)}")
        print("PASS: laser bloom GPU marker palette, legacy alpha negatives, sky depth, and core/star restoration")
    finally:
        gl["glUseProgram"](0)
        gl["glBindVertexArray"](0)
        gl["glBindFramebuffer"](GL_FRAMEBUFFER, 0)
        gl["glDeleteVertexArrays"](1, ctypes.byref(vao))
        gl["glDeleteFramebuffers"](1, ctypes.byref(framebuffer))
        gl["glDeleteTextures"](4, textures)


def check_laser_item_tint_readback(context, compiler: ShaderCompiler,
                                   source_root: Path, jar: Path, resolver: IncludeResolver) -> None:
    """Run actual item.fsh analytic laser gates with flat pre-lighting metadata."""
    item_fragment = read_minecraft_shader(source_root, jar, "shaders/core/item.fsh", resolver)
    vertex = r"""#version 330
    #extension GL_ARB_separate_shader_objects : require
    #include <minecraft:light.glsl>
    uniform vec3 TestTint;
    uniform vec3 TestNormal;
    uniform vec2 TestAcross;
    uniform float TestRaster;
    layout(location = 0) out float sphericalVertexDistance;
    layout(location = 1) out float cylindricalVertexDistance;
    layout(location = 2) out vec4 vertexColor;
    layout(location = 3) out vec4 lightMapColor;
    layout(location = 4) out vec4 overlayColor;
    layout(location = 5) out vec2 texCoord0;
    layout(location = 7) out vec2 laserPlaneCoord;
    layout(location = 8) flat out ivec3 laserParameters;
    void main() {
        vec2 p = gl_VertexID == 0 ? vec2(-1.0, -1.0) :
                 gl_VertexID == 1 ? vec2(3.0, -1.0) : vec2(-1.0, 3.0);
        gl_Position = vec4(p, 0.0, 1.0);
        sphericalVertexDistance = 0.0;
        cylindricalVertexDistance = 0.0;
        vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, TestNormal,
                                           vec4(TestTint, 1.0));
        laserParameters = ivec3(round(TestTint * 255.0));
        laserPlaneCoord = TestAcross;
        if (TestRaster > 0.0) laserPlaneCoord = vec2(0.0, (p.y - p.x * 0.10 - 0.02) * 16.0);
        lightMapColor = vec4(1.0);
        overlayColor = vec4(0.0, 0.0, 0.0, 1.0);
        texCoord0 = vec2(0.5);
    }
    """
    program = compiler.check_program("laser item tint under native vertex lighting",
                                     resolver.expand(vertex, "laser item lighting vertex"),
                                     resolver.expand(item_fragment, "laser item tint readback"), keep=True)
    gl = context.functions
    vao, framebuffer, output_texture, input_texture = (ctypes.c_uint() for _ in range(4))
    transform_buffer, fog_buffer, lighting_buffer = (ctypes.c_uint() for _ in range(3))
    gl["glGenVertexArrays"](1, ctypes.byref(vao))
    gl["glGenFramebuffers"](1, ctypes.byref(framebuffer))
    gl["glGenTextures"](1, ctypes.byref(output_texture))
    gl["glGenTextures"](1, ctypes.byref(input_texture))
    gl["glGenBuffers"](1, ctypes.byref(transform_buffer))
    gl["glGenBuffers"](1, ctypes.byref(fog_buffer))
    gl["glGenBuffers"](1, ctypes.byref(lighting_buffer))
    if not all((vao.value, framebuffer.value, output_texture.value, input_texture.value,
                transform_buffer.value, fog_buffer.value, lighting_buffer.value)):
        raise UnsupportedGL("OpenGL could not allocate laser item tint readback objects")
    try:
        gl["glBindVertexArray"](vao.value)
        gl["glBindFramebuffer"](GL_FRAMEBUFFER, framebuffer.value)
        gl["glBindTexture"](GL_TEXTURE_2D, output_texture.value)
        for pname in (GL_TEXTURE_MIN_FILTER, GL_TEXTURE_MAG_FILTER):
            gl["glTexParameteri"](GL_TEXTURE_2D, pname, GL_NEAREST)
        gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 1, 1, 0, GL_RGBA, GL_UNSIGNED_BYTE, None)
        gl["glFramebufferTexture2D"](GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0,
                                      GL_TEXTURE_2D, output_texture.value, 0)
        if gl["glCheckFramebufferStatus"](GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE:
            raise UnsupportedGL("laser item tint framebuffer is incomplete")
        gl["glViewport"](0, 0, 1, 1)
        gl["glDisable"](GL_DITHER)
        gl["glDisable"](0x0BE2)  # GL_BLEND: read the fragment output without blending.
        gl["glActiveTexture"](GL_TEXTURE0)
        gl["glBindTexture"](GL_TEXTURE_2D, input_texture.value)
        for pname in (GL_TEXTURE_MIN_FILTER, GL_TEXTURE_MAG_FILTER):
            gl["glTexParameteri"](GL_TEXTURE_2D, pname, GL_NEAREST)

        transforms = (ctypes.c_float * 40)(*([0.0] * 40))
        transforms[32:36] = (1.0, 1.0, 1.0, 1.0)
        fog = (ctypes.c_float * 12)(*([0.0] * 12))
        # Two std140 vec3 directions, each padded to a vec4 slot. This yields
        # native mix-light scales .4, .65 and 1 across representative normals.
        lighting = (ctypes.c_float * 8)(0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0)
        for buffer, payload in ((transform_buffer, transforms), (fog_buffer, fog),
                                (lighting_buffer, lighting)):
            gl["glBindBuffer"](GL_UNIFORM_BUFFER, buffer.value)
            gl["glBufferData"](GL_UNIFORM_BUFFER, ctypes.sizeof(payload), payload, GL_STATIC_DRAW)

        for block_name, binding, buffer in ((b"DynamicTransforms", 0, transform_buffer),
                                            (b"Fog", 1, fog_buffer), (b"Lighting", 2, lighting_buffer)):
            index = gl["glGetUniformBlockIndex"](program, block_name)
            if index == 0xFFFFFFFF:
                raise ShaderCheckError(f"item tint readback lost required block {block_name.decode()}")
            gl["glUniformBlockBinding"](program, index, binding)
            gl["glBindBufferBase"](GL_UNIFORM_BUFFER, binding, buffer.value)

        gl["glUseProgram"](program)
        sampler = gl["glGetUniformLocation"](program, b"Sampler0")
        gl["glUniform1i"](sampler, 0)
        tint_location = gl["glGetUniformLocation"](program, b"TestTint")
        normal_location = gl["glGetUniformLocation"](program, b"TestNormal")
        across_location = gl["glGetUniformLocation"](program, b"TestAcross")
        normal_cases = (
            ("-X", (-1.0, 0.0, 0.0), 0.4), ("+X", (1.0, 0.0, 0.0), 0.4),
            ("-Y", (0.0, -1.0, 0.0), 0.4), ("+Y", (0.0, 1.0, 0.0), 1.0),
            ("-Z", (0.0, 0.0, -1.0), 0.4), ("+Z", (0.0, 0.0, 1.0), 0.4),
            ("angled-.65", (math.sqrt(1.0 - (0.25 / 1.2) ** 2), 0.25 / 1.2, 0.0), 0.65),
        )

        def draw(texel: tuple[int, int, int, int], tint: tuple[int, int, int],
                 normal: tuple[float, float, float], across: float = 0.0) -> tuple[int, int, int, int]:
            source = (ctypes.c_ubyte * 4)(*texel)
            gl["glActiveTexture"](GL_TEXTURE0)
            gl["glBindTexture"](GL_TEXTURE_2D, input_texture.value)
            gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 1, 1, 0, GL_RGBA, GL_UNSIGNED_BYTE, source)
            gl["glClearColor"](0.0, 0.0, 0.0, 0.0)
            gl["glClear"](GL_COLOR_BUFFER_BIT)
            gl["glUniform3f"](tint_location, *(channel / 255.0 for channel in tint))
            gl["glUniform3f"](normal_location, *normal)
            gl["glUniform2f"](across_location, 0.0, across)
            gl["glDrawArrays"](GL_TRIANGLES, 0, 3)
            result = (ctypes.c_ubyte * 4)()
            gl["glReadPixels"](0, 0, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, result)
            return tuple(result)

        textures = (
            ("red", (255, 35, 30, 255), (251, 64, 64), 1),
            ("cyan", (15, 225, 255, 255), (250, 64, 64), 2),
            ("yellow", (255, 235, 36, 255), (249, 64, 64), 3),
            ("linked barrel green", (38, 255, 72, 255), (252, 64, 64), 44),
            ("phantom purple", (152, 72, 255, 255), (253, 64, 64), 45),
        )
        cases = 0
        for name, texel, tint, effect_id in textures:
            for normal_name, normal, light_scale in normal_cases:
                marker = draw(texel, tint, normal)
                expected_center = 20 if effect_id == 45 else 255
                if marker != (254, effect_id, expected_center, 254):
                    raise ShaderCheckError(f"{name} laser tint failed under {normal_name} light {light_scale}: {marker}")
                cases += 1
            for across in (0.12, 0.16, 0.20, 0.24, 0.28, 0.31):
                t = (across - 0.12) / 0.20
                core = 1.0 - t if effect_id in (1, 3, 44) else 1.0 - (3.0 * t * t - 2.0 * t * t * t)
                expected = math.floor(255.0 * core * (0.08 if effect_id == 45 else 1.0) + 0.5)
                marker = draw(texel, tint, (0.0, 1.0, 0.0), across)
                if effect_id == 45 and expected == 0:
                    if marker[3] == 254:
                        raise ShaderCheckError("phantom edge emitted a visible zero-strength material marker")
                    cases += 1
                    continue
                if marker[0] != 254 or marker[1] != effect_id or marker[3] != 254 or abs(marker[2] - expected) > 1:
                    raise ShaderCheckError(f"{name} analytic profile at across={across}: {marker}, expected B={expected}")
                cases += 1
            outside = draw(texel, tint, (0.0, 1.0, 0.0), 1.01)
            if outside[3] == 254:
                raise ShaderCheckError(f"{name} analytic beam did not discard outside its width: {outside}")
            boundary = draw(texel, tint, (0.0, 1.0, 0.0), 0.32)
            if boundary[3] == 254:
                raise ShaderCheckError(f"{name} analytic beam retained its marker at the outer boundary: {boundary}")
        absorption_texel = (14, 52, 91, 255)
        for stage in range(20):
            hue_t = stage / 19.0
            hue_max = max(27 + (255 - 27) * hue_t,
                          62 + (138 - 62) * hue_t,
                          104 + (32 - 104) * hue_t)
            tint = (160 + stage, 64, 64)
            for normal_name, normal, light_scale in normal_cases:
                marker = draw(absorption_texel, tint, normal)
                expected_center = 255
                if marker != (254, 5 + stage, expected_center, 254):
                    raise ShaderCheckError(f"absorption stage {stage} tint failed under {normal_name} light {light_scale}: {marker}")
                cases += 1
            for across in (0.12, 0.20, 0.28, 0.31):
                t = (across - 0.12) / 0.20
                core = 1.0 - t if effect_id in (1, 3, 44) else 1.0 - (3.0 * t * t - 2.0 * t * t * t)
                expected = math.floor((hue_max + (255-hue_max)*core) * core + 0.5)
                for normal_name, normal, light_scale in normal_cases:
                    marker = draw(absorption_texel, tint, normal, across)
                    if marker[0] != 254 or marker[1] != 5 + stage or marker[3] != 254 or abs(marker[2] - expected) > 1:
                        raise ShaderCheckError(f"absorption analytic profile stage {stage} across={across} under {normal_name}: {marker}, expected B={expected}")
                    cases += 1
        for pulse in (51, 128, 204, 255):
            tint = (255, pulse, 254)
            intensity = pulse
            for normal_name, normal, light_scale in normal_cases:
                marker = draw((254, 35, 30, 255), tint, normal)
                if marker != (254, 40, intensity, 254):
                    raise ShaderCheckError(f"casting-star pulse {pulse} failed under {normal_name} light {light_scale}: {marker}")
                cases += 1
        for pulse in (51, 128, 204, 255):
            for normal_name, normal, light_scale in normal_cases:
                marker = draw((184, 30, 255, 255), (184, pulse, 255), normal)
                if marker != (254, 41, pulse, 254):
                    raise ShaderCheckError(f"Ronin hilt pulse {pulse} failed under {normal_name}: {marker}")
                cases += 1
        for texel, wrong_tint in (((255, 35, 30, 255), (255, 255, 255)),
                                  ((15, 225, 255, 255), (255, 255, 255)),
                                  ((255, 235, 36, 255), (255, 255, 255)),
                                  ((38, 255, 72, 255), (255, 255, 255)),
                                  ((152, 72, 255, 255), (255, 255, 255)),
                                  ((14, 52, 91, 255), (255, 255, 255)),
                                  ((254, 35, 30, 255), (255, 255, 255)),
                                  ((184, 30, 255, 255), (255, 255, 255))):
            ordinary = draw(texel, wrong_tint, (0.0, 1.0, 0.0))
            if ordinary[3] == 254:
                raise ShaderCheckError(f"ordinary/wrong private item tint entered laser bloom: {texel}, {ordinary}")
        for texel, tint, name in (
                ((255, 35, 31, 255), (251, 64, 64), "red"),
                ((16, 225, 255, 255), (250, 64, 64), "cyan"),
                ((255, 235, 37, 255), (249, 64, 64), "yellow"),
                ((38, 255, 73, 255), (252, 64, 64), "linked barrel edge"),
                ((152, 72, 254, 255), (253, 64, 64), "phantom edge"),
                ((14, 52, 92, 255), (160, 64, 64), "absorption")):
            edge = draw(texel, tint, (0.0, 1.0, 0.0))
            if edge[3] == 254:
                raise ShaderCheckError(f"non-core {name} laser edge received a marker: {edge}")
        gl["glActiveTexture"](GL_TEXTURE0)
        gl["glBindTexture"](GL_TEXTURE_2D, input_texture.value)
        payload = (ctypes.c_ubyte * 4)(38, 255, 72, 255)
        gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 1, 1, 0, GL_RGBA, GL_UNSIGNED_BYTE, payload)
        gl["glBindTexture"](GL_TEXTURE_2D, output_texture.value)
        gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 32, 32, 0, GL_RGBA, GL_UNSIGNED_BYTE, None)
        gl["glViewport"](0, 0, 32, 32)
        gl["glActiveTexture"](GL_TEXTURE0)
        gl["glBindTexture"](GL_TEXTURE_2D, input_texture.value)
        gl["glUniform3f"](tint_location, 252 / 255.0, 64 / 255.0, 64 / 255.0)
        gl["glUniform3f"](normal_location, 0.0, 1.0, 0.0)
        gl["glUniform1f"](gl["glGetUniformLocation"](program, b"TestRaster"), 1.0)
        gl["glClear"](GL_COLOR_BUFFER_BIT)
        gl["glDrawArrays"](GL_TRIANGLES, 0, 3)
        raster = (ctypes.c_ubyte * (32 * 32 * 4))()
        gl["glReadPixels"](0, 0, 32, 32, GL_RGBA, GL_UNSIGNED_BYTE, raster)
        for x in range(1, 31):
            if not any(tuple(raster[(y * 32 + x) * 4:(y * 32 + x) * 4 + 2]) == (254, 44) for y in range(32)):
                raise ShaderCheckError(f"subpixel oblique linked-barrel beam has a raster gap at column {x}")
        print("PASS: physical-width oblique green core has no subpixel raster gaps")
        print(f"PASS: actual item.fsh private tints survive {len(normal_cases)} native light normals/scales; {cases} positive material reads and wrong-tint/edge negatives")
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
        gl["glDeleteBuffers"](1, ctypes.byref(lighting_buffer))


def check_sodium_terrain_alpha_sanitizer(context, compiler: ShaderCompiler,
                                         source_root: Path, minecraft_jar: Path,
                                         sodium_jar: Path) -> None:
    """Prove Sodium opaque terrain cannot forward a forged laser alpha tag."""
    resolver = IncludeResolver(source_root, minecraft_jar, (sodium_jar,))
    with zipfile.ZipFile(sodium_jar) as archive:
        version = json.loads(archive.read("fabric.mod.json"))["version"]
    fragment = read_shader(source_root / "assets/sodium/shaders/blocks/block_layer_opaque.fsh",
                           "Sodium terrain laser alpha sanitizer", resolver)
    vertex = r"""#version 330
    #extension GL_ARB_separate_shader_objects : require
    layout(location = 0) out vec4 v_Color;
    layout(location = 1) out vec2 v_TexCoord;
    layout(location = 2) out vec2 v_FragDistance;
    layout(location = 3) out float fadeFactor;
    void main() {
        vec2 p = gl_VertexID == 0 ? vec2(-1.0, -1.0) :
                 gl_VertexID == 1 ? vec2(3.0, -1.0) : vec2(-1.0, 3.0);
        gl_Position = vec4(p, 0.0, 1.0);
        v_Color = vec4(1.0);
        v_TexCoord = p * 0.5 + 0.5;
        v_FragDistance = vec2(0.0);
        fadeFactor = 1.0;
    }
    """
    program = compiler.check_program("Sodium terrain forged alpha254 readback", vertex, fragment, keep=True)
    gl = context.functions
    vao, framebuffer, output_texture, input_texture, uniform_buffer = (ctypes.c_uint() for _ in range(5))
    gl["glGenVertexArrays"](1, ctypes.byref(vao))
    gl["glGenFramebuffers"](1, ctypes.byref(framebuffer))
    gl["glGenTextures"](1, ctypes.byref(output_texture))
    gl["glGenTextures"](1, ctypes.byref(input_texture))
    gl["glGenBuffers"](1, ctypes.byref(uniform_buffer))
    if not all((vao.value, framebuffer.value, output_texture.value, input_texture.value, uniform_buffer.value)):
        raise UnsupportedGL("OpenGL could not allocate Sodium terrain alpha readback objects")
    try:
        gl["glBindVertexArray"](vao.value)
        gl["glBindFramebuffer"](GL_FRAMEBUFFER, framebuffer.value)
        for texture in (output_texture.value, input_texture.value):
            gl["glBindTexture"](GL_TEXTURE_2D, texture)
            gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
            gl["glTexParameteri"](GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
            gl["glTexParameteri"](GL_TEXTURE_2D, 0x2802, 0x812F)
            gl["glTexParameteri"](GL_TEXTURE_2D, 0x2803, 0x812F)
        gl["glBindTexture"](GL_TEXTURE_2D, output_texture.value)
        gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 4, 4, 0, GL_RGBA, GL_UNSIGNED_BYTE, None)
        gl["glFramebufferTexture2D"](GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0,
                                      GL_TEXTURE_2D, output_texture.value, 0)
        if gl["glCheckFramebufferStatus"](GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE:
            raise UnsupportedGL("Sodium terrain alpha framebuffer is incomplete")
        gl["glViewport"](0, 0, 4, 4)
        gl["glDisable"](GL_DITHER)
        gl["glDisable"](0x0BE2)
        # u_Globals: two mat4, FogColor, two fog vec2s, texel size, shrink,
        # fadePeriodInv, and the bool u_UseRGSS. Keep RGSS disabled.
        globals_data = (ctypes.c_float * 48)(*([0.0] * 48))
        globals_data[40:42] = (0.25, 0.25)
        gl["glBindBuffer"](GL_UNIFORM_BUFFER, uniform_buffer.value)
        gl["glBufferData"](GL_UNIFORM_BUFFER, ctypes.sizeof(globals_data), globals_data, GL_STATIC_DRAW)
        gl["glUseProgram"](program)
        globals_index = gl["glGetUniformBlockIndex"](program, b"u_Globals")
        if globals_index == 0xFFFFFFFF:
            raise ShaderCheckError("Sodium terrain shader lost its u_Globals block")
        gl["glUniformBlockBinding"](program, globals_index, 0)
        gl["glBindBufferBase"](GL_UNIFORM_BUFFER, 0, uniform_buffer.value)
        sampler = gl["glGetUniformLocation"](program, b"u_BlockTex")
        gl["glUniform1i"](sampler, 0)
        texel = gl["glGetUniformLocation"](program, b"u_TexelSize")
        if texel >= 0:
            gl["glUniform2f"](texel, 0.25, 0.25)
        forged = bytes((254, 1, 255, 254)) * 16
        data = (ctypes.c_ubyte * len(forged)).from_buffer_copy(forged)
        gl["glActiveTexture"](GL_TEXTURE0)
        gl["glBindTexture"](GL_TEXTURE_2D, input_texture.value)
        gl["glTexImage2D"](GL_TEXTURE_2D, 0, GL_RGBA8, 4, 4, 0, GL_RGBA, GL_UNSIGNED_BYTE, data)
        gl["glClearColor"](0.0, 0.0, 0.0, 0.0)
        gl["glClear"](GL_COLOR_BUFFER_BIT)
        gl["glDrawArrays"](GL_TRIANGLES, 0, 3)
        result = (ctypes.c_ubyte * 4)()
        gl["glReadPixels"](2, 2, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, result)
        if result[3] != 255:
            raise ShaderCheckError(f"Sodium terrain forwarded forged (254,1,255,254) alpha: {tuple(result)}")
        print(f"PASS: Sodium {version} opaque terrain clears forged scene metadata alpha")
    finally:
        gl["glUseProgram"](0)
        gl["glBindVertexArray"](0)
        gl["glBindFramebuffer"](GL_FRAMEBUFFER, 0)
        gl["glDeleteVertexArrays"](1, ctypes.byref(vao))
        gl["glDeleteFramebuffers"](1, ctypes.byref(framebuffer))
        gl["glDeleteTextures"](1, ctypes.byref(output_texture))
        gl["glDeleteTextures"](1, ctypes.byref(input_texture))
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
        check_nexus_portal_uv_readback(context, compiler, source_root, jar, resolver)
        check_scope_control_raster(context, compiler, source_root, jar, resolver)
        check_outline_only_ore_readback(context, compiler, source_root, jar, resolver)
        check_scope_composite_readback(context, compiler, source_root, resolver)
        check_scope_zoom_readback(context, compiler, source_root)
        check_terrain_ore_marker_disabled(source_root)
        check_phase_history_readback(context, compiler, resolver)
        check_laser_bloom_marker_readback(context, compiler, source_root, resolver)
        check_laser_item_tint_readback(context, compiler, source_root, jar, resolver)
        for sodium_jar in sodium_jars:
            check_sodium_terrain_alpha_sanitizer(context, compiler, source_root, jar, sodium_jar)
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
