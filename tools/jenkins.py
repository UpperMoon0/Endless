"""Jenkins entry points. Run each phase in the same clean, isolated checkout."""
import argparse
import hashlib
import json
import os
import socket
from contextlib import contextmanager
from collections import Counter
from pathlib import Path
import shutil
import subprocess
import sys

import live_join_test
from render_smoke_test import SHOTS, verify_renderer_version

ROOT = Path(__file__).resolve().parents[1]
MODULES = ("fabric-1.20.1", "forge-1.20.1", "fabric-1.21.1", "neoforge-1.21.1", "neoforge-26.1.2")
RENDERERS = json.loads((ROOT / "tools/renderer-matrix.json").read_text())


def run(*cmd):
    subprocess.run(cmd, cwd=ROOT, check=True)


def clean_head():
    if subprocess.check_output(["git", "status", "--porcelain"], cwd=ROOT):
        raise RuntimeError("Expected a clean source checkout")
    return subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()


def validate():
    run(sys.executable, "tools/check_multiversion_metadata.py")
    wrapper = "gradlew.bat" if sys.platform == "win32" else "./gradlew"
    run(wrapper, "testHarness", f"-PharnessPython={sys.executable}", "testAllVersions", *(f":{m}:build" for m in MODULES),
        "-Pae2Test", "-PmapTest", "-Dfabric.loom.ci=true", "--no-daemon", "--no-parallel", "--max-workers=2", "--stacktrace")
    version = mod_version()
    jars = {m: ROOT / m / "build/libs" / f"endless-{m}-{version}.jar" for m in MODULES}
    check_package(jars)


def mod_version():
    version, = [s.split("=", 1)[1].strip() for s in (ROOT / "gradle.properties").read_text().splitlines()
                if s.startswith("mod_version=")]
    return version


def check_package(jars):
    for mixin in ("create", "embeddium"):
        run(sys.executable, f"tools/check_{mixin}_mixin_refmap.py", jars["forge-1.20.1"])
    run(sys.executable, "tools/check_renderer_packaging.py", *jars.values())
    output = ROOT / "build/distribution"
    output.mkdir(parents=True, exist_ok=True)
    for jar in jars.values():
        shutil.copy2(jar, output)


@contextmanager
def worker_port():
    # Hold the reservation across A/B restarts, including when the server is down.
    # Abstract sockets are scoped to the same Linux network namespace as the game.
    with socket.socket(socket.AF_UNIX if sys.platform.startswith("linux") else socket.AF_INET) as lease:
        for _ in range(100):
            with socket.socket() as probe:
                probe.bind(("127.0.0.1", 0))
                port = probe.getsockname()[1]
                if sys.platform.startswith("linux"):
                    try:
                        lease.bind(f"\0endless-ci-{port}")
                    except OSError:
                        continue
            yield str(port)
            return
        raise RuntimeError("No free loopback port for Endless")


def check_live(target, scenario, head):
    report = ROOT / "build/live-join-evidence" / target / scenario / "result.json"
    result = json.loads(report.read_text(encoding="utf8"))
    if (result["target"] != target or result["scenario"] != scenario or result["status"] != "pass"
            or result["head"] != head or result["dirty"] is not False):
        raise RuntimeError(f"Invalid live evidence for {target}/{scenario}")


def live(cases=None):
    head = clean_head()
    results = ROOT / "build/live-join-results"
    results.mkdir(parents=True, exist_ok=False)
    selected = live_join_test.LIVE_CASES if cases is None else cases
    failures = []
    with worker_port() as port:
        for target, scenario in selected:
            try:
                subprocess.run([sys.executable, "tools/live_join_test.py", "--target", target,
                                "--scenario", scenario, "--timeout", "300"], cwd=ROOT,
                               env=dict(os.environ, ENDLESS_CI_PORT=port), check=True)
            except subprocess.CalledProcessError:
                if cases is not None:
                    raise
                failures.append((target, scenario))
                continue
            check_live(target, scenario, head)
            if clean_head() != head:
                raise RuntimeError("Revision changed during live tests")
            (results / f"{target}--{scenario}.pass").write_text(head + "\n")
    if failures:
        raise RuntimeError(f"Failed live cases: {failures}")
    if cases is None:
        live_join_test.verify_receipts(results, head)


def render_args(row):
    args = ["--target", row["target"], "--renderer", row["renderer"]]
    if row["backend"].startswith("oculus"):
        args.append("--oculus")
    if row["backend"] == "iris":
        args.append("--iris")
    for key, flag in (("oculus_pin", "--oculus-pin"), ("pin", "--sodium-pin")):
        if key in row:
            args.extend([flag, row[key]])
    return args


def check_render(receipt, head, row):
    verify_renderer_version(row['target'], row['renderer'], row.get('pin'), [receipt.get('rendererVersion')])
    if (receipt["head"] != head or receipt["dirty"] is not False or
            receipt["backend"] != row["backend"].split("-")[0] or receipt["captures"] != len(SHOTS) or
            any(receipt.get(key) != row.get(key) for key in ("target", "renderer", "pin", "oculus_pin"))):
        raise ValueError("Invalid native framebuffer receipt")


def render(rows=None):
    head = clean_head()
    output = ROOT / "build/render-smoke"
    failures = []
    receipts = []
    for row in RENDERERS if rows is None else rows:
        before = set(output.glob("*/pass.json"))
        try:
            run(sys.executable, "tools/render_smoke_test.py", *render_args(row))
            new, = set(output.glob("*/pass.json")) - before
            check_render(json.loads(new.read_text()), head, row)
            receipts.append(dict(lane=row, path=str(new.relative_to(output))))
        except (subprocess.CalledProcessError, ValueError, KeyError):
            if rows is not None:
                raise
            failures.append(row)
    if failures:
        raise RuntimeError(f"Failed framebuffer cases: {failures}")
    if rows is None:
        (output / "matrix.json").write_text(json.dumps(receipts, indent=2))
    return receipts


def weight(case):
    """Scheduling units, not timeouts. Keep each world and all of its JVMs together."""
    _, name = case
    if name == "weather-compare":
        return 8  # two independent worlds, both restarted
    if name.startswith("train-restart-") or name == "create-cold-restart":
        return 6
    if name.startswith("create-gameplay-"):
        return 3 if name.endswith(("misc", "regressions")) else 6
    if name in ("create-train-workflows", "create-player-workflows"):
        return 7
    scenario = live_join_test.SCENARIO_BY_ID[name]
    if scenario.cold_restart:
        return 4
    return 1 if scenario.integrated_rejoin else 2


def plan(count):
    """Longest first, favor warm loader checkouts when worker loads are similar."""
    if not 1 <= count <= len(live_join_test.LIVE_CASES) + len(RENDERERS):
        raise ValueError("Invalid worker count")
    jobs = [(weight(case), "live", case, case[0]) for case in live_join_test.LIVE_CASES]
    jobs.extend((2, "render", row, row["target"]) for row in RENDERERS)
    lanes = [dict(live=[], render=[], units=0) for _ in range(count)]
    # Split expensive loaders across several executors, but avoid paying
    # Loom/ModDev setup for every loader on every worker. Pack small ports last.
    budget = sum(job[0] for job in jobs) / count
    groups = {}
    for job in jobs:
        groups.setdefault(job[3], []).append(job)
    remaining = len(jobs)
    for group in sorted(groups.values(), key=lambda g: -sum(job[0] for job in g)):
        remaining -= len(group)
        width = max(1, round(sum(job[0] for job in group) / budget),
                    sum(lane["units"] == 0 for lane in lanes) - remaining)
        pool = sorted(lanes, key=lambda lane: lane["units"])[:width]
        for units, kind, case, _ in sorted(group, key=lambda job: -job[0]):
            lane = min(pool, key=lambda lane: lane["units"])
            lane[kind].append(case)
            lane["units"] += units
    for lane in lanes:
        lane["live"].sort(key=lambda case: (case[0], not live_join_test.SCENARIO_BY_ID[case[1]].create))
        lane["render"].sort(key=RENDERERS.index)
    return lanes


def shard(index, count):
    head = clean_head()
    lane = plan(count)[index]
    print(f"Worker {index + 1}/{count}: {len(lane['live'])} live, {len(lane['render'])} renderer cases", flush=True)
    if lane["live"]:
        live(lane["live"])
    frames = render(lane["render"]) if lane["render"] else []
    if clean_head() != head:
        raise RuntimeError("Worker revision changed")
    path = ROOT / "build/worker-receipts" / f"{index}.json"
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("x", encoding="utf8") as f:
        json.dump(dict(head=head, index=index, count=count, live=lane["live"], frames=frames), f)


def collect(count):
    head = clean_head()
    receipts = ROOT / "build/worker-receipts"
    lanes = plan(count)
    if {p.name for p in receipts.glob("*.json")} != {f"{i}.json" for i in range(count)}:
        raise ValueError("Missing or extra worker receipts")
    records = []
    cases = []
    for i, lane in enumerate(lanes):
        data = json.loads((receipts / f"{i}.json").read_text(encoding="utf8"))
        actual = [tuple(case) for case in data["live"]]
        if ((data["head"], data["index"], data["count"]) != (head, i, count)
                or actual != lane["live"] or [r["lane"] for r in data["frames"]] != lane["render"]):
            raise ValueError(f"Worker {i} receipt differs from plan")
        cases.extend(actual)
        records.extend(data["frames"])
    records.sort(key=lambda r: RENDERERS.index(r["lane"]))
    if Counter(cases) != Counter(live_join_test.LIVE_CASES) or [r["lane"] for r in records] != RENDERERS:
        raise ValueError("Incomplete matrix")
    frames = ROOT / "build/render-smoke"
    (frames / "matrix.json").write_text(json.dumps(records, indent=2))
    bundle()


def bundle():
    head = clean_head()
    live_join_test.verify_receipts(ROOT / "build/live-join-results", head)
    for target, scenario in live_join_test.LIVE_CASES:
        check_live(target, scenario, head)
    frames = ROOT / "build/render-smoke"
    records = json.loads((frames / "matrix.json").read_text())
    if ([r["lane"] for r in records] != RENDERERS
            or len({r["path"] for r in records}) != len(RENDERERS)):
        raise ValueError("Framebuffer matrix differs")
    for record in records:
        check_render(json.loads((frames / record["path"]).read_text()), head, record["lane"])
    version = mod_version()
    output = ROOT / "release-output"
    output.mkdir(exist_ok=False)
    for module in MODULES:
        shutil.copy2(ROOT / "build/distribution" / f"endless-{module}-{version}.jar", output)
    (output / "provenance.json").write_text(json.dumps(dict(
        source_sha=head, version=version, targets=sorted(MODULES)), indent=2))
    hashes = [f"{hashlib.sha256(path.read_bytes()).hexdigest()}  {path.name}\n"
              for path in sorted(output.iterdir())]
    (output / "SHA256SUMS").write_text("".join(hashes))


if __name__ == "__main__":
    phases = {"validate": validate, "live": live, "render": render, "bundle": bundle}
    parser = argparse.ArgumentParser()
    parser.add_argument("phase", choices=(*phases, "plan", "shard", "collect"))
    parser.add_argument("--workers", type=int, default=8)
    parser.add_argument("--index", type=int)
    args = parser.parse_args()
    if args.phase == "plan":
        print(json.dumps(plan(args.workers), indent=2))
    elif args.phase == "shard":
        if args.index is None or not 0 <= args.index < args.workers:
            parser.error("Require 0 <= --index < --workers")
        shard(args.index, args.workers)
    elif args.phase == "collect":
        collect(args.workers)
    else:
        phases[args.phase]()
