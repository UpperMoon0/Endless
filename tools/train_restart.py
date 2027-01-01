"""Native scheduled train across a real dedicated JVM shutdown."""
import argparse
from pathlib import Path
import re
import live_join_test as live

ROOT = Path(__file__).resolve().parents[1]
LANES = {1: -65, 2: 319, 7: -1000449, 8: 1000447}


def identity(log, marker):
    matches = set(re.findall(marker + r"passenger=([0-9a-f-]{36}) train=([0-9a-f-]{36}) rider=([0-9a-f-]{36})", log))
    # Gradle can replay a block of server output during shutdown.
    if len(matches) != 1:
        raise ValueError(f"Expected one unique {marker} identity, got {matches}")
    return matches.pop()


def run(target, lane):
    scenario = live.SCENARIO_BY_ID["create-train-workflows"]
    live.prepare_server(ROOT / target, scenario)
    live.prepare_client(ROOT / target, target, scenario)
    ids = []
    for phase, marker in (("A", "CHECKPOINT"), ("B", "RESUMED")):
        env = live.scenario_env(scenario)
        env.update(ENDLESS_TRAIN_RESTART=phase, ENDLESS_TRAIN_LANE=str(lane))
        case = live.replace(scenario, id=f"train-restart-{lane}-{phase}")
        required = (f"ENDLESS_TRAIN_{marker} y={LANES[lane]} ",)
        if phase == "B":
            required += (f"ENDLESS_CREATE_TRAIN_CASE_PASS y={LANES[lane]} ",)
        live.run_live_session(ROOT, target, target, case, 300, env, required,
                              ("ENDLESS_TRAIN_RESTART_CLIENT_PASS", "ENDLESS_TRAIN_FRAME_PASS", f"ENDLESS_TRAIN_STATION_VISUAL_PASS y={LANES[lane]}", f"ENDLESS_TRAIN_VISUAL_PASS y={LANES[lane]} ") if phase == "B" else ())
        live.wait_for_world_shutdown(ROOT / target / "run/live-join/server/live-join-world")
        log = (ROOT / "build/live-join-evidence" / target / case.id / "server.log").read_text(encoding="utf8")
        ids.append(identity(log, required[0]))
    if ids[0] != ids[1]:
        raise ValueError("Passenger or train identity changed")
    print("ENDLESS_TRAIN_RESTART_PASS", target, LANES[lane], ids[0])


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("target", choices=["forge-1.20.1", "neoforge-1.21.1"])
    parser.add_argument("--lane", choices=LANES, type=int)
    args = parser.parse_args()
    with live.checkout_lock(ROOT):
        for lane in ([args.lane] if args.lane else LANES):
            run(args.target, lane)
