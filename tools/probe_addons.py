"""Independent diagnostic launches. A passed boot cannot certify addon gameplay."""
import argparse
from pathlib import Path
import live_join_test as live


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("profile", choices=["c2chunk", "aeronautics", "maps"])
    args = parser.parse_args()
    target = "neoforge-1.21.1"
    root = Path(__file__).resolve().parents[1]
    module = root / target
    if args.profile != "aeronautics":
        with live.checkout_lock(root):
            live.run_scenario(root, target, target, live.SCENARIO_BY_ID[args.profile + "-probe"], 300)
        return
    scenario = live.replace(live.SCENARIO_BY_ID["create-compat"], id="aeronautics-probe")
    env = live.scenario_env(scenario)
    env["ENDLESS_AERO_PROBE"] = "true"
    with live.checkout_lock(root):
        live.prepare_server(module, scenario)
        live.prepare_client(module, target, scenario)
        live.run_live_session(root, target, target, scenario, 300, env,
                              scenario.required_server_markers, scenario.required_client_markers)


if __name__ == "__main__":
    main()
