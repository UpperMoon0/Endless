"""Same weather timeline on Fabric without and with Endless, including Nether relog."""
from pathlib import Path
import live_join_test as live

ROOT = Path(__file__).resolve().parents[1]
TARGET = "fabric-1.20.1"


def run(control):
    scenario = live.SCENARIO_BY_ID["weather"]
    module = ROOT / TARGET
    live.prepare_server(module, scenario)
    live.prepare_client(module, TARGET, scenario)
    for phase in ("A", "B"):
        env = live.scenario_env(scenario)
        env.update(ENDLESS_WEATHER_CONTROL=str(control).lower(), ENDLESS_WEATHER_PHASE=phase)
        case = live.replace(scenario, id=f"weather-{'control' if control else 'endless'}-{phase}")
        marker = "ENDLESS_WEATHER_LOGOUT" if phase == "A" else "ENDLESS_WEATHER"
        server = (marker + "_SERVER_PASS",)
        client = (marker + "_CLIENT_PASS", "ENDLESS_DRY_NETHER y=512 rainLevel=")
        if control:
            server += ("ENDLESS_WEATHER_CONTROL_SERVER",)
            client += ("ENDLESS_LIVE_JOIN_TEST_PASS weather control without Endless",)
        live.run_live_session(ROOT, TARGET, TARGET, case, 300, env, server, client)
        live.wait_for_world_shutdown(module / "run/live-join/server/live-join-world")


if __name__ == "__main__":
    with live.checkout_lock(ROOT):
        run(True)
        run(False)
