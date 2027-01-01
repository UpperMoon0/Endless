"""Independent diagnostic launches. A passed boot cannot certify addon gameplay."""
import argparse
import json
from pathlib import Path
import live_join_test as live


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("profile", choices=["c2chunk", "aeronautics"])
    args = parser.parse_args()
    target = "neoforge-1.21.1"
    root = Path(__file__).resolve().parents[1]
    module = root / target
    integrated = args.profile == "c2chunk"
    case = live.SCENARIO_BY_ID["same-jvm-rejoin-full-envelope" if integrated else "create-compat"]
    scenario = live.replace(case, id=args.profile + "-probe")
    env = live.scenario_env(scenario)
    env["ENDLESS_C2_PROBE"] = str(integrated).lower()
    env["ENDLESS_AERO_PROBE"] = str(not integrated).lower()
    with live.checkout_lock(root):
        if integrated:
            live.prepare_integrated_client(module, target, scenario)
            folder = module / "run/live-rejoin/client"
            (folder / "config/c2chunk.json").write_text(json.dumps(dict(
                enabled=True, version="0.0.6", minWorldHeight=-128, maxWorldHeight=384)))
            live.run_integrated_rejoin(root, target, target, scenario, 300, env)
        else:
            live.prepare_server(module, scenario)
            live.prepare_client(module, target, scenario)
            live.run_live_session(root, target, target, scenario, 300, env,
                                  scenario.required_server_markers, scenario.required_client_markers)


if __name__ == "__main__":
    main()
