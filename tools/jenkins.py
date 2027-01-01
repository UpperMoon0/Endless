"""Jenkins entry points. Run each phase in the same clean, isolated checkout."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import sys

import live_join_test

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
    run(sys.executable, "-m", "unittest", "discover", "-s", "tools")
    run(sys.executable, "tools/check_multiversion_metadata.py")
    wrapper = "gradlew.bat" if sys.platform == "win32" else "./gradlew"
    run(wrapper, "testAllVersions", *(f":{m}:build" for m in MODULES),
        "--no-daemon", "--no-parallel", "--max-workers=2", "--stacktrace")
    run(wrapper, ":neoforge-1.21.1:test", "-Pae2Test", "-PmapTest",
        "--tests", "*Ae2TicketTest", "--tests", "*MapHeightTest",
        "--no-daemon", "--max-workers=2")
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


def live():
    head = clean_head()
    results = ROOT / "build/live-join-results"
    results.mkdir(parents=True, exist_ok=False)
    failures = []
    for target, scenario in live_join_test.LIVE_CASES:
        try:
            run(sys.executable, "tools/live_join_test.py", "--target", target,
                "--scenario", scenario, "--timeout", "300")
        except subprocess.CalledProcessError:
            failures.append((target, scenario))
            continue
        report = ROOT / "build/live-join-evidence" / target / scenario / "result.json"
        result = json.loads(report.read_text(encoding="utf8"))
        if (result["target"] != target or result["scenario"] != scenario or result["status"] != "pass"
                or result["head"] != head or result["dirty"] is not False):
            raise RuntimeError(f"Invalid live evidence for {target}/{scenario}")
        if clean_head() != head:
            raise RuntimeError("Revision changed during live tests")
        (results / f"{target}--{scenario}.pass").write_text(head + "\n")
    if failures:
        raise RuntimeError(f"Failed live cases: {failures}")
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
    if (receipt["head"] != head or receipt["dirty"] is not False or
            receipt["backend"] != row["backend"].split("-")[0] or receipt["captures"] <= 0 or
            any(receipt.get(key) != row.get(key) for key in ("target", "renderer", "pin", "oculus_pin"))):
        raise ValueError("Invalid native framebuffer receipt")


def render():
    head = clean_head()
    output = ROOT / "build/render-smoke"
    failures = []
    receipts = []
    for row in RENDERERS:
        before = set(output.glob("*/pass.json"))
        try:
            run(sys.executable, "tools/render_smoke_test.py", *render_args(row))
            new, = set(output.glob("*/pass.json")) - before
            check_render(json.loads(new.read_text()), head, row)
            receipts.append(dict(lane=row, path=str(new.relative_to(output))))
        except (subprocess.CalledProcessError, ValueError, KeyError):
            failures.append(row)
    if failures:
        raise RuntimeError(f"Failed framebuffer cases: {failures}")
    (output / "matrix.json").write_text(json.dumps(receipts, indent=2))


def bundle():
    head = clean_head()
    live_join_test.verify_receipts(ROOT / "build/live-join-results", head)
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
    parser.add_argument("phase", choices=phases)
    phases[parser.parse_args().phase]()
