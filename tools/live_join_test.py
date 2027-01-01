#!/usr/bin/env python3
"""Launch real dedicated servers and auto-joining clients for Endless.

Three scenarios close the server-authority model in both directions:

A. extended-server — the server is configured with an extended build range
   ([-4096, 4096)) and the client with the vanilla range ([-64, 320)). The
   client must adopt the server's authoritative range.
B. baseline-endless-vanilla-server — an Endless server whose world range is
   vanilla with a client whose local config is extended. The server
   deliberately sends no login query for a vanilla range, so the client must
   enter the world on the vanilla baseline instead of its extended config.
C. baseline-no-endless — a genuine vanilla server (official Mojang jar, no
   Endless) with a client whose local config is extended. The client is also
   deliberately pre-seeded with applied=true and an extended effective range
   before connecting. Neither loader's Endless login exchange runs, so the
   every-connection constructor reset must restore the vanilla baseline even
   on this online-mode=false server.

In every scenario a successful join prints ENDLESS_LIVE_JOIN_TEST_PASS; a
failed one prints ENDLESS_LIVE_JOIN_TEST_FAIL.

Used by Jenkins (tools/jenkins.py) to detect regressions in the
login-phase height sync on both loaders before the PR merges.
A compile-passing build that fails this test would still be rejected.
"""

from __future__ import annotations

import argparse
import ctypes
from contextlib import contextmanager
import json
import os
import queue
import shutil
import signal
import subprocess
import sys
import threading
import tempfile
import time
import urllib.request
from dataclasses import dataclass, replace
from pathlib import Path


PASS_MARKER = "ENDLESS_LIVE_JOIN_TEST_PASS"
FAIL_MARKER = "ENDLESS_LIVE_JOIN_TEST_FAIL"
SAME_JVM_REJOIN_PASS_MARKER = "ENDLESS_SAME_JVM_REJOIN_PASS"
SAME_JVM_REJOIN_FAIL_MARKER = "ENDLESS_SAME_JVM_REJOIN_FAIL"
# Printed at ClientboundLoginPacket handling, before the client world exists.
# A pre-login failure also prints FAIL_MARKER, but matching it here fails the
# test immediately instead of waiting for the post-join timeout.
PRE_LOGIN_PASS_MARKER = "ENDLESS_PRE_LOGIN_RANGE_PASS"
PRE_LOGIN_FAIL_MARKER = "ENDLESS_PRE_LOGIN_RANGE_FAIL"
CLIENT_OUTCOME_MARKERS = (PASS_MARKER, FAIL_MARKER, PRE_LOGIN_FAIL_MARKER)
SERVER_READY_MARKERS = ("Done (", "For help, type \"help\"")
SERVER_FATAL_MARKERS = (
    "ENDLESS_HIGH_Y_SERVER_FAIL",
    "ENDLESS_FAR_ENVELOPE_FAIL",
    "ENDLESS_COLD_RESTART_FAIL",
    "ENDLESS_CREATE_GAMETESTS_FAIL",
    "Encountered an unexpected exception",
    "This crash report has been saved to:",
    "Failed to start the minecraft server",
    "Critical injection failure",
    "Exception generating new chunk",
    "BUILD FAILED",
)
DEFAULT_TIMEOUT = 360
INTEGRATED_REJOIN_MIN_TIMEOUT = 600
SERVER_DISCONNECT_MARKERS = ("lost connection: Disconnected", "lost connection: Timed out")


class TransientPreLoginFailure(RuntimeError):
    """Transport/startup failure before Endless reported any test progress."""


class InteractiveLogStream:
    """Blocking line iterator over an interactive client's redirected log."""

    def __init__(self, process, path: Path):
        self.process = process
        self.path = path

    def __iter__(self):
        position = 0
        while True:
            if self.path.exists():
                with self.path.open("r", encoding="utf-8", errors="replace") as f:
                    f.seek(position)
                    while True:
                        line = f.readline()
                        if line:
                            position = f.tell()
                            yield line
                        elif self.process.poll() is not None:
                            return
                        else:
                            time.sleep(0.1)
            elif self.process.poll() is not None:
                return
            else:
                time.sleep(0.1)


class WindowsInteractiveProcess:
    """Popen-like wrapper for a client launched in another Windows session."""

    stdin = None
    stdout = None

    def __init__(self, pid: int, handle: int, log_path: Path):
        self.pid = pid
        self._handle = handle
        self.returncode: int | None = None
        self.stdout = InteractiveLogStream(self, log_path)

    def poll(self) -> int | None:
        if self.returncode is not None:
            return self.returncode
        from ctypes import wintypes
        code = wintypes.DWORD()
        if not ctypes.windll.kernel32.GetExitCodeProcess(self._handle, ctypes.byref(code)):
            raise ctypes.WinError()
        if code.value == 259:
            return None
        self.returncode = code.value
        ctypes.windll.kernel32.CloseHandle(self._handle)
        self._handle = 0
        return self.returncode

    def wait(self, timeout: float | None = None) -> int:
        deadline = None if timeout is None else time.monotonic() + timeout
        while True:
            code = self.poll()
            if code is not None:
                return code
            if deadline is not None and time.monotonic() >= deadline:
                raise subprocess.TimeoutExpired("interactive-client", timeout)
            time.sleep(0.1)


def choose_windows_interactive_session(
    current_session: int, active_console_session: int, sessions: list[tuple[int, int, str]]
) -> int:
    WTS_ACTIVE = 0
    candidates = [
        session_id for session_id, state, username in sessions
        if state == WTS_ACTIVE and username.strip()
    ]
    if current_session in candidates:
        return current_session
    if active_console_session in candidates:
        return active_console_session
    if candidates:
        return min(candidates)
    raise RuntimeError("graphical tests require an active logged-in Windows desktop session")


def windows_interactive_session() -> tuple[int, int]:
    from ctypes import wintypes

    class WTS_SESSION_INFOW(ctypes.Structure):
        _fields_ = [
            ("SessionId", wintypes.DWORD),
            ("pWinStationName", wintypes.LPWSTR),
            ("State", ctypes.c_int),
        ]

    kernel32 = ctypes.windll.kernel32
    wtsapi32 = ctypes.windll.wtsapi32
    current = wintypes.DWORD()
    if not kernel32.ProcessIdToSessionId(os.getpid(), ctypes.byref(current)):
        raise ctypes.WinError()

    buffer = ctypes.POINTER(WTS_SESSION_INFOW)()
    count = wintypes.DWORD()
    if not wtsapi32.WTSEnumerateSessionsW(None, 0, 1, ctypes.byref(buffer), ctypes.byref(count)):
        raise ctypes.WinError()

    sessions: list[tuple[int, int, str]] = []
    try:
        for index in range(count.value):
            info = buffer[index]
            username_buffer = wintypes.LPWSTR()
            username_bytes = wintypes.DWORD()
            username = ""
            if wtsapi32.WTSQuerySessionInformationW(
                None, info.SessionId, 5, ctypes.byref(username_buffer), ctypes.byref(username_bytes)
            ):
                try:
                    username = username_buffer.value or ""
                finally:
                    wtsapi32.WTSFreeMemory(username_buffer)
            sessions.append((info.SessionId, info.State, username))
    finally:
        wtsapi32.WTSFreeMemory(buffer)

    active_console = kernel32.WTSGetActiveConsoleSessionId()
    return current.value, choose_windows_interactive_session(current.value, active_console, sessions)


def needs_windows_interactive_bridge(current_session: int, target_session: int) -> bool:
    return current_session != target_session


def launch_windows_interactive(
    cmd: list[str], root: Path, env: dict[str, str], target_session: int, log_path: Path
) -> WindowsInteractiveProcess:
    from ctypes import wintypes

    wrapper = log_path.with_name(log_path.stem + "-session.cmd")
    wrapper.parent.mkdir(parents=True, exist_ok=True)
    log_path.unlink(missing_ok=True)
    lines = ["@echo off", f'cd /d "{root}"']
    for key, value in sorted(env.items()):
        if key.startswith("ENDLESS_") or key in ("JAVA_HOME", "GRADLE_USER_HOME"):
            lines.append(f'set "{key}={value.replace("%", "%%")}"')
    if env.get("JAVA_HOME"):
        lines.append('set "PATH=%JAVA_HOME%\\bin;%PATH%"')
    lines.append(f'call {subprocess.list2cmdline(cmd)} > "{log_path}" 2>&1')
    lines.append("exit /b %ERRORLEVEL%")
    wrapper.write_text("\r\n".join(lines) + "\r\n", encoding="utf-8")

    CREATE_NEW_PROCESS_GROUP = 0x00000200
    CREATE_UNICODE_ENVIRONMENT = 0x00000400

    class STARTUPINFOW(ctypes.Structure):
        _fields_ = [
            ("cb", wintypes.DWORD), ("lpReserved", wintypes.LPWSTR), ("lpDesktop", wintypes.LPWSTR),
            ("lpTitle", wintypes.LPWSTR), ("dwX", wintypes.DWORD), ("dwY", wintypes.DWORD),
            ("dwXSize", wintypes.DWORD), ("dwYSize", wintypes.DWORD), ("dwXCountChars", wintypes.DWORD),
            ("dwYCountChars", wintypes.DWORD), ("dwFillAttribute", wintypes.DWORD), ("dwFlags", wintypes.DWORD),
            ("wShowWindow", wintypes.WORD), ("cbReserved2", wintypes.WORD),
            ("lpReserved2", ctypes.POINTER(ctypes.c_byte)),
            ("hStdInput", wintypes.HANDLE), ("hStdOutput", wintypes.HANDLE), ("hStdError", wintypes.HANDLE),
        ]

    class PROCESS_INFORMATION(ctypes.Structure):
        _fields_ = [
            ("hProcess", wintypes.HANDLE), ("hThread", wintypes.HANDLE),
            ("dwProcessId", wintypes.DWORD), ("dwThreadId", wintypes.DWORD),
        ]

    token = wintypes.HANDLE()
    env_block = ctypes.c_void_p()
    wtsapi32 = ctypes.windll.wtsapi32
    userenv = ctypes.windll.userenv
    advapi32 = ctypes.windll.advapi32
    kernel32 = ctypes.windll.kernel32
    if not wtsapi32.WTSQueryUserToken(target_session, ctypes.byref(token)):
        raise ctypes.WinError()
    try:
        if not userenv.CreateEnvironmentBlock(ctypes.byref(env_block), token, False):
            raise ctypes.WinError()
        try:
            startup = STARTUPINFOW()
            startup.cb = ctypes.sizeof(startup)
            startup.lpDesktop = "winsta0\\default"
            process = PROCESS_INFORMATION()
            comspec = os.environ.get("COMSPEC", r"C:\Windows\System32\cmd.exe")
            cmdline = ctypes.create_unicode_buffer(
                f'{subprocess.list2cmdline([comspec])} /d /s /c ""{wrapper}""'
            )
            if not advapi32.CreateProcessAsUserW(
                token, comspec, cmdline, None, None, False,
                CREATE_NEW_PROCESS_GROUP | CREATE_UNICODE_ENVIRONMENT,
                env_block, str(root), ctypes.byref(startup), ctypes.byref(process)
            ):
                raise ctypes.WinError()
            kernel32.CloseHandle(process.hThread)
            return WindowsInteractiveProcess(process.dwProcessId, process.hProcess, log_path)
        finally:
            userenv.DestroyEnvironmentBlock(env_block)
    finally:
        kernel32.CloseHandle(token)


# Shared config presets. The client's on-disk config deliberately disagrees
# with the expectation so that a leaked local config is caught.
EXTENDED_BUILD_HEIGHT = {"minBuildHeight": -4096, "maxBuildHeight": 4096}
FAR_BUILD_HEIGHT = {"minBuildHeight": -8_000_000, "maxBuildHeight": 8_000_000}
MILLION_BUILD_HEIGHT = {"minBuildHeight": -1_048_576, "maxBuildHeight": 1_048_576}
VANILLA_BUILD_HEIGHT = {"minBuildHeight": -64, "maxBuildHeight": 320}

MC_VERSION = "1.20.1"

TARGETS = {
    "fabric-1.20.1": "fabric-1.20.1",
    "forge-1.20.1": "forge-1.20.1",
    "fabric-1.21.1": "fabric-1.21.1",
    "neoforge-1.21.1": "neoforge-1.21.1",
    "neoforge-26.1.2": "neoforge-26.1.2",
}


@dataclass(frozen=True)
class Scenario:
    """One live-join matrix cell: server kind + configs + expectation."""

    id: str
    description: str
    server_kind: str  # "modded" | "vanilla"
    server_config: dict | None
    client_config: dict
    expected: dict
    server_port: int
    required_server_markers: tuple[str, ...] = ()
    required_client_markers: tuple[str, ...] = ()
    cold_restart: bool = False
    gameplay: bool = False
    waystones: bool = False
    create: bool = False
    integrated_rejoin: bool = False
    integrated_target_y: int = 1_000_000
    integrated_legacy_layout: bool = True
    render_distance: int = 4


SCENARIOS = [
    Scenario(
        id="extended-server",
        description="extended Endless server + vanilla client config -> server range wins",
        server_kind="modded",
        server_config=EXTENDED_BUILD_HEIGHT,
        client_config=VANILLA_BUILD_HEIGHT,
        expected=EXTENDED_BUILD_HEIGHT,
        server_port=25575,
        gameplay=True,
        waystones=True,
        required_server_markers=(
            "ENDLESS_COMMAND_BOUNDS_PASS",
            "ENDLESS_WAYSTONES_SPARSE_PASS",
            "ENDLESS_PATHFINDING_PASS",
            "ENDLESS_CLIENT_INTERACTION_SERVER_PASS",
            "ENDLESS_CLIENT_PLACEMENT_PERSISTENCE_PASS",
            "ENDLESS_HIGH_Y_SERVER_PASS",
        ),
        required_client_markers=(
            "ENDLESS_CLIENT_PREDICTION_PASS edge=lower",
            "ENDLESS_CLIENT_PREDICTION_PASS edge=upper",
            "ENDLESS_RENDER_PATH_PASS edge=lower",
            "ENDLESS_RENDER_PATH_PASS edge=upper",
            "ENDLESS_CLIENT_PERSISTENT_PLACEMENT_PASS",
        ),
    ),
    Scenario(
        id="baseline-endless-vanilla-server",
        description="vanilla-range Endless server + extended client config -> vanilla baseline",
        server_kind="modded",
        server_config=VANILLA_BUILD_HEIGHT,
        client_config=EXTENDED_BUILD_HEIGHT,
        expected=VANILLA_BUILD_HEIGHT,
        server_port=25575,
    ),
    Scenario(
        id="baseline-no-endless",
        description="vanilla server (no Endless) + stale extended state -> vanilla baseline",
        server_kind="vanilla",
        server_config=None,
        client_config=EXTENDED_BUILD_HEIGHT,
        expected=VANILLA_BUILD_HEIGHT,
        server_port=25576,
    ),
    Scenario(
        id="weather",
        description="Overworld rain control and dry Nether below and above roof",
        server_kind="modded", server_config=FAR_BUILD_HEIGHT, client_config=VANILLA_BUILD_HEIGHT,
        expected=FAR_BUILD_HEIGHT, server_port=25588,
        required_server_markers=("ENDLESS_WEATHER_SERVER_PASS",),
        required_client_markers=("ENDLESS_WEATHER_CLIENT_PASS",),
    ),
    Scenario(
        id="far-envelope",
        description="full sparse representation envelope smoke without logical-height scans",
        server_kind="modded",
        server_config=FAR_BUILD_HEIGHT,
        client_config=VANILLA_BUILD_HEIGHT,
        expected=FAR_BUILD_HEIGHT,
        server_port=25577,
        required_server_markers=("ENDLESS_FAR_ENVELOPE_PASS",),
    ),
    Scenario(
        id="cold-restart",
        description="fresh dedicated-server JVM reloads sparse persisted world state at +/-8M",
        server_kind="modded",
        server_config=FAR_BUILD_HEIGHT,
        client_config=VANILLA_BUILD_HEIGHT,
        expected=FAR_BUILD_HEIGHT,
        server_port=25578,
        cold_restart=True,
    ),
]

# Reuse every gameplay assertion, including real client prediction and render
# routing, at million scale. Keep the fast +/-8M representation smoke separate.
SCENARIOS.append(Scenario(
    id="million-gameplay",
    description="real client placement/break, prediction, render routing and mechanics at +/-1M",
    server_kind="modded",
    server_config=MILLION_BUILD_HEIGHT,
    client_config=VANILLA_BUILD_HEIGHT,
    expected=MILLION_BUILD_HEIGHT,
    server_port=25579,
    required_server_markers=SCENARIOS[0].required_server_markers,
    required_client_markers=SCENARIOS[0].required_client_markers,
    gameplay=True,
    waystones=True,
))

SCENARIOS.append(Scenario(
    id="full-envelope-gameplay",
    description="real client persistence, prediction and render-graph traversal at the full +/-8M envelope",
    server_kind="modded",
    server_config=FAR_BUILD_HEIGHT,
    client_config=VANILLA_BUILD_HEIGHT,
    expected=FAR_BUILD_HEIGHT,
    server_port=25580,
    required_server_markers=SCENARIOS[0].required_server_markers,
    required_client_markers=SCENARIOS[0].required_client_markers,
    gameplay=True,
    waystones=True,
))

SCENARIOS.append(Scenario(
    id="same-jvm-rejoin",
    description="singleplayer save/leave/reopen preserves sparse blocks and generically rendered block entities at Y=1,000,000",
    server_kind="integrated",
    server_config=None,
    client_config=MILLION_BUILD_HEIGHT,
    expected=MILLION_BUILD_HEIGHT,
    server_port=0,
    required_client_markers=(SAME_JVM_REJOIN_PASS_MARKER,),
    integrated_rejoin=True,
    render_distance=12,
))

SCENARIOS.append(Scenario(
    id="same-jvm-rejoin-full-envelope",
    description="fresh singleplayer +/-8M save/leave/reopen at Y=6,000,000 renders persisted block entities without interaction",
    server_kind="integrated",
    server_config=None,
    client_config=FAR_BUILD_HEIGHT,
    expected=FAR_BUILD_HEIGHT,
    server_port=0,
    required_client_markers=(SAME_JVM_REJOIN_PASS_MARKER,),
    integrated_rejoin=True,
    integrated_target_y=6_000_000,
    integrated_legacy_layout=False,
    render_distance=12,
))

SCENARIOS.append(Scenario(
    id="create-compat",
    description="actual Create schematic placement and sparse persistence at million-scale Y",
    server_kind="modded",
    server_config=MILLION_BUILD_HEIGHT,
    client_config=VANILLA_BUILD_HEIGHT,
    expected=MILLION_BUILD_HEIGHT,
    server_port=25582,
    gameplay=True,
    create=True,
    required_server_markers=tuple(
        marker for marker in SCENARIOS[0].required_server_markers
        if marker != "ENDLESS_WAYSTONES_SPARSE_PASS"
    ) + ("ENDLESS_CREATE_SPARSE_PASS", "ENDLESS_CREATE_KINETIC_PASS", "ENDLESS_CREATE_SURVIVAL_SERVER_PASS"),
    required_client_markers=SCENARIOS[0].required_client_markers + ("ENDLESS_CREATE_ROTATION_SYNC_PASS", "ENDLESS_FLYWHEEL_LIGHT_POSITION_PASS shafts=600", "ENDLESS_ELEVATOR_VISUAL_PASS count=3", "ENDLESS_CREATE_SOUND_POSITIONS_PASS", "ENDLESS_CREATE_CLIENT_INTERACTION_PASS", "ENDLESS_CREATE_DESTRUCTION_POSITIONS_PASS", "ENDLESS_CREATE_SURVIVAL_CLIENT_PASS",),
))

SCENARIOS.append(Scenario(
    id="create-cold-restart",
    description="Create sparse kinetic IDs survive a fresh dedicated-server JVM restart",
    server_kind="modded",
    server_config=MILLION_BUILD_HEIGHT,
    client_config=VANILLA_BUILD_HEIGHT,
    expected=MILLION_BUILD_HEIGHT,
    server_port=25583,
    cold_restart=True,
    create=True,
    required_server_markers=("ENDLESS_CREATE_KINETIC_COLD_RESTART_PASS",),
))

SCENARIOS.append(Scenario(
    id="create-player-workflows", description="Native survival toolbox, copycat, scaffolding and symmetry packets at nine heights",
    server_kind="modded", server_config=MILLION_BUILD_HEIGHT, client_config=VANILLA_BUILD_HEIGHT,
    expected=MILLION_BUILD_HEIGHT, server_port=25585, create=True,
    required_server_markers=("ENDLESS_CREATE_PLAYER_SERVER_PASS",),
    required_client_markers=("ENDLESS_CREATE_PLAYER_CLIENT_PASS",),
))

SCENARIOS.append(Scenario(
    id="create-train-workflows", description="Native train assembly, scheduled travel and client passenger/graph synchronization at nine heights",
    server_kind="modded", server_config=MILLION_BUILD_HEIGHT, client_config=VANILLA_BUILD_HEIGHT,
    expected=MILLION_BUILD_HEIGHT, server_port=25586, create=True,
    required_server_markers=("ENDLESS_CREATE_TRAIN_SERVER_PASS",),
    required_client_markers=("ENDLESS_CREATE_TRAIN_CLIENT_PASS", "ENDLESS_TRAIN_FRAME_PASS"),
))

CREATE_GAMEPLAY_GROUPS = ("Contraptions", "Fluids", "Items", "Misc", "Processing", "Regressions")
for group in CREATE_GAMEPLAY_GROUPS:
    SCENARIOS.append(Scenario(
        id="create-gameplay-" + group.lower(),
        description="Pinned Create native " + group + " outcomes across nine height origins",
        server_kind="modded", server_config=MILLION_BUILD_HEIGHT,
        client_config=VANILLA_BUILD_HEIGHT, expected=MILLION_BUILD_HEIGHT,
        server_port=25584, create=True,
        required_server_markers=("ENDLESS_CREATE_GAMETESTS_PASS group=" + group,),
    ))

# New-version runtime gate: exercise the actual sparse engine, network sync,
# client prediction, rendering, pathfinding, scheduled mechanics and persistence
# without imposing the 1.20.1-only Waystones compatibility fixture.
SCENARIOS.append(Scenario(
    id="port-runtime",
    description="real sparse gameplay/runtime gate for newly ported loader versions",
    server_kind="modded",
    server_config=EXTENDED_BUILD_HEIGHT,
    client_config=VANILLA_BUILD_HEIGHT,
    expected=EXTENDED_BUILD_HEIGHT,
    server_port=25581,
    gameplay=True,
    required_server_markers=tuple(
        marker for marker in SCENARIOS[0].required_server_markers
        if marker != "ENDLESS_WAYSTONES_SPARSE_PASS"
    ),
    required_client_markers=SCENARIOS[0].required_client_markers,
))

LEGACY_TARGETS = ("fabric-1.20.1", "forge-1.20.1")
PORT_TARGETS = ("fabric-1.21.1", "neoforge-1.21.1", "neoforge-26.1.2")
PORT_REJOIN_TARGETS = ("fabric-1.21.1", "neoforge-1.21.1", "neoforge-26.1.2")
CREATE_TARGETS = ("forge-1.20.1", "neoforge-1.21.1")
LIVE_CASES = tuple(
    (target, scenario.id)
    for target in LEGACY_TARGETS
    for scenario in SCENARIOS
    if not scenario.id.startswith("create-gameplay-") and scenario.id not in ("port-runtime", "same-jvm-rejoin-full-envelope", "create-compat", "create-cold-restart", "create-player-workflows", "create-train-workflows")
) + tuple((target, "port-runtime") for target in PORT_TARGETS) + tuple(
    (target, scenario_id)
    for target in CREATE_TARGETS
    for scenario_id in ("create-compat", "create-cold-restart", "create-player-workflows", "create-train-workflows") + tuple("create-gameplay-" + g.lower() for g in CREATE_GAMEPLAY_GROUPS if g != "Regressions" or target == "neoforge-1.21.1")
) + tuple(
    (target, scenario_id)
    for target in PORT_REJOIN_TARGETS
    for scenario_id in ("same-jvm-rejoin", "same-jvm-rejoin-full-envelope")
)
SCENARIOS.append(replace(next(s for s in SCENARIOS if s.id == "cold-restart"),
                         id="ftb-cold-restart", description="Pinned FTB claim, force load and ticket release",
                         server_port=25587))
LIVE_CASES += (("neoforge-1.21.1", "ftb-cold-restart"),)
SCENARIOS.append(replace(next(s for s in SCENARIOS if s.id == "cold-restart"),
                         id="ae2-cold-restart", description="AE2 drive grid recovery and partition",
                         required_client_markers=("ENDLESS_AE2_TERMINAL_PASS y=1000000 emeralds=17",),
                         server_port=25592))
LIVE_CASES += (("neoforge-1.21.1", "ae2-cold-restart"),)
SCENARIOS.append(replace(next(s for s in SCENARIOS if s.id == "cold-restart"),
                         id="c2chunk-cold-restart", description="C2Chunk dedicated terrain recovery and eviction",
                         server_port=25593))
LIVE_CASES += (("neoforge-1.21.1", "c2chunk-cold-restart"),)
for profile, description, markers in (
    ("maps-probe", "JourneyMap and Xaero waypoint save and rejoin",
     ("ENDLESS_XAERO_PIXEL_PASS", "ENDLESS_JOURNEY_READY_PASS create=true", "ENDLESS_JOURNEY_READY_PASS create=false",
      "ENDLESS_MAP_ARCHIVE_PASS create=true pixels=256", "ENDLESS_MAP_ARCHIVE_PASS create=false pixels=256",
      "ENDLESS_MAP_TERRAIN_PASS create=true", "ENDLESS_MAP_TERRAIN_PASS create=false",
      "ENDLESS_MAP_TRAVEL_PASS xaero=2 journey=2 worldMapY=32767",
      "ENDLESS_WAYPOINT_PASS create=true points=5", "ENDLESS_WAYPOINT_PASS create=false points=5")),
    ("c2chunk-probe", "C2Chunk dense terrain and sparse rejoin", ("ENDLESS_C2_LAYOUT_PASS sections=32", "ENDLESS_C2_SEAMS_PASS")),
):
    base = next(s for s in SCENARIOS if s.id == "same-jvm-rejoin-full-envelope")
    SCENARIOS.append(replace(base, id=profile, description=description,
                             required_client_markers=base.required_client_markers + markers))
    LIVE_CASES += (("neoforge-1.21.1", profile),)
train = next(s for s in SCENARIOS if s.id == "create-train-workflows")
for lane in (1, 2, 7, 8):
    scenario = replace(train, id=f"train-restart-{lane}", description="Native train schedule across JVM restart",
                       required_server_markers=("ENDLESS_TRAIN_CHECKPOINT", "ENDLESS_TRAIN_RESUMED",
                                                "ENDLESS_CREATE_TRAIN_CASE_PASS"),
                       required_client_markers=("ENDLESS_TRAIN_RESTART_CLIENT_PASS",))
    SCENARIOS.append(scenario)
    LIVE_CASES += tuple((loader, scenario.id) for loader in ("forge-1.20.1", "neoforge-1.21.1"))
SCENARIOS.append(replace(next(s for s in SCENARIOS if s.id == "weather"),
                         id="weather-compare", description="Nether relog with and without Endless"))
LIVE_CASES += (("fabric-1.20.1", "weather-compare"),)
SCENARIOS.append(replace(next(s for s in SCENARIOS if s.id == "cold-restart"),
                         id="active-bearing", description="Moving bearing ticket eviction and restart", server_port=25591))
LIVE_CASES += (("forge-1.20.1", "active-bearing"), ("neoforge-1.21.1", "active-bearing"))
# The Jenkins worker leases one loopback port for its serial lane, including
# train, weather and restart subprocesses. Integrated clients do not bind it.
if "ENDLESS_CI_PORT" in os.environ:
    SCENARIOS = [replace(s, server_port=int(os.environ["ENDLESS_CI_PORT"])) if s.server_port else s
                 for s in SCENARIOS]
SCENARIO_BY_ID = {scenario.id: scenario for scenario in SCENARIOS}


@contextmanager
def checkout_lock(root: Path):
    """Do not let another run erase this run's live worlds or evidence."""
    lock_path = root / "build" / "live-join.lock"
    lock_path.parent.mkdir(parents=True, exist_ok=True)
    with lock_path.open("a+b") as lock:
        lock.write(b"0")
        lock.flush()
        lock.seek(0)
        try:
            if os.name == "nt":
                import msvcrt
                msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
            else:
                import fcntl
                fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except OSError as exc:
            raise RuntimeError("another live verification run owns this checkout") from exc
        try:
            yield
        finally:
            if os.name == "nt":
                lock.seek(0)
                msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)
            else:
                fcntl.flock(lock, fcntl.LOCK_UN)


def verify_receipts(directory: Path, head: str) -> None:
    expected = {f"{target}--{scenario_id}.pass" for target, scenario_id in LIVE_CASES}
    actual = {p.name for p in directory.glob("*.pass")}
    if expected != actual:
        raise RuntimeError(f"scenario receipts differ: missing={sorted(expected-actual)} extra={sorted(actual-expected)}")
    for name in sorted(expected):
        if (directory / name).read_text(encoding="utf-8").strip() != head:
            raise RuntimeError(f"stale scenario receipt: {name}")


def console_safe(text: str, encoding: str | None = None) -> str:
    """Make subprocess log forwarding safe for legacy Windows console encodings."""
    target = encoding or getattr(sys.stdout, "encoding", None)
    if not target:
        return text
    return text.encode(target, errors="backslashreplace").decode(target)


class OutputPump:
    def __init__(self, process: subprocess.Popen[str], prefix: str, log_path: Path | None = None) -> None:
        self.process = process
        self.prefix = prefix
        self.lines: queue.Queue[str] = queue.Queue()
        self.history: list[str] = []
        self.log_path = log_path
        self.thread = threading.Thread(target=self._read, daemon=True)
        self.thread.start()

    def _read(self) -> None:
        assert self.process.stdout is not None
        log = self.log_path.open("w", encoding="utf-8") if self.log_path else None
        try:
            for line in self.process.stdout:
                if log:
                    log.write(line)
                    log.flush()
                print(console_safe(f"[{self.prefix}] {line}"), end="", flush=True)
                self.history.append(line)
                self.lines.put(line)
        finally:
            if log:
                log.close()

    def wait_for(
        self,
        markers: tuple[str, ...],
        timeout: int,
        fail_markers: tuple[str, ...] = (),
    ) -> str | None:
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            if self.exhausted():
                return None
            try:
                line = self.lines.get(timeout=max(0.001, min(1.0, deadline - time.monotonic())))
            except queue.Empty:
                continue
            if any(marker in line for marker in fail_markers):
                raise RuntimeError(
                    f"{self.prefix}: process reported failure: {line.rstrip()}"
                )
            if any(marker in line for marker in markers):
                return line
        return None

    def poll_for(self, markers: tuple[str, ...]) -> str | None:
        while True:
            try:
                line = self.lines.get_nowait()
            except queue.Empty:
                return None
            if any(marker in line for marker in markers):
                return line

    def wait_until_seen(
        self, markers: tuple[str, ...], timeout: int, fail_markers: tuple[str, ...] = ()
    ) -> None:
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            history = list(self.history)
            failure = next((line for line in history if any(m in line for m in fail_markers)), None)
            if failure is not None:
                raise RuntimeError(f"{self.prefix}: process reported failure: {failure.rstrip()}")
            missing = [marker for marker in markers if not any(marker in line for line in history)]
            if not missing:
                return
            if self.process.poll() is not None and not self.thread.is_alive():
                break
            time.sleep(0.1)
        missing = [marker for marker in markers if not any(marker in line for line in self.history)]
        raise RuntimeError(f"{self.prefix}: missing required marker(s): {missing}")

    def exhausted(self) -> bool:
        return (
            self.process.poll() is not None
            and not self.thread.is_alive()
            and self.lines.empty()
        )


def wait_for_live_join_outcome(
    client_output: OutputPump,
    server_output: OutputPump,
    timeout: int,
    label: str,
) -> str | None:
    """Wait for the client result while failing immediately on server crashes."""
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        server_failure = server_output.poll_for(SERVER_FATAL_MARKERS)
        if server_failure is not None:
            raise RuntimeError(
                f"{label}: server reported failure: {server_failure.rstrip()}"
            )

        if any("ModLoadingCrashException: Mod loading has failed" in line for line in client_output.history):
            raise RuntimeError(f"{label}: client mod loading failed")
        outcome = client_output.poll_for(CLIENT_OUTCOME_MARKERS)
        if outcome is not None:
            return outcome

        # A heavily loaded dev/CI host can occasionally drop the connection
        # before the login query is handled at all. Distinguish that transport
        # failure from a real Endless assertion: once any Endless test marker
        # has been emitted, the attempt is authoritative and must not retry.
        server_history = list(server_output.history)
        client_history = list(client_output.history)
        disconnected = any(
            marker in line for marker in SERVER_DISCONNECT_MARKERS for line in server_history
        )
        test_progress = any("ENDLESS_" in line for line in client_history)
        if disconnected and not test_progress:
            # Give the client pump a short grace period so a concurrently
            # emitted FAIL marker always wins over transport classification.
            time.sleep(0.5)
            outcome = client_output.poll_for(CLIENT_OUTCOME_MARKERS)
            if outcome is not None:
                return outcome
            if not any("ENDLESS_" in line for line in client_output.history):
                raise TransientPreLoginFailure(
                    f"{label}: connection dropped before Endless login verification began"
                )

        if server_output.exhausted():
            raise RuntimeError(
                f"{label}: server exited before the client reported an outcome"
            )
        if client_output.exhausted():
            if not any("ENDLESS_" in line for line in client_output.history):
                raise TransientPreLoginFailure(
                    f"{label}: client exited before Endless login verification began"
                )
            return None

        time.sleep(0.1)
    return None



def wait_for_session_completion(
    client_output: OutputPump, server_output: OutputPump, timeout: int, label: str,
    server_markers: tuple[str, ...], client_markers: tuple[str, ...] = (),
) -> None:
    """Coordinate shutdown: client PASS alone is never permission to leave early."""
    deadline = time.monotonic() + timeout
    missing_server, missing_client = list(server_markers), list(client_markers)
    while time.monotonic() < deadline:
        server_history, client_history = list(server_output.history), list(client_output.history)
        for history, markers, side in (
            (server_history, SERVER_FATAL_MARKERS, "server"),
            (client_history, (FAIL_MARKER, PRE_LOGIN_FAIL_MARKER), "client"),
        ):
            failure = next((line for line in history if any(m in line for m in markers)), None)
            if failure is not None:
                raise RuntimeError(f"{label}: {side} reported failure: {failure.rstrip()}")
        missing_server = [m for m in server_markers if not any(m in line for line in server_history)]
        missing_client = [m for m in client_markers if not any(m in line for line in client_history)]
        if not missing_server and not missing_client:
            return
        if any("lost connection:" in line for line in server_history):
            raise RuntimeError(f"{label}: client disconnected before server/client completion")
        if client_output.process.poll() is not None or client_output.exhausted():
            raise RuntimeError(f"{label}: client exited before server/client completion")
        if server_output.exhausted():
            raise RuntimeError(f"{label}: server exited before required completion markers")
        time.sleep(0.1)
    raise RuntimeError(f"{label}: missing required marker(s): server={missing_server}, client={missing_client}")


def command(root: Path, task: str) -> list[str]:
    wrapper = root / ("gradlew.bat" if os.name == "nt" else "gradlew")
    return [
        str(wrapper),
        task,
        "--no-daemon",
        "--console=plain",
        "--max-workers=2",
        "-Dfabric.loom.ci=true",
        "-Dorg.gradle.jvmargs=-Xmx2048m",
    ]


def popen(cmd: list[str], root: Path, env: dict[str, str] | None = None) -> subprocess.Popen[str]:
    kwargs: dict[str, object] = {
        "cwd": root,
        "stdin": subprocess.PIPE,
        "stdout": subprocess.PIPE,
        "stderr": subprocess.STDOUT,
        "text": True,
        "encoding": "utf-8",
        "errors": "replace",
        "bufsize": 1,
    }
    if env is not None:
        kwargs["env"] = env
    if os.name == "nt":
        kwargs["creationflags"] = subprocess.CREATE_NEW_PROCESS_GROUP
    else:
        kwargs["start_new_session"] = True
    return subprocess.Popen(cmd, **kwargs)  # type: ignore[arg-type]


def launch_graphical_client(
    cmd: list[str],
    root: Path,
    env: dict[str, str],
    prefix: str,
    log_path: Path,
):
    """Start a self-driving graphical client without manual desktop interaction."""
    if os.name == "nt":
        current_session, target_session = windows_interactive_session()
        if needs_windows_interactive_bridge(current_session, target_session):
            process = launch_windows_interactive(cmd, root, env, target_session, log_path)
            return process, OutputPump(process, prefix)
    elif not os.environ.get("DISPLAY"):
        xvfb = shutil.which("xvfb-run")
        if xvfb is None:
            raise RuntimeError("DISPLAY is unset and xvfb-run is not installed")
        cmd = [xvfb, "-a", *cmd]

    process = popen(cmd, root, env=env)
    return process, OutputPump(process, prefix, log_path)


def world_session_unlocked(world: Path) -> bool:
    """Probe the same file/range lock held by Minecraft DirectoryLock (not flock)."""
    try:
        handle = (world / "session.lock").open("r+b")
    except FileNotFoundError:
        return True  # Matches DirectoryLock.isLocked for a world not created yet.
    except PermissionError:
        return False
    with handle:
        if os.name == "nt":
            import msvcrt
            try:
                msvcrt.locking(handle.fileno(), msvcrt.LK_NBLCK, 1)
            except OSError:
                return False
            msvcrt.locking(handle.fileno(), msvcrt.LK_UNLCK, 1)
        else:
            import errno
            import fcntl
            try:
                fcntl.lockf(handle.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
            except OSError as error:
                if error.errno in (errno.EACCES, errno.EAGAIN):
                    return False
                raise
            fcntl.lockf(handle.fileno(), fcntl.LOCK_UN)
    return True


def wait_for_world_shutdown(world: Path, timeout: float = 60) -> None:
    # A Gradle launcher can exit before its game JVM finishes SIGTERM cleanup.
    # Never snapshot/reopen/replace the save while that JVM owns session.lock.
    deadline = time.monotonic() + timeout
    while not world_session_unlocked(world):
        if time.monotonic() >= deadline:
            raise RuntimeError(f"Minecraft world lock still held after launcher exit: {world}")
        time.sleep(0.2)


def stop_tree(process, graceful_server: bool = False) -> None:
    if process.poll() is not None:
        return
    if graceful_server and process.stdin is not None:
        try:
            process.stdin.write("stop\n")
            process.stdin.flush()
            process.wait(timeout=15)
            return
        except (BrokenPipeError, subprocess.TimeoutExpired):
            pass
    if os.name == "nt":
        subprocess.run(
            ["taskkill", "/PID", str(process.pid), "/T", "/F"],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            check=False,
        )
    else:
        try:
            os.killpg(process.pid, signal.SIGTERM)
            process.wait(timeout=10)
        except (ProcessLookupError, subprocess.TimeoutExpired):
            try:
                os.killpg(process.pid, signal.SIGKILL)
            except (ProcessLookupError, subprocess.TimeoutExpired):
                pass


def write_endless_config(config_dir: Path, build_height: dict[str, int]) -> None:
    config_dir.mkdir(parents=True, exist_ok=True)
    payload = {"buildHeight": build_height}
    (config_dir / "endless.json").write_text(
        json.dumps(payload, indent=2) + "\n", encoding="utf-8"
    )


def reset_dir(path: Path) -> None:
    # Each scenario needs a virgin world and config: a reused live-join world
    # would carry endless_build_heights.dat (and its widened persisted range)
    # from the previous scenario into the next one.
    shutil.rmtree(path, ignore_errors=True)
    path.mkdir(parents=True, exist_ok=True)


def download_vanilla_server(dest: Path, mc_version: str) -> Path:
    """Fetch the official Mojang server jar for a pinned version."""
    jar = dest / f"vanilla-server-{mc_version}.jar"
    if jar.is_file() and jar.stat().st_size > 1_000_000:
        return jar
    manifest_url = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
    with urllib.request.urlopen(manifest_url, timeout=60) as response:
        manifest = json.load(response)
    entry = next((v for v in manifest["versions"] if v["id"] == mc_version), None)
    if entry is None:
        raise RuntimeError(f"version {mc_version} not found in the Mojang manifest")
    with urllib.request.urlopen(entry["url"], timeout=60) as response:
        version_json = json.load(response)
    url = version_json["downloads"]["server"]["url"]
    last_error: Exception | None = None
    for _ in range(3):
        try:
            with urllib.request.urlopen(url, timeout=120) as response, jar.open("wb") as out:
                shutil.copyfileobj(response, out)
            return jar
        except OSError as error:
            last_error = error
            if jar.is_file():
                jar.unlink()
    raise RuntimeError(f"could not download the vanilla {mc_version} server jar: {last_error}")


def prepare_server(module_dir: Path, scenario: Scenario) -> None:
    server_dir = module_dir / "run" / "live-join" / "server"
    reset_dir(server_dir)
    (server_dir / "eula.txt").write_text("eula=true\n", encoding="utf-8")
    test_world = "level-type=minecraft:flat\nlevel-seed=0\n" if scenario.id.startswith("create-gameplay-") or scenario.id in ("weather", "create-player-workflows", "create-train-workflows") else ""
    if scenario.id == "c2chunk-cold-restart":
        test_world = "level-seed=12345\n"
    (server_dir / "server.properties").write_text(
        "online-mode=false\nserver-ip=127.0.0.1\n"
        f"server-port={scenario.server_port}\n"
        "level-name=live-join-world\n"
        f"motd=Endless live join test ({scenario.server_kind})\n"
        "spawn-protection=0\n"
        "view-distance=4\n"
        "simulation-distance=4\n"
        "allow-flight=true\n" + test_world,
        encoding="utf-8",
    )
    if scenario.server_kind == "vanilla":
        # No Endless mod: the server is the official Mojang jar. The harness
        # records the jar path so run_scenario can launch it with plain java.
        jar = download_vanilla_server(server_dir, MC_VERSION)
        (server_dir / "vanilla-server-jar.txt").write_text(
            str(jar.resolve()), encoding="utf-8")
        return
    # Scenario A uses an extended server-side range; scenario B writes the
    # vanilla range on purpose. The test asserts the client picks up the
    # server's range despite its own (deliberately disagreeing) config.
    if scenario.id == "c2chunk-cold-restart":
        configure_c2(server_dir)
    write_endless_config(server_dir / "config", scenario.server_config)  # type: ignore[arg-type]


def prepare_client_dir(client_dir: Path, module: str, config: dict, render_distance: int = 4) -> None:
    reset_dir(client_dir)
    # A fresh Minecraft directory otherwise opens the accessibility/narrator
    # onboarding screen, which blocks automation and makes the test interactive.
    (client_dir / "options.txt").write_text(
        "narrator:0\n"
        "narratorHotkey:false\n"
        "onboardAccessibility:false\n"
        "pauseOnLostFocus:false\n"
        "skipMultiplayerWarning:true\n"
        f"renderDistance:{render_distance}\n"
        "simulationDistance:5\n"
        "maxFps:60\n",
        encoding="utf-8",
    )
    write_endless_config(client_dir / "config", config)
    if module.startswith("forge-"):
        # Forge's early-display window creates its own GL context before the
        # game launches and only reaches GL 4.6/4.5 core profiles; on the CI
        # runner's virtual display it times out ("Timed out trying to setup
        # the Game Window" in fmlearlydisplay), opens an unanswerable console
        # dialog, and kills the client. Disabling early window control defers
        # window creation to Minecraft's own GLFW path, which works there.
        (client_dir / "config" / "fml.toml").write_text(
            "earlyWindowControl = false\n", encoding="utf-8"
        )


def configure_c2(directory: Path, minimum=-192, maximum=448) -> None:
    path = directory / "config/c2chunk.json"
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(dict(enabled=True, version="0.0.6", minWorldHeight=minimum, maxWorldHeight=maximum)))


def prepare_client(module_dir: Path, module: str, scenario: Scenario) -> None:
    prepare_client_dir(
        module_dir / "run" / "live-join" / "client", module, scenario.client_config
    )
    if scenario.id == "c2chunk-cold-restart":
        configure_c2(module_dir / "run/live-join/client")


def prepare_integrated_client(module_dir: Path, module: str, scenario: Scenario) -> None:
    prepare_client_dir(
        module_dir / "run" / "live-rejoin" / "client", module, scenario.client_config,
        render_distance=scenario.render_distance,
    )


def scenario_env(scenario: Scenario, cold_phase: str = "") -> dict[str, str]:
    env = dict(os.environ)
    for key in ("ENDLESS_TRAIN_RESTART", "ENDLESS_TRAIN_LANE", "ENDLESS_WEATHER_PHASE", "ENDLESS_WEATHER_CONTROL"):
        env.pop(key, None)
    env["ENDLESS_ACTIVE_CREATE"] = str(scenario.id == "active-bearing").lower()
    env["ENDLESS_TEST_WEATHER"] = str(scenario.id == "weather").lower()
    env["ENDLESS_C2_PROBE"] = str(scenario.id in ("c2chunk-probe", "c2chunk-cold-restart")).lower()
    env["ENDLESS_C2_DEDICATED"] = str(scenario.id == "c2chunk-cold-restart").lower()
    env["ENDLESS_MAP_PROBE"] = str(scenario.id == "maps-probe").lower()
    env["ENDLESS_AERO_PROBE"] = "false"
    env["ENDLESS_TEST_AE2"] = str(scenario.id == "ae2-cold-restart").lower()
    env["ENDLESS_TEST_FTB"] = str(scenario.id == "ftb-cold-restart").lower()
    env["ENDLESS_TEST_EXPECTED_MIN"] = str(scenario.expected["minBuildHeight"])
    env["ENDLESS_TEST_EXPECTED_MAX"] = str(scenario.expected["maxBuildHeight"])
    env["ENDLESS_TEST_PORT"] = str(scenario.server_port)
    env["ENDLESS_TEST_PRESEED_STALE"] = "true" if scenario.id == "baseline-no-endless" else "false"
    env["ENDLESS_TEST_EXTREME"] = "true" if scenario.gameplay else "false"
    env["ENDLESS_TEST_WAYSTONES"] = "true" if scenario.waystones else "false"
    env["ENDLESS_TEST_CREATE"] = "true" if scenario.create else "false"
    env["ENDLESS_TEST_CREATE_TRAINS"] = str(scenario.id == "create-train-workflows").lower()
    env["ENDLESS_TEST_CREATE_PLAYER"] = str(scenario.id == "create-player-workflows").lower()
    env["ENDLESS_TEST_CREATE_GROUP"] = next((g for g in CREATE_GAMEPLAY_GROUPS if scenario.id == "create-gameplay-" + g.lower()), "")
    env["ENDLESS_TEST_FAR"] = "true" if scenario.id == "far-envelope" else "false"
    env["ENDLESS_TEST_COLD_RESTART_PHASE"] = cold_phase
    env["ENDLESS_TEST_SAME_JVM_REJOIN"] = "true" if scenario.integrated_rejoin else "false"
    env["ENDLESS_TEST_TARGET_Y"] = str(scenario.integrated_target_y)
    env["ENDLESS_TEST_LEGACY_LAYOUT"] = str(scenario.integrated_legacy_layout).lower()
    return env


def run_live_session(
    root: Path, target: str, module: str, scenario: Scenario, timeout: int, env: dict[str, str],
    required_server_markers: tuple[str, ...] = (), required_client_markers: tuple[str, ...] = (),
) -> None:
    label = f"{target}/{scenario.id}" + (f"/phase-{env['ENDLESS_TEST_COLD_RESTART_PHASE']}" if env.get("ENDLESS_TEST_COLD_RESTART_PHASE") else "")
    evidence = root / "build" / "live-join-evidence" / label
    evidence.mkdir(parents=True, exist_ok=True)
    if scenario.server_kind == "vanilla":
        server_dir = root / module / "run" / "live-join" / "server"
        jar = Path((server_dir / "vanilla-server-jar.txt").read_text(encoding="utf-8"))
        java = shutil.which("java")
        if java is None:
            raise RuntimeError("java not found on PATH for the vanilla server")
        server = popen([java, "-Xmx1536m", "-jar", jar, "nogui"], server_dir, env=env)
    else:
        server = popen(command(root, f":{module}:runLiveJoinTestServer"), root, env=env)
    server_output = OutputPump(server, f"{label}/server", evidence / "server.log")
    client: subprocess.Popen[str] | None = None
    guest = None
    try:
        if server_output.wait_for(SERVER_READY_MARKERS, timeout, fail_markers=SERVER_FATAL_MARKERS) is None:
            raise RuntimeError(f"{label}: server did not become ready")

        client_cmd = command(root, f":{module}:runLiveJoinTestClient")
        client, client_output = launch_graphical_client(
            client_cmd, root, env, f"{label}/client", evidence / "client.log"
        )
        outcome = wait_for_live_join_outcome(client_output, server_output, timeout, label)
        if outcome is None:
            raise RuntimeError(f"{label}: client did not report a live-join outcome")
        if PASS_MARKER not in outcome:
            raise RuntimeError(f"{label}: client reported failure: {outcome.rstrip()}")

        if scenario.id == "ftb-cold-restart" and env.get("ENDLESS_TEST_COLD_RESTART_PHASE") == "B":
            prepare_client_dir(root / module / "run/live-join/guest", module, scenario.client_config)
            guest, guest_output = launch_graphical_client(
                client_cmd, root, dict(env, ENDLESS_FTB_GUEST="true"), f"{label}/guest", evidence / "guest.log"
            )
            guest_result = wait_for_live_join_outcome(guest_output, server_output, timeout, f"{label}/guest")
            if not guest_result or PASS_MARKER not in guest_result:
                raise RuntimeError(f"{label}: guest login failed {guest_result}")
        wait_for_session_completion(
            client_output, server_output, max(timeout, 1800) if scenario.id.startswith("create-gameplay-") else max(timeout, 600) if scenario.id in ("create-player-workflows", "create-train-workflows") else min(timeout, 90), label,
            required_server_markers, required_client_markers,
        )
        print(f"{label}: PASS ({outcome.rstrip()})", flush=True)
        stop_tree(client)
        client = None
    finally:
        if guest is not None:
            stop_tree(guest)
        if client is not None:
            stop_tree(client)
        stop_tree(server, graceful_server=True)
        if scenario.cold_restart:
            wait_for_world_shutdown(root / module / "run" / "live-join" / "server" / "live-join-world")


def required_client_markers_for(target: str, scenario: Scenario) -> tuple[str, ...]:
    if scenario.integrated_rejoin and target in PORT_REJOIN_TARGETS:
        return scenario.required_client_markers + ("ENDLESS_VISIBLE_STONE_MESH_PASS",)
    return scenario.required_client_markers


def run_integrated_rejoin(
    root: Path, target: str, module: str, scenario: Scenario, timeout: int, env: dict[str, str]
) -> None:
    label = f"{target}/{scenario.id}"
    evidence = root / "build" / "live-join-evidence" / label
    evidence.mkdir(parents=True, exist_ok=True)
    client_cmd = command(root, f":{module}:runSameJvmRejoinTestClient")
    client, output = launch_graphical_client(
        client_cmd, root, env, f"{label}/client", evidence / "client.log"
    )
    try:
        line = output.wait_for(
            (SAME_JVM_REJOIN_PASS_MARKER,),
            max(timeout, INTEGRATED_REJOIN_MIN_TIMEOUT),
            fail_markers=(
                SAME_JVM_REJOIN_FAIL_MARKER,
                "Encountered an unexpected exception",
                "This crash report has been saved to:",
                "Critical injection failure",
                'because "this.modelGroups" is null',
                "BUILD FAILED",
            ),
        )
        if line is None:
            raise RuntimeError(f"{label}: client did not finish same-JVM rejoin verification")
        output.wait_until_seen(
            required_client_markers_for(target, scenario), min(timeout, 60), (SAME_JVM_REJOIN_FAIL_MARKER,)
        )
        print(f"{label}: PASS ({line.rstrip()})", flush=True)
    finally:
        stop_tree(client)



def cold_restart_server_markers(scenario: Scenario, phase: str) -> tuple[str, ...]:
    if not scenario.cold_restart or phase not in ("A", "B"):
        raise ValueError("cold-restart evidence requires phase A or B of a cold-restart scenario")
    markers = (f"ENDLESS_COLD_RESTART_PHASE_{phase}_PASS",) + scenario.required_server_markers
    if scenario.id == "ae2-cold-restart":
        markers += ("ENDLESS_AE2_LOCATORS_PASS cases=18",)
        markers += tuple(f"ENDLESS_AE2_GRID_PASS phase={phase} y={y}" for y in (160, -1000000, 1000000))
    if scenario.id == "active-bearing":
        markers += ("ENDLESS_ACTIVE_BEARING_PASS restart=" + str(phase == "B").lower() + " variants=5 rotating=true",)
    if scenario.id == "c2chunk-cold-restart":
        markers += (f"ENDLESS_C2_REMOTE_PASS phase={phase} sections=40" + (" evicted=true" if phase == "B" else ""),)
    if scenario.id in ("cold-restart", "ae2-cold-restart", "active-bearing", "c2chunk-cold-restart"):
        markers += (f"ENDLESS_REMOTE_TICKET_{phase}_PASS",)
    if phase == "B" and scenario.id in ("ftb-cold-restart", "ae2-cold-restart"):
        markers += (f"ENDLESS_REVISIT_PASS mod={scenario.id.split('-')[0]} pagesEvicted=true barrels=3",)
    if scenario.id == "ftb-cold-restart":
        markers += (f"ENDLESS_FTB_TICKET_{phase}_PASS",)
        if phase == "B":
            markers += tuple(f"ENDLESS_FTB_VISITOR_DENIED y={y} ownerBlockIntact=true"
                             for y in (160, -1000000, 1000000))
        markers += tuple(f"ENDLESS_FTB_EDIT_PASS y={y} guestAutomationDenied=true"
                         for y in (160, -1000000, 1000000))
    if phase == "A" and scenario.create:
        markers += ("ENDLESS_CREATE_MOVING_RESTART_PREPARED", "ENDLESS_CREATE_FACTORY_RESTART_PREPARED", "ENDLESS_CREATE_LOGISTICS_RESTART_PREPARED", "ENDLESS_CREATE_GANTRY_RESTART_PREPARED", "ENDLESS_CREATE_CLOCKWORK_RESTART_PREPARED", "ENDLESS_CREATE_CART_RESTART_PREPARED",)
    if phase == "B" and scenario.create:
        markers += (
            "ENDLESS_CREATE_MIGRATION_PASS",
            "ENDLESS_CREATE_PARTIAL_MIGRATION_PASS",
            "ENDLESS_CREATE_UNAVAILABLE_SOURCE_PASS",
            "ENDLESS_CREATE_ALIASED_LEGACY_ROOTS_PASS",
            "ENDLESS_CREATE_INTERRUPTED_SAVE_PASS", "ENDLESS_CREATE_MARKED_INTERRUPTED_SAVE_PASS", "ENDLESS_CREATE_UNRESOLVED_ALIASES_PASS",
            "ENDLESS_CREATE_ALLOCATOR_FAIL_CLOSED_PASS",
            "ENDLESS_CREATE_CONTRAPTION_2047_CONTROL_PASS",
            # Exact disk/spawn preservation and expanded machine operations are required.
            "ENDLESS_CREATE_CONTRAPTION_EXACT_POSITION_PASS",
            "ENDLESS_CREATE_EXPANDED_MACHINES_PASS",
            "ENDLESS_CREATE_POSITION_CODECS_PASS",
            "ENDLESS_CREATE_CHORUS_TELEPORT_PASS",
            "ENDLESS_CREATE_MOVING_RESTART_PASS",
            "ENDLESS_CREATE_FACTORY_RESTART_PASS",
            "ENDLESS_CREATE_LOGISTICS_RESTART_PASS",
            "ENDLESS_CREATE_GANTRY_RESTART_PASS",
            "ENDLESS_CREATE_CLOCKWORK_RESTART_PASS",
            "ENDLESS_CREATE_CART_RESTART_PASS",
        )
    return markers


def verify_missing_allocator_rejected(
    root: Path, target: str, module: str, scenario: Scenario, timeout: int,
) -> None:
    """Negative control on a disposable phase-A world, restored before real phase B.

    Only the independent persistence mismatch is accepted. Crashes, transport
    failures, timeout, or a successful phase B cannot satisfy this regression.
    """
    world = root / module / "run" / "live-join" / "server" / "live-join-world"
    allocator = world / "data" / "endless_create_kinetic_ids.dat"
    if not allocator.is_file() or not (world / "endless-live-create-expected-ids.txt").is_file():
        raise RuntimeError("Create persistence negative control requires a completed phase-A checkpoint")
    negative = replace(scenario, id=scenario.id + "-missing-allocator")
    evidence = root / "build" / "live-join-evidence" / target / negative.id / "phase-B"
    with tempfile.TemporaryDirectory(prefix="create-allocator-control-", dir=world.parent.parent) as directory:
        checkpoint = Path(directory) / "world"
        shutil.copytree(world, checkpoint)
        try:
            allocator.unlink()
            prepare_client(root / module, module, negative)
            try:
                run_live_session(root, target, module, negative, timeout, scenario_env(negative, "B"),
                                 cold_restart_server_markers(scenario, "B"))
            except RuntimeError as error:
                log = evidence / "server.log"
                output = log.read_text(encoding="utf-8", errors="replace") if log.is_file() else ""
                if "ENDLESS_CREATE_PERSISTENCE_MISMATCH" not in output:
                    raise RuntimeError("Create allocator negative control failed for an unrelated reason") from error
                if "ENDLESS_COLD_RESTART_PHASE_B_PASS" in output:
                    raise RuntimeError("Create allocator negative control emitted a contradictory phase-B pass") from error
                print(f"{target}/{negative.id}: PASS (missing allocator rejected by independent phase-A identities)", flush=True)
            else:
                raise RuntimeError("Create allocator negative control unexpectedly passed without persisted allocator")
        finally:
            if world.exists():
                shutil.rmtree(world)
            shutil.copytree(checkpoint, world)


def _run_scenario(root: Path, target: str, module: str, scenario: Scenario, timeout: int) -> None:
    label = f"{target}/{scenario.id}"
    print(f"Preparing {label}: {scenario.description}", flush=True)
    env = scenario_env(scenario, "A" if scenario.cold_restart else "")

    if scenario.id.startswith("train-restart-"):
        import train_restart
        train_restart.run(target, int(scenario.id.rsplit("-", 1)[1]))
        return
    if scenario.id == "weather-compare":
        import weather_compare
        weather_compare.run(True)
        weather_compare.run(False)
        return
    # Gradle run tasks build their own classes. The server must report ready
    # before the client launches, so there is no concurrent initial compilation.
    if scenario.integrated_rejoin:
        prepare_integrated_client(root / module, module, scenario)
        if scenario.id == "c2chunk-probe":
            config = root / module / "run/live-rejoin/client/config/c2chunk.json"
            config.write_text(json.dumps(dict(enabled=True, version="0.0.6",
                                              minWorldHeight=-128, maxWorldHeight=384)))
        run_integrated_rejoin(root, target, module, scenario, timeout, env)
        return

    prepare_server(root / module, scenario)
    prepare_client(root / module, module, scenario)

    if not scenario.cold_restart:
        try:
            run_live_session(
                root, target, module, scenario, timeout, env,
                scenario.required_server_markers, scenario.required_client_markers,
            )
        except TransientPreLoginFailure as first_error:
            # Retry exactly once, from a virgin world/client directory, and
            # only when the first attempt died before any Endless test marker.
            # Assertion failures and post-login stalls are never retried.
            print(f"{label}: transient pre-login transport failure; retrying once: {first_error}", flush=True)
            prepare_server(root / module, scenario)
            prepare_client(root / module, module, scenario)
            run_live_session(
                root, target, module, scenario, timeout, env,
                scenario.required_server_markers, scenario.required_client_markers,
            )
        return

    # Phase A saves and gracefully stops. A transport failure before any
    # Endless marker has not created the persistence fixture, so retry it once
    # from a virgin server/client directory just like ordinary live scenarios.
    phase_a_markers = cold_restart_server_markers(scenario, "A")
    try:
        run_live_session(root, target, module, scenario, timeout, env, phase_a_markers, scenario.required_client_markers)
    except TransientPreLoginFailure as first_error:
        print(f"{label}/phase-A: transient pre-login transport failure; retrying once: {first_error}", flush=True)
        prepare_server(root / module, scenario)
        prepare_client(root / module, module, scenario)
        run_live_session(root, target, module, scenario, timeout, env, phase_a_markers, scenario.required_client_markers)

    if scenario.create:
        verify_missing_allocator_rejected(root, target, module, scenario, timeout)

    # Phase B deliberately reuses the phase-A world but starts a brand-new
    # dedicated-server JVM. A pre-login transport retry must therefore preserve
    # the server directory and only reset the client.
    prepare_client(root / module, module, scenario)
    if scenario.id == "c2chunk-cold-restart":
        server_dir = root / module / "run/live-join/server"
        saved = json.loads((server_dir / "live-join-world/c2chunk_world.json").read_text())
        if (saved["minWorldHeight"], saved["maxWorldHeight"]) != (-192, 448):
            raise RuntimeError("Expected C2Chunk to persist the 40-section world layout")
        # The original world and client retain their terrain layout.
        configure_c2(server_dir, -128, 384)
    phase_b_env = scenario_env(scenario, "B")
    phase_b_markers = cold_restart_server_markers(scenario, "B")
    try:
        run_live_session(root, target, module, scenario, timeout, phase_b_env, phase_b_markers, scenario.required_client_markers)
    except TransientPreLoginFailure as first_error:
        print(f"{label}/phase-B: transient pre-login transport failure; retrying once: {first_error}", flush=True)
        prepare_client(root / module, module, scenario)
        run_live_session(root, target, module, scenario, timeout, phase_b_env, phase_b_markers, scenario.required_client_markers)


def run_scenario(root: Path, target: str, module: str, scenario: Scenario, timeout: int) -> None:
    evidence = root / "build" / "live-join-evidence" / target / scenario.id
    evidence.mkdir(parents=True, exist_ok=True)
    started = time.monotonic()
    result = {
        "target": target, "scenario": scenario.id,
        "head": subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=root, text=True).strip(),
        "dirty": bool(subprocess.check_output(["git", "status", "--porcelain"], cwd=root, text=True).strip()),
        "expected": scenario.expected, "status": "running",
        "required_server_markers": scenario.required_server_markers,
        "required_client_markers": required_client_markers_for(target, scenario),
    }
    if scenario.cold_restart:
        result["required_server_markers_by_phase"] = {
            phase: cold_restart_server_markers(scenario, phase) for phase in ("A", "B")
        }
    try:
        _run_scenario(root, target, module, scenario, timeout)
        result["status"] = "pass"
    except BaseException as exc:
        result.update(status="fail", error=str(exc))
        raise
    finally:
        result["elapsed_seconds"] = round(time.monotonic() - started, 3)
        (evidence / "result.json").write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
        # OutputPump already saved complete per-process logs. Copy the extra
        # game debug logs only on failure and only from the current fixture.
        if result["status"] == "fail":
            base = "live-rejoin" if scenario.integrated_rejoin else "live-join"
            for role in (("client",) if scenario.integrated_rejoin else ("client", "server")):
                source = root / module / "run" / base / role
                for folder in ("logs", "crash-reports"):
                    if (source / folder).is_dir():
                        shutil.copytree(source / folder, evidence / role / folder, dirs_exist_ok=True)


def run_target(root: Path, target: str, timeout: int) -> None:
    module = TARGETS[target]
    for case_target, scenario_id in LIVE_CASES:
        if case_target == target:
            run_scenario(root, target, module, SCENARIO_BY_ID[scenario_id], timeout)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--target", choices=TARGETS, action="append")
    parser.add_argument("--scenario", choices=[s.id for s in SCENARIOS], action="append")
    parser.add_argument("--timeout", type=int, default=DEFAULT_TIMEOUT)
    parser.add_argument("--matrix", action="store_true", help="print the canonical CI matrix without launching Minecraft")
    parser.add_argument("--verify-receipts", type=Path)
    parser.add_argument("--head")
    args = parser.parse_args()

    root = Path(__file__).resolve().parents[1]
    if args.matrix:
        print(json.dumps({
            "include": [
                {"target": target, "scenario": scenario_id}
                for target, scenario_id in LIVE_CASES
            ]
        }))
        return 0
    if args.verify_receipts:
        if not args.head:
            parser.error("--verify-receipts requires --head")
        verify_receipts(args.verify_receipts, args.head)
        return 0
    if args.timeout <= 0:
        parser.error("--timeout must be positive")
    target_filter = set(args.target) if args.target else None
    scenario_filter = set(args.scenario) if args.scenario else None
    cases = [
        (target, scenario_id)
        for target, scenario_id in LIVE_CASES
        if (target_filter is None or target in target_filter)
        and (scenario_filter is None or scenario_id in scenario_filter)
    ]
    if not cases:
        parser.error("requested target/scenario combination is not part of the canonical live matrix")
    failures = []
    with checkout_lock(root):
        for target, scenario_id in cases:
            scenario = SCENARIO_BY_ID[scenario_id]
            try:
                run_scenario(root, target, TARGETS[target], scenario, args.timeout)
            except (RuntimeError, subprocess.SubprocessError, OSError) as exc:
                failures.append(f"{target}/{scenario.id}: {exc}")
                print(f"LIVE JOIN TEST FAILED: {failures[-1]}", file=sys.stderr)
    return 1 if failures else 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (RuntimeError, subprocess.CalledProcessError) as error:
        print(f"LIVE JOIN TEST FAILED: {error}", file=sys.stderr)
        raise SystemExit(1)
