"""Run a Windows client on a private desktop without taking input focus."""

from __future__ import annotations

import os
import subprocess
import uuid


def run_client(args, cwd=None, stdout=None, stderr=None, timeout=240):
    """Block until a client exits, isolating its windows from the input desktop.

    On Windows, the child gets a fresh desktop on the current window station.
    No desktop or foreground-window switching and no synthetic input are used.
    """
    if os.name != "nt":
        return subprocess.call(args, cwd=cwd, stdout=stdout, stderr=stderr, timeout=timeout)

    import ctypes
    from ctypes import wintypes

    kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
    user32 = ctypes.WinDLL("user32", use_last_error=True)

    class STARTUPINFO(ctypes.Structure):
        _fields_ = [
            ("cb", wintypes.DWORD), ("lpReserved", wintypes.LPWSTR),
            ("lpDesktop", wintypes.LPWSTR), ("lpTitle", wintypes.LPWSTR),
            ("dwX", wintypes.DWORD), ("dwY", wintypes.DWORD),
            ("dwXSize", wintypes.DWORD), ("dwYSize", wintypes.DWORD),
            ("dwXCountChars", wintypes.DWORD), ("dwYCountChars", wintypes.DWORD),
            ("dwFillAttribute", wintypes.DWORD), ("dwFlags", wintypes.DWORD),
            ("wShowWindow", wintypes.WORD), ("cbReserved2", wintypes.WORD),
            ("lpReserved2", ctypes.POINTER(ctypes.c_ubyte)),
            ("hStdInput", wintypes.HANDLE), ("hStdOutput", wintypes.HANDLE),
            ("hStdError", wintypes.HANDLE),
        ]

    class PROCESS_INFORMATION(ctypes.Structure):
        _fields_ = [("hProcess", wintypes.HANDLE), ("hThread", wintypes.HANDLE),
                    ("dwProcessId", wintypes.DWORD), ("dwThreadId", wintypes.DWORD)]

    HANDLE_FLAG_INHERIT = 1
    STARTF_USESTDHANDLES = 0x100
    CREATE_NO_WINDOW = 0x08000000
    BELOW_NORMAL_PRIORITY_CLASS = 0x00004000
    WAIT_OBJECT_0 = 0
    WAIT_TIMEOUT = 258
    INFINITE = 0xFFFFFFFF
    DESKTOP_CREATEWINDOW = 0x0002
    DESKTOP_ENUMERATE = 0x0040
    DESKTOP_READOBJECTS = 0x0001
    DESKTOP_WRITEOBJECTS = 0x0080

    kernel32.GetCurrentProcess.restype = wintypes.HANDLE
    kernel32.GetHandleInformation.argtypes = [wintypes.HANDLE, ctypes.POINTER(wintypes.DWORD)]
    kernel32.SetHandleInformation.argtypes = [wintypes.HANDLE, wintypes.DWORD, wintypes.DWORD]
    kernel32.CreateProcessW.argtypes = [wintypes.LPCWSTR, wintypes.LPWSTR, ctypes.c_void_p,
        ctypes.c_void_p, wintypes.BOOL, wintypes.DWORD, ctypes.c_void_p, wintypes.LPCWSTR,
        ctypes.POINTER(STARTUPINFO), ctypes.POINTER(PROCESS_INFORMATION)]
    kernel32.CreateProcessW.restype = wintypes.BOOL
    kernel32.WaitForSingleObject.argtypes = [wintypes.HANDLE, wintypes.DWORD]
    kernel32.WaitForSingleObject.restype = wintypes.DWORD
    kernel32.GetExitCodeProcess.argtypes = [wintypes.HANDLE, ctypes.POINTER(wintypes.DWORD)]
    kernel32.TerminateProcess.argtypes = [wintypes.HANDLE, wintypes.UINT]
    kernel32.CloseHandle.argtypes = [wintypes.HANDLE]
    user32.CreateDesktopW.argtypes = [wintypes.LPCWSTR, wintypes.LPWSTR, ctypes.c_void_p,
        wintypes.DWORD, wintypes.DWORD, ctypes.c_void_p]
    user32.CreateDesktopW.restype = wintypes.HANDLE
    user32.CloseDesktop.argtypes = [wintypes.HANDLE]

    desktop_name = "CodexClient-" + uuid.uuid4().hex
    desktop = user32.CreateDesktopW(desktop_name, None, None, 0,
        DESKTOP_CREATEWINDOW | DESKTOP_ENUMERATE | DESKTOP_READOBJECTS | DESKTOP_WRITEOBJECTS,
        None)
    if not desktop:
        raise ctypes.WinError(ctypes.get_last_error())

    stream_handles = []
    old_flags = {}
    process_info = PROCESS_INFORMATION()
    try:
        output_handle = wintypes.HANDLE(-1)
        error_handle = wintypes.HANDLE(-1)
        if stdout is not None:
            output_handle = wintypes.HANDLE(msvcrt_get_osfhandle(stdout.fileno()))
            stream_handles.append(output_handle)
        if stderr not in (None, subprocess.STDOUT):
            error_handle = wintypes.HANDLE(msvcrt_get_osfhandle(stderr.fileno()))
            stream_handles.append(error_handle)

        for handle in stream_handles:
            if int(handle.value) in old_flags:
                continue
            flags = wintypes.DWORD()
            if not kernel32.GetHandleInformation(handle, ctypes.byref(flags)):
                raise ctypes.WinError(ctypes.get_last_error())
            old_flags[int(handle.value)] = flags.value & HANDLE_FLAG_INHERIT
            if not kernel32.SetHandleInformation(handle, HANDLE_FLAG_INHERIT, HANDLE_FLAG_INHERIT):
                raise ctypes.WinError(ctypes.get_last_error())

        startup = STARTUPINFO()
        startup.cb = ctypes.sizeof(startup)
        startup.lpDesktop = desktop_name
        if stream_handles:
            startup.dwFlags |= STARTF_USESTDHANDLES
            startup.hStdInput = wintypes.HANDLE(-1)
            startup.hStdOutput = output_handle
            startup.hStdError = error_handle if stderr not in (None, subprocess.STDOUT) else output_handle

        command = subprocess.list2cmdline([os.fspath(a) for a in args])
        command_line = ctypes.create_unicode_buffer(command)
        ok = kernel32.CreateProcessW(None, command_line, None, None, bool(stream_handles),
            CREATE_NO_WINDOW | BELOW_NORMAL_PRIORITY_CLASS, None,
            os.fspath(cwd) if cwd is not None else None,
            ctypes.byref(startup), ctypes.byref(process_info))

        if not ok:
            raise ctypes.WinError(ctypes.get_last_error())

        wait_ms = INFINITE if timeout is None else max(0, int(timeout * 1000))
        result = kernel32.WaitForSingleObject(process_info.hProcess, wait_ms)
        if result == WAIT_TIMEOUT:
            kernel32.TerminateProcess(process_info.hProcess, 1)
            kernel32.WaitForSingleObject(process_info.hProcess, INFINITE)
            raise subprocess.TimeoutExpired(args, timeout)
        if result != WAIT_OBJECT_0:
            raise ctypes.WinError(ctypes.get_last_error())
        exit_code = wintypes.DWORD()
        if not kernel32.GetExitCodeProcess(process_info.hProcess, ctypes.byref(exit_code)):
            raise ctypes.WinError(ctypes.get_last_error())
        return exit_code.value
    finally:
        for handle_value, flags in old_flags.items():
            kernel32.SetHandleInformation(wintypes.HANDLE(handle_value), HANDLE_FLAG_INHERIT, flags)
        if process_info.hProcess:
            code = wintypes.DWORD()
            if kernel32.GetExitCodeProcess(process_info.hProcess, ctypes.byref(code)) and code.value == 259:
                kernel32.TerminateProcess(process_info.hProcess, 1)
                kernel32.WaitForSingleObject(process_info.hProcess, 5000)
        if process_info.hThread:
            kernel32.CloseHandle(process_info.hThread)
        if process_info.hProcess:
            kernel32.CloseHandle(process_info.hProcess)
        user32.CloseDesktop(desktop)


def msvcrt_get_osfhandle(fd):
    import msvcrt
    return msvcrt.get_osfhandle(fd)
