# Exits this Appose worker when the QuPath process that started it is gone.
#
# COPIED BETWEEN REPOS together with ApposeHostWatcher.java, which runs this
# file in front of the worker's init script; see tools/check_appose_copies.py
# and claude-reports/design/appose/SHARED_COPIES.md.
#
# If QuPath is force-killed its shutdown hook never runs, stdin never closes
# and the worker would live on, holding its memory and GPU. This thread polls
# the host process and leaves when it is gone.
#
# It watches the JVM, whose PID Java passes in as HOST_PID, and not
# os.getppid(): the worker's process tree is java -> pixi -> python, so the
# parent is pixi, a launcher whose lifetime is not QuPath's (measured
# 2026-10-12 on Windows by the DL classifier).
#
# Names supplied by ApposeHostWatcher.java: HOST_PID (int), LABEL (str).
import logging
import os
import sys
import threading
import time

_logger = logging.getLogger("appose.host_watcher")

POLL_S = 1.0


def _create_time_win32(pid):
    """Creation time of a RUNNING process on Windows; None when it is not running.

    None when there is no such process or it has exited; 0 when it is running
    but its times cannot be read. A process that has
    exited keeps its PID and its times for as long as anything holds a handle
    to it, so OpenProcess succeeding is not proof of life; the exit code is.
    """
    import ctypes
    from ctypes import wintypes

    kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
    kernel32.OpenProcess.restype = wintypes.HANDLE
    kernel32.OpenProcess.argtypes = [wintypes.DWORD, wintypes.BOOL, wintypes.DWORD]
    kernel32.GetExitCodeProcess.argtypes = [wintypes.HANDLE, ctypes.POINTER(wintypes.DWORD)]
    kernel32.GetProcessTimes.argtypes = [wintypes.HANDLE] + [ctypes.POINTER(wintypes.FILETIME)] * 4
    kernel32.CloseHandle.argtypes = [wintypes.HANDLE]
    PROCESS_QUERY_LIMITED_INFORMATION = 0x1000
    STILL_ACTIVE = 259
    handle = kernel32.OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, False, pid)
    if not handle:
        return None
    try:
        exit_code = wintypes.DWORD()
        if kernel32.GetExitCodeProcess(handle, ctypes.byref(exit_code)) and exit_code.value != STILL_ACTIVE:
            return None
        creation = wintypes.FILETIME()
        exit_t = wintypes.FILETIME()
        kern = wintypes.FILETIME()
        user = wintypes.FILETIME()
        ok = kernel32.GetProcessTimes(
            handle,
            ctypes.byref(creation),
            ctypes.byref(exit_t),
            ctypes.byref(kern),
            ctypes.byref(user),
        )
        if ok:
            return (creation.dwHighDateTime << 32) | creation.dwLowDateTime
        return 0
    finally:
        kernel32.CloseHandle(handle)


def _create_time_linux(pid):
    """Process start time in clock ticks since boot on Linux, or None.

    Field 22 of /proc/<pid>/stat. The comm field may contain spaces and
    parentheses, so the split starts after the last ')'.
    """
    try:
        with open("/proc/%d/stat" % pid, "rb") as fh:
            data = fh.read().decode("utf-8", "replace")
        fields = data[data.rindex(")") + 1 :].split()
        return int(fields[19])
    except Exception:
        return None


def create_time(pid):
    """Process creation time on this platform, or None when it cannot be read."""
    if sys.platform == "win32":
        return _create_time_win32(pid) or None
    if sys.platform.startswith("linux"):
        return _create_time_linux(pid)
    return None


def host_alive(pid, expected_create_time=None):
    """Whether the original host process is still running.

    PIDs are reused, so a process at the same PID with another creation time
    counts as gone. An unreadable creation time never counts as gone.
    """
    if sys.platform == "win32":
        current = _create_time_win32(pid)
        if current is None:
            return False
        if current == 0 or expected_create_time is None:
            return True
        return current == expected_create_time
    try:
        os.kill(pid, 0)
    except PermissionError:
        pass
    except OSError:
        return False
    if expected_create_time is not None:
        current = _create_time_linux(pid)
        if current is not None and current != expected_create_time:
            return False
    return True


def _die(reason):
    """Write the reason to fd 2 and leave at once.

    os._exit() flushes no buffers, so a logger call alone can be lost; a
    finished os.write() has already reached the pipe.
    """
    try:
        os.write(2, (LABEL.upper() + " WORKER EXIT: " + reason + "\n").encode("utf-8", "replace"))
    except Exception:
        pass
    os._exit(1)


def _watch(host_pid):
    started = create_time(host_pid)
    _logger.info(
        "Host process watcher started (host PID: %d, start time: %s)",
        host_pid,
        started if started is not None else "unavailable",
    )
    while True:
        time.sleep(POLL_S)
        try:
            alive = host_alive(host_pid, started)
        except Exception as e:
            # A failed check is not a dead host.
            _logger.debug("Host watcher check error: %s", e)
            continue
        if not alive:
            _die("host process %d is gone" % host_pid)


if isinstance(HOST_PID, int) and HOST_PID > 1:
    threading.Thread(target=_watch, args=(HOST_PID,), name="appose-host-watcher", daemon=True).start()
else:
    _logger.warning("No host PID given; the worker will not notice a killed QuPath.")
