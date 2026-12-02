"""Probe that a client window lives on a private desktop without focus changes."""

import ctypes
import os
import sys
from ctypes import wintypes

from client_process import run_client


if os.name != "nt":
    print("Windows desktop isolation probe skipped on this platform")
    raise SystemExit(0)

user32 = ctypes.WinDLL("user32", use_last_error=True)
kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
user32.OpenInputDesktop.argtypes = [wintypes.DWORD, wintypes.BOOL, wintypes.DWORD]
user32.OpenInputDesktop.restype = wintypes.HANDLE
user32.GetForegroundWindow.restype = wintypes.HWND
user32.GetUserObjectInformationW.argtypes = [wintypes.HANDLE, wintypes.INT,
    ctypes.c_void_p, wintypes.DWORD, ctypes.POINTER(wintypes.DWORD)]
user32.GetUserObjectInformationW.restype = wintypes.BOOL
user32.CloseDesktop.argtypes = [wintypes.HANDLE]
kernel32.GetCurrentThreadId.restype = wintypes.DWORD
user32.GetThreadDesktop.argtypes = [wintypes.DWORD]
user32.GetThreadDesktop.restype = wintypes.HANDLE


def input_desktop_name():
    desktop = user32.OpenInputDesktop(0, False, 0x0001)
    if not desktop:
        raise ctypes.WinError(ctypes.get_last_error())
    try:
        needed = wintypes.DWORD()
        user32.GetUserObjectInformationW(desktop, 2, None, 0, ctypes.byref(needed))
        buffer = ctypes.create_unicode_buffer(needed.value // ctypes.sizeof(ctypes.c_wchar))
        if not user32.GetUserObjectInformationW(desktop, 2, ctypes.byref(buffer), needed,
                                                ctypes.byref(needed)):
            raise ctypes.WinError(ctypes.get_last_error())
        return buffer.value
    finally:
        user32.CloseDesktop(desktop)


foreground_before = user32.GetForegroundWindow()
thread_desktop_before = user32.GetThreadDesktop(kernel32.GetCurrentThreadId())
input_before = input_desktop_name()

child = r'''
import ctypes
from ctypes import wintypes
u=ctypes.WinDLL("user32", use_last_error=True)
k=ctypes.WinDLL("kernel32",use_last_error=True)
k.GetCurrentThreadId.restype=wintypes.DWORD
u.GetThreadDesktop.argtypes=[wintypes.DWORD];u.GetThreadDesktop.restype=wintypes.HANDLE
u.GetUserObjectInformationW.argtypes=[wintypes.HANDLE,ctypes.c_int,ctypes.c_void_p,wintypes.DWORD,ctypes.POINTER(wintypes.DWORD)]
b=ctypes.create_unicode_buffer(256);n=wintypes.DWORD()
assert u.GetUserObjectInformationW(u.GetThreadDesktop(k.GetCurrentThreadId()),2,b,ctypes.sizeof(b),ctypes.byref(n))
assert b.value.startswith("CodexClient-"),b.value
u.CreateWindowExW.argtypes=[wintypes.DWORD,wintypes.LPCWSTR,wintypes.LPCWSTR,wintypes.DWORD,
    ctypes.c_int,ctypes.c_int,ctypes.c_int,ctypes.c_int,wintypes.HWND,wintypes.HMENU,
    wintypes.HINSTANCE,ctypes.c_void_p]
u.CreateWindowExW.restype=wintypes.HWND
u.GetWindowTextLengthW.argtypes=[wintypes.HWND]
u.GetWindowTextLengthW.restype=ctypes.c_int
u.GetWindowTextW.argtypes=[wintypes.HWND,wintypes.LPWSTR,ctypes.c_int]
u.GetWindowTextW.restype=ctypes.c_int
u.EnumDesktopWindows.argtypes=[wintypes.HANDLE,ctypes.c_void_p,wintypes.LPARAM]
u.EnumDesktopWindows.restype=wintypes.BOOL
u.DestroyWindow.argtypes=[wintypes.HWND]
h=u.CreateWindowExW(0,"STATIC","private-client-desktop-probe",0x10CF0000,
    20,20,120,60,None,None,None,None)
if not h: raise ctypes.WinError(ctypes.get_last_error())
found=[]
CALLBACK=ctypes.WINFUNCTYPE(wintypes.BOOL,wintypes.HWND,wintypes.LPARAM)
def visit(hwnd, data):
    n=u.GetWindowTextLengthW(hwnd)
    b=ctypes.create_unicode_buffer(n+1)
    u.GetWindowTextW(hwnd,b,n+1)
    if b.value == "private-client-desktop-probe": found.append(hwnd)
    return True
u.EnumDesktopWindows(None,CALLBACK(visit),0)
if not found: raise SystemExit("created window was not enumerable on child desktop")
u.DestroyWindow(h)
'''
assert run_client([sys.executable, "-c", child], cwd=os.getcwd(), timeout=20) == 0

assert user32.GetForegroundWindow() == foreground_before, "foreground window changed"
assert user32.GetThreadDesktop(kernel32.GetCurrentThreadId()) == thread_desktop_before, \
    "calling thread desktop changed"
assert input_desktop_name() == input_before, "input desktop changed"
print("PASS: child window enumerated on its private desktop; input focus stayed unchanged")
