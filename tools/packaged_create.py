"""Run Create against packaged jars and official installed loader profiles on Windows."""
import argparse
import concurrent.futures
import json
import os
from pathlib import Path
import shutil
import uuid

import live_join_test as live
from benchmark_client import allowed, resolve_library, library_path
from jenkins import mod_version

ROOT = Path(__file__).resolve().parents[1]
CACHE = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle")) / "caches"


def artifact(coordinate):
    group, name, version, *classifier = coordinate.split(":")
    suffix = "-" + classifier[0] if classifier else ""
    folder = CACHE / "modules-2/files-2.1" / group / name / version
    jar, = folder.glob(f"*/{name}-{version}{suffix}.jar")
    return jar


def client_args(install, work, mc, profile, scenario):
    versions = install / "versions"
    metadata = versions / mc / (mc + ".json")
    if not metadata.exists():
        metadata = CACHE / "fabric-loom" / mc / "mojang_minecraft_info.json"
    vanilla = json.loads(metadata.read_text(encoding="utf8"))
    loader = json.loads((versions / profile / (profile + ".json")).read_text())
    paths = {}
    for lib in loader["libraries"] + vanilla["libraries"]:
        if allowed(lib) and not any(x in lib["name"] for x in ("windows-arm64", "windows-x86")):
            parts = lib["name"].split(":")
            paths.setdefault(tuple(parts[:2] + parts[3:]), lib)

    def resolve(lib):
        path = install / "libraries" / library_path(lib["name"])
        if path.exists() and not lib.get("downloads", {}).get("artifact", {}).get("sha1"):
            return path
        return resolve_library(lib, install, install)

    with concurrent.futures.ThreadPoolExecutor(6) as pool:
        libs = list(pool.map(resolve, paths.values()))
    libs.append(versions / mc / (mc + ".jar"))
    jvm = [a.replace("${library_directory}", (install / "libraries").as_posix())
           .replace("${classpath_separator}", os.pathsep).replace("${version_name}", mc)
           for a in loader["arguments"]["jvm"]]
    assets = CACHE / "fabric-loom/assets"
    index = mc + "-" + vanilla["assetIndex"]["id"]
    if not (assets / "indexes" / (index + ".json")).is_file():
        raise FileNotFoundError(index)
    return [*jvm, "-cp", os.pathsep.join(map(str, libs)), loader["mainClass"],
            *loader["arguments"]["game"], "--version", profile, "--gameDir", str(work),
            "--username", "EndlessTest", "--accessToken", "0", "--uuid",
            "00000000000000000000000000000001", "--userType", "legacy", "--assetsDir",
            str(assets), "--assetIndex", index, "--quickPlayMultiplayer", f"127.0.0.1:{scenario.server_port}"]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("loader", choices=("neo", "forge"))
    parser.add_argument("--aeronautics", action="store_true")
    parser.add_argument("--airborne", action="store_true")
    args = parser.parse_args()
    if args.airborne:
        args.aeronautics = True
    neo = args.loader == "neo"
    if os.name != "nt" or (args.aeronautics and not neo):
        parser.error("Requires Windows and a matching loader")
    mc, profile, target = (("1.21.1", "neoforge-21.1.228", "neoforge-1.21.1") if neo else
                           ("1.20.1", "1.20.1-forge-47.4.0", "forge-1.20.1"))
    base = ROOT / "build/native" / args.loader
    run = base / uuid.uuid4().hex[:12]
    scenario = live.replace(live.SCENARIO_BY_ID["create-compat"], server_port=25589 if neo else 25590)
    live.prepare_server(run, scenario)
    live.prepare_client(run, target, scenario)
    server = run / "run/live-join/server"
    client = run / "run/live-join/client"
    mods = [ROOT / "build/distribution" / f"endless-{target}-{mod_version()}.jar"]
    if neo:
        mods.append(artifact("com.simibubi.create:create-1.21.1:6.0.11-312"))
    else:
        mods.extend([resolve_library(dict(name="com.simibubi.create:create-1.20.1:6.0.8-289:all",
                                    url="https://maven.createmod.net",
                                    downloads={"artifact": {"sha1": "723f2c3765747af89a5e09da137ba98eb97fe59f"}}),
                                    base, base),
                     artifact("dev.architectury:architectury-forge:9.2.14")])
    if args.aeronautics:
        mods.extend([artifact("maven.modrinth:create-aeronautics:44pLdPGg"),
                     artifact("maven.modrinth:sable:vmXpTRHT")])
    for folder in (server, client):
        (folder / "mods").mkdir(exist_ok=True)
        for mod in mods:
            shutil.copy2(mod, folder / "mods")
    lib = base / "server/libraries"
    flags, = lib.rglob("win_args.txt")
    shutil.copytree(lib, server / "libraries")
    for phase in (("A", "B") if args.airborne else ("",)):
        launch(args, base, run, profile, server, client, scenario, mc, mods, flags, phase)


def launch(args, base, run, profile, server, client, scenario, mc, mods, flags, phase):
    properties = ["-Xmx3072m", "-Dendless.liveJoinCreateTest=true", "-Dendless.liveJoinHighYTest=true"]
    if args.aeronautics:
        properties.append("-Dendless.test.aeronautics=true")
        scenario = live.replace(scenario, required_server_markers=(
            *scenario.required_server_markers, "ENDLESS_AERO_ASSEMBLY_PASS disassembled=true cargo=7"))
    if phase:
        properties = ["-Xmx3072m", "-Dendless.test.aeronautics=true", "-Dendless.test.airborne=" + phase]
        scenario = live.replace(scenario,
            required_server_markers=(("ENDLESS_AERO_CHECKPOINT",) if phase == "A" else
                                     ("ENDLESS_AERO_RELOADED", "ENDLESS_AERO_LANDED", "ENDLESS_AERO_ASSEMBLY_PASS")),
            required_client_markers=(("ENDLESS_AERO_CLIENT_POSE drawn=true",) if phase == "A" else
                                     ("ENDLESS_AERO_CLIENT_POSE drawn=true", "ENDLESS_AERO_CLIENT_NEGATIVE drawn=true")))
    client_flags = [*properties, "-Dendless.liveJoinTest=true", "-Dendless.liveJoinTest.highY=" + str(not phase).lower(),
                    "-Dendless.liveJoinTest.expectedMin=-1048576", "-Dendless.liveJoinTest.expectedMax=1048576",
                    *client_args(base / "client", client, mc, profile, scenario)]
    (client / "client.args").write_text("\n".join(json.dumps(flag.replace(chr(92), "/")) for flag in client_flags))
    print("Testing", mods, run, flush=True)
    proc = live.popen(["java", *properties, "@" + str(flags), "nogui"], server)
    output = live.OutputPump(proc, "server", run / f"server{phase}.log")
    game = None
    try:
        if output.wait_for(live.SERVER_READY_MARKERS, 180, fail_markers=live.SERVER_FATAL_MARKERS) is None:
            raise RuntimeError("Packaged server did not start")
        game, log = live.launch_graphical_client(["java", "@client.args"], client, dict(os.environ),
                                                  "client", run / f"client{phase}.log")
        result = live.wait_for_live_join_outcome(log, output, 180, profile)
        if not result or live.PASS_MARKER not in result:
            raise RuntimeError(f"Packaged client failed: {result}")
        live.wait_for_session_completion(log, output, 120, profile,
                                         scenario.required_server_markers, scenario.required_client_markers)
        print("ENDLESS_PACKAGED_PHASE_PASS" if phase else "ENDLESS_PACKAGED_CREATE_PASS",
              profile, "aeronautics=", args.aeronautics, phase)
    finally:
        if game is not None:
            live.stop_tree(game)
        live.stop_tree(proc, graceful_server=True)


if __name__ == "__main__":
    main()
