import io
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import Mock, patch

import ci_policy
import live_join_test as live


class VerificationPolicyTest(unittest.TestCase):
    def test_documentation_only_skips_boots(self):
        self.assertFalse(ci_policy.needs_live(["README.md", "docs/testing.md", "changelogs/v0.5.txt"]))

    def test_runtime_build_workflow_and_unknown_paths_require_boots(self):
        for path in ["build.gradle", "settings.gradle", "gradle.properties", "gradle/wrapper/gradle-wrapper.properties",
                     "tools/test_live_join_test.py", "Jenkinsfile",
                     "common/src/main/resources/test.txt", "unknown.file"]:
            with self.subTest(path=path):
                self.assertTrue(ci_policy.needs_live(["README.md", path]))
        self.assertTrue(ci_policy.needs_live([]))

    def test_remote_ticket_evidence_belongs_to_each_cold_phase(self):
        for phase in ("A", "B"):
            marker = f"ENDLESS_REMOTE_TICKET_{phase}_PASS"
            self.assertIn(marker, live.cold_restart_server_markers(live.SCENARIO_BY_ID["cold-restart"], phase))
            self.assertNotIn(marker, live.cold_restart_server_markers(live.SCENARIO_BY_ID["create-cold-restart"], phase))

    def test_ae2_requires_a_client_terminal_sync(self):
        scenario = live.SCENARIO_BY_ID["ae2-cold-restart"]
        self.assertIn("ENDLESS_AE2_TERMINAL_PASS y=1000000 emeralds=17", scenario.required_client_markers)

    def test_optional_mod_lanes_are_isolated(self):
        flags = {"maps-probe": "ENDLESS_MAP_PROBE", "c2chunk-probe": "ENDLESS_C2_PROBE",
                 "ae2-cold-restart": "ENDLESS_TEST_AE2", "ftb-cold-restart": "ENDLESS_TEST_FTB"}
        for scenario in live.SCENARIOS:
            env = live.scenario_env(scenario)
            for name, flag in flags.items():
                enabled = scenario.id == name or (name == "c2chunk-probe" and scenario.id == "c2chunk-cold-restart")
                self.assertEqual(str(enabled).lower(), env[flag])
        for name in flags:
            self.assertEqual(["neoforge-1.21.1"], [t for t, case in live.LIVE_CASES if case == name])
        for phase in ("A", "B"):
            required = live.cold_restart_server_markers(live.SCENARIO_BY_ID["ae2-cold-restart"], phase)
            for y in (160, -1000000, 1000000):
                self.assertIn(f"ENDLESS_AE2_GRID_PASS phase={phase} y={y}", required)

    def test_restart_revisit_contract(self):
        for mod in ("ae2", "ftb"):
            case = live.SCENARIO_BY_ID[f"{mod}-cold-restart"]
            marker = f"ENDLESS_REVISIT_PASS mod={mod} pagesEvicted=true barrels=3"
            self.assertNotIn(marker, live.cold_restart_server_markers(case, "A"))
            self.assertIn(marker, live.cold_restart_server_markers(case, "B"))
        self.assertIn("ENDLESS_C2_REMOTE_PASS phase=B sections=40 evicted=true",
                      live.cold_restart_server_markers(live.SCENARIO_BY_ID["c2chunk-cold-restart"], "B"))
        for phase in ("A", "B"):
            self.assertIn(f"ENDLESS_ACTIVE_BEARING_PASS restart={str(phase == 'B').lower()} variants=5 rotating=true",
                          live.cold_restart_server_markers(live.SCENARIO_BY_ID["active-bearing"], phase))

    def test_unique_matrix(self):
        self.assertEqual(len(live.SCENARIOS), len({s.id for s in live.SCENARIOS}))
        self.assertEqual(62, len(live.LIVE_CASES))
        self.assertEqual(len(live.LIVE_CASES), len(set(live.LIVE_CASES)))

    def test_native_create_gameplay_groups_require_outputs_on_pinned_loaders(self):
        for group in live.CREATE_GAMEPLAY_GROUPS:
            scenario = live.SCENARIO_BY_ID["create-gameplay-" + group.lower()]
            self.assertTrue(scenario.create)
            self.assertFalse(scenario.gameplay)
            self.assertIn("ENDLESS_CREATE_GAMETESTS_PASS group=" + group, scenario.required_server_markers)
            self.assertEqual(group, live.scenario_env(scenario)["ENDLESS_TEST_CREATE_GROUP"])
            self.assertIn(("neoforge-1.21.1", scenario.id), live.LIVE_CASES)
            if group != "Regressions":
                self.assertIn(("forge-1.20.1", scenario.id), live.LIVE_CASES)
            else:
                self.assertNotIn(("forge-1.20.1", scenario.id), live.LIVE_CASES)
        self.assertIn("ENDLESS_CREATE_GAMETESTS_FAIL", live.SERVER_FATAL_MARKERS)
        for target, scenario in live.LIVE_CASES:
            if scenario.startswith("create-gameplay-"):
                self.assertIn(target, live.CREATE_TARGETS)

    def test_player_workflows_require_authoritative_server_and_client_outcomes(self):
        scenario = live.SCENARIO_BY_ID["create-player-workflows"]
        self.assertTrue(scenario.create)
        self.assertIn("ENDLESS_CREATE_PLAYER_SERVER_PASS", scenario.required_server_markers)
        self.assertIn("ENDLESS_CREATE_PLAYER_CLIENT_PASS", scenario.required_client_markers)
        self.assertEqual("true", live.scenario_env(scenario)["ENDLESS_TEST_CREATE_PLAYER"])
        self.assertEqual(set(live.CREATE_TARGETS), {target for target, name in live.LIVE_CASES if name == scenario.id})
        self.assertEqual("false", live.scenario_env(live.SCENARIO_BY_ID["create-compat"])["ENDLESS_TEST_CREATE_PLAYER"])

    def test_train_workflows_require_client_rides_and_native_server_arrivals(self):
        scenario = live.SCENARIO_BY_ID["create-train-workflows"]
        self.assertTrue(scenario.create)
        self.assertIn("ENDLESS_CREATE_TRAIN_SERVER_PASS", scenario.required_server_markers)
        self.assertIn("ENDLESS_CREATE_TRAIN_CLIENT_PASS", scenario.required_client_markers)
        self.assertEqual("true", live.scenario_env(scenario)["ENDLESS_TEST_CREATE_TRAINS"])
        self.assertEqual(set(live.CREATE_TARGETS), {target for target, name in live.LIVE_CASES if name == scenario.id})
        self.assertEqual("false", live.scenario_env(live.SCENARIO_BY_ID["create-compat"])["ENDLESS_TEST_CREATE_TRAINS"])

    def test_restart_replay_requires_one_distinct_identity(self):
        import train_restart
        marker = "ENDLESS_TRAIN_CHECKPOINT y=319 "
        uid = "380df991-f603-344c-a090-369bad2a924a"
        line = f"{marker}passenger={uid} train={uid} rider={uid}\n"
        self.assertEqual((uid, uid, uid), train_restart.identity(line * 2, marker))
        for invalid in ("", line + line.replace("rider=3", "rider=4")):
            with self.assertRaises(ValueError):
                train_restart.identity(invalid, marker)

    def test_second_ftb_client_is_required_only_after_restart(self):
        case = live.SCENARIO_BY_ID["ftb-cold-restart"]
        for phase, count in (("A", 0), ("B", 3)):
            markers = live.cold_restart_server_markers(case, phase)
            self.assertEqual(count, sum(m.startswith("ENDLESS_FTB_VISITOR_DENIED") for m in markers))

    def test_million_gameplay_cannot_degrade_to_join_only(self):
        scenario = next(s for s in live.SCENARIOS if s.id == "million-gameplay")
        self.assertEqual(live.MILLION_BUILD_HEIGHT, scenario.expected)
        self.assertTrue(scenario.gameplay)
        for marker in ["ENDLESS_PATHFINDING_PASS", "ENDLESS_CLIENT_INTERACTION_SERVER_PASS",
                       "ENDLESS_CLIENT_PLACEMENT_PERSISTENCE_PASS", "ENDLESS_HIGH_Y_SERVER_PASS"]:
            self.assertIn(marker, scenario.required_server_markers)
        for edge in ["lower", "upper"]:
            self.assertIn(f"ENDLESS_CLIENT_PREDICTION_PASS edge={edge}", scenario.required_client_markers)
            self.assertIn(f"ENDLESS_RENDER_PATH_PASS edge={edge}", scenario.required_client_markers)
        self.assertIn("ENDLESS_CLIENT_PERSISTENT_PLACEMENT_PASS", scenario.required_client_markers)

    def test_full_envelope_gameplay_is_a_real_client_gate(self):
        scenario = next(s for s in live.SCENARIOS if s.id == "full-envelope-gameplay")
        self.assertEqual(live.FAR_BUILD_HEIGHT, scenario.expected)
        self.assertTrue(scenario.gameplay)
        self.assertIn("ENDLESS_CLIENT_PLACEMENT_PERSISTENCE_PASS", scenario.required_server_markers)
        self.assertIn("ENDLESS_CLIENT_PERSISTENT_PLACEMENT_PASS", scenario.required_client_markers)
        for edge in ["lower", "upper"]:
            self.assertIn(f"ENDLESS_RENDER_PATH_PASS edge={edge}", scenario.required_client_markers)

    def test_new_versions_have_real_runtime_gate_without_legacy_waystones(self):
        scenario = next(s for s in live.SCENARIOS if s.id == "port-runtime")
        self.assertTrue(scenario.gameplay)
        self.assertFalse(scenario.waystones)
        self.assertNotIn("ENDLESS_WAYSTONES_SPARSE_PASS", scenario.required_server_markers)
        for marker in ["ENDLESS_PATHFINDING_PASS", "ENDLESS_CLIENT_INTERACTION_SERVER_PASS",
                       "ENDLESS_CLIENT_PLACEMENT_PERSISTENCE_PASS", "ENDLESS_HIGH_Y_SERVER_PASS"]:
            self.assertIn(marker, scenario.required_server_markers)
        for target in live.PORT_TARGETS:
            self.assertIn((target, "port-runtime"), live.LIVE_CASES)

    def test_create_compat_is_scoped_to_supported_loaders(self):
        scenario = next(s for s in live.SCENARIOS if s.id == "create-compat")
        self.assertTrue(scenario.create)
        self.assertTrue(scenario.gameplay)
        self.assertFalse(scenario.waystones)
        self.assertIn("ENDLESS_CREATE_SPARSE_PASS", scenario.required_server_markers)
        self.assertIn("ENDLESS_CREATE_KINETIC_PASS", scenario.required_server_markers)
        self.assertIn("ENDLESS_CREATE_ROTATION_SYNC_PASS", scenario.required_client_markers)
        self.assertNotIn("ENDLESS_WAYSTONES_SPARSE_PASS", scenario.required_server_markers)
        create_cases = {case for case in live.LIVE_CASES if case[1] == "create-compat"}
        self.assertEqual(
            {("forge-1.20.1", "create-compat"), ("neoforge-1.21.1", "create-compat")},
            create_cases,
        )
    def test_create_cold_restart_is_scoped_to_supported_loaders(self):
        scenario = next(s for s in live.SCENARIOS if s.id == "create-cold-restart")
        self.assertTrue(scenario.create)
        self.assertTrue(scenario.cold_restart)
        self.assertEqual(live.MILLION_BUILD_HEIGHT, scenario.expected)
        self.assertIn("ENDLESS_CREATE_KINETIC_COLD_RESTART_PASS", scenario.required_server_markers)
        create_cases = {case for case in live.LIVE_CASES if case[1] == "create-cold-restart"}
        self.assertEqual(
            {("forge-1.20.1", "create-cold-restart"), ("neoforge-1.21.1", "create-cold-restart")},
            create_cases,
        )

    def test_default_contraption_characterization_is_required_only_in_create_phase_b(self):
        scenario = live.SCENARIO_BY_ID["create-cold-restart"]
        control = "ENDLESS_CREATE_CONTRAPTION_2047_CONTROL_PASS"
        limitation = "ENDLESS_CREATE_CONTRAPTION_EXACT_POSITION_PASS"
        for marker in (control, limitation):
            self.assertIn(marker, live.cold_restart_server_markers(scenario, "B"))
            self.assertNotIn(marker, live.cold_restart_server_markers(scenario, "A"))
            self.assertNotIn(marker, live.cold_restart_server_markers(live.SCENARIO_BY_ID["cold-restart"], "B"))
        self.assertEqual(1, live.cold_restart_server_markers(scenario, "B").count(limitation))
        for marker in ("ENDLESS_CREATE_MIGRATION_PASS", "ENDLESS_CREATE_PARTIAL_MIGRATION_PASS",
                       "ENDLESS_CREATE_UNAVAILABLE_SOURCE_PASS", "ENDLESS_CREATE_ALIASED_LEGACY_ROOTS_PASS",
                       "ENDLESS_CREATE_INTERRUPTED_SAVE_PASS", "ENDLESS_CREATE_MARKED_INTERRUPTED_SAVE_PASS", "ENDLESS_CREATE_UNRESOLVED_ALIASES_PASS",
                       "ENDLESS_CREATE_ALLOCATOR_FAIL_CLOSED_PASS",
                       "ENDLESS_CREATE_KINETIC_COLD_RESTART_PASS", "ENDLESS_COLD_RESTART_PHASE_B_PASS"):
            self.assertIn(marker, live.cold_restart_server_markers(scenario, "B"))
        with self.assertRaises(ValueError):
            live.cold_restart_server_markers(scenario, "C")
        with self.assertRaises(ValueError):
            live.cold_restart_server_markers(live.SCENARIO_BY_ID["create-compat"], "B")

    def test_same_jvm_rejoin_is_exact_integrated_lifecycle_gate(self):
        scenario = next(s for s in live.SCENARIOS if s.id == "same-jvm-rejoin")
        self.assertTrue(scenario.integrated_rejoin)
        self.assertEqual("integrated", scenario.server_kind)
        self.assertEqual(live.MILLION_BUILD_HEIGHT, scenario.expected)
        self.assertEqual(12, scenario.render_distance)
        self.assertEqual((live.SAME_JVM_REJOIN_PASS_MARKER,), scenario.required_client_markers)
        self.assertFalse(scenario.required_server_markers)

    def test_full_envelope_rejoin_matches_manual_be_render_regression(self):
        scenario = next(s for s in live.SCENARIOS if s.id == "same-jvm-rejoin-full-envelope")
        self.assertTrue(scenario.integrated_rejoin)
        self.assertEqual(live.FAR_BUILD_HEIGHT, scenario.expected)
        self.assertEqual(6_000_000, scenario.integrated_target_y)
        self.assertFalse(scenario.integrated_legacy_layout)
        self.assertEqual(12, scenario.render_distance)
        for target in live.PORT_REJOIN_TARGETS:
            self.assertIn((target, scenario.id), live.LIVE_CASES)

    def test_scenario_environment_does_not_leak(self):
        with patch.dict(live.os.environ, {"ENDLESS_TEST_WAYSTONES": "true", "ENDLESS_TEST_CREATE": "true", "ENDLESS_TEST_EXTREME": "true"}):
            for s in live.SCENARIOS:
                env = live.scenario_env(s)
                self.assertEqual(str(s.gameplay).lower(), env["ENDLESS_TEST_EXTREME"])
                self.assertEqual(str(s.waystones).lower(), env["ENDLESS_TEST_WAYSTONES"])
                self.assertEqual(str(s.create).lower(), env["ENDLESS_TEST_CREATE"])
                self.assertEqual(str(s.id == "far-envelope").lower(), env["ENDLESS_TEST_FAR"])
                self.assertEqual("", env["ENDLESS_TEST_COLD_RESTART_PHASE"])
                self.assertEqual(str(s.integrated_rejoin).lower(), env["ENDLESS_TEST_SAME_JVM_REJOIN"])
                self.assertEqual(str(s.integrated_target_y), env["ENDLESS_TEST_TARGET_Y"])
                self.assertEqual(str(s.integrated_legacy_layout).lower(), env["ENDLESS_TEST_LEGACY_LAYOUT"])

    def test_modern_rejoin_requires_visible_ordinary_meshes(self):
        for target in live.PORT_REJOIN_TARGETS:
            for name in ("same-jvm-rejoin", "same-jvm-rejoin-full-envelope"):
                scenario = live.SCENARIO_BY_ID[name]
                self.assertEqual(12, scenario.render_distance)
                self.assertIn("ENDLESS_VISIBLE_STONE_MESH_PASS",
                              live.required_client_markers_for(target, scenario))
        legacy = live.SCENARIO_BY_ID["same-jvm-rejoin"]
        self.assertEqual(legacy.required_client_markers,
                         live.required_client_markers_for("fabric-1.20.1", legacy))

    def test_cold_restart_uses_far_envelope(self):
        scenario = live.SCENARIO_BY_ID["cold-restart"]
        self.assertEqual(live.FAR_BUILD_HEIGHT, scenario.expected)

    def test_windows_graphical_session_selection_is_dynamic(self):
        sessions = [(0, 4, ""), (3, 0, "RdpUser"), (7, 0, "ConsoleUser")]
        self.assertEqual(3, live.choose_windows_interactive_session(3, 7, sessions))
        self.assertEqual(7, live.choose_windows_interactive_session(0, 7, sessions))
        self.assertEqual(3, live.choose_windows_interactive_session(0, 99, sessions))
        self.assertFalse(live.needs_windows_interactive_bridge(7, 7))
        self.assertTrue(live.needs_windows_interactive_bridge(0, 7))

    def test_windows_graphical_session_selection_rejects_noninteractive(self):
        with self.assertRaisesRegex(RuntimeError, "active logged-in Windows desktop"):
            live.choose_windows_interactive_session(0, 1, [(0, 4, ""), (1, 4, "ConsoleUser")])
    def test_receipts_require_complete_exact_head(self):
        with tempfile.TemporaryDirectory() as tmp:
            directory = Path(tmp)
            for target, scenario_id in live.LIVE_CASES:
                (directory / f"{target}--{scenario_id}.pass").write_text("abc123\n")
            live.verify_receipts(directory, "abc123")
            receipt = next(directory.glob("*.pass"))
            receipt.write_text("old-head\n")
            with self.assertRaisesRegex(RuntimeError, "stale"):
                live.verify_receipts(directory, "abc123")
            receipt.unlink()
            with self.assertRaisesRegex(RuntimeError, "missing"):
                live.verify_receipts(directory, "abc123")
            receipt.write_text("abc123\n")
            (directory / "unexpected.pass").write_text("abc123\n")
            with self.assertRaisesRegex(RuntimeError, "extra"):
                live.verify_receipts(directory, "abc123")

    def test_checkout_lock_excludes_concurrent_runner_and_releases(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            with live.checkout_lock(root):
                with self.assertRaisesRegex(RuntimeError, "owns this checkout"):
                    with live.checkout_lock(root):
                        self.fail("second runner acquired the checkout")
            with live.checkout_lock(root):
                pass


class OutputEvidenceTest(unittest.TestCase):
    def pump(self, text):
        process = Mock(stdout=io.StringIO(text))
        process.poll.return_value = 0
        with patch("builtins.print"):
            pump = live.OutputPump(process, "test")
            pump.thread.join(timeout=2)
        return pump

    def test_console_forwarding_survives_non_cp1252_text(self):
        escaped = live.console_safe("timing=12 μs", "cp1252")
        self.assertIn(r"\u03bc", escaped)

    def test_history_retains_consumed_markers(self):
        pump = self.pump("ready\nmechanics pass\n")
        self.assertEqual("ready\n", pump.wait_for(("ready",), 1))
        pump.wait_until_seen(("mechanics pass",), 1)

    def test_cold_restart_waits_for_native_world_lock(self):
        with tempfile.TemporaryDirectory() as tmp:
            world = Path(tmp)
            (world / "session.lock").write_bytes(b"lock")
            self.assertTrue(live.world_session_unlocked(world))
            with patch.object(live, "world_session_unlocked", side_effect=[False, False, True]), patch.object(live.time, "sleep") as pause:
                live.wait_for_world_shutdown(world)
                self.assertEqual(2, pause.call_count)
            with patch.object(live, "world_session_unlocked", return_value=False):
                with self.assertRaisesRegex(RuntimeError, "world lock still held"):
                    live.wait_for_world_shutdown(world, timeout=0)

    def test_missing_marker_fails_even_when_process_exited_cleanly(self):
        pump = self.pump("joined\n")
        with self.assertRaisesRegex(RuntimeError, "missing required"):
            pump.wait_until_seen(("render pass",), 1)

    def test_create_completion_requires_rendered_rotation_evidence(self):
        scenario = live.SCENARIO_BY_ID["create-compat"]
        server = self.pump("\n".join(scenario.required_server_markers) + "\n")
        client = self.pump("\n".join(marker for marker in scenario.required_client_markers
                                    if marker != "ENDLESS_CREATE_ROTATION_SYNC_PASS")
                           + "\n" + live.PASS_MARKER + "\n")
        with self.assertRaisesRegex(RuntimeError, "before server/client completion"):
            live.wait_for_session_completion(client, server, 1, "test",
                                             scenario.required_server_markers,
                                             scenario.required_client_markers)

    def test_create_completion_requires_native_sound_coordinates(self):
        scenario = live.SCENARIO_BY_ID["create-compat"]
        marker = "ENDLESS_CREATE_SOUND_POSITIONS_PASS"
        self.assertIn(marker, scenario.required_client_markers)
        server = self.pump("\n".join(scenario.required_server_markers) + "\n")
        client = self.pump("\n".join(value for value in scenario.required_client_markers if value != marker)
                           + "\n" + live.PASS_MARKER + "\n")
        with self.assertRaisesRegex(RuntimeError, "before server/client completion"):
            live.wait_for_session_completion(client, server, 1, "test",
                                             scenario.required_server_markers,
                                             scenario.required_client_markers)

    def test_failure_wins_over_pass_in_history(self):
        pump = self.pump("PASS\nFAIL\n")
        with self.assertRaisesRegex(RuntimeError, "reported failure"):
            pump.wait_until_seen(("PASS",), 1, ("FAIL",))

    def test_server_failure_wins_over_client_pass(self):
        server = self.pump("ENDLESS_HIGH_Y_SERVER_FAIL fixture\n")
        client = self.pump(live.PASS_MARKER + "\n")
        with self.assertRaisesRegex(RuntimeError, "server reported failure"):
            live.wait_for_live_join_outcome(client, server, 1, "test")

    def test_session_completion_waits_for_server_after_client_pass(self):
        server = Mock(history=[], process=Mock())
        client = Mock(history=[live.PASS_MARKER], process=Mock())
        client.process.poll.return_value = None
        client.exhausted.return_value = False
        server.exhausted.return_value = False
        def complete(_):
            server.history.append("SERVER_DONE")
        with patch.object(live.time, "sleep", side_effect=complete) as wait:
            live.wait_for_session_completion(client, server, 1, "test", ("SERVER_DONE",))
        wait.assert_called_once()

    def test_client_pass_cannot_hide_disconnect_or_early_exit(self):
        for disconnected in (True, False):
            server = Mock(history=["player lost connection: Disconnected"] if disconnected else [])
            client = Mock(history=[live.PASS_MARKER])
            client.process.poll.return_value = 0
            with self.assertRaisesRegex(RuntimeError, "before server/client completion"):
                live.wait_for_session_completion(client, server, 1, "test", ("SERVER_DONE",))

    def test_completion_failure_wins_over_all_pass_markers(self):
        server = self.pump("SERVER_DONE\nENDLESS_COLD_RESTART_FAIL broken\n")
        client = self.pump(live.PASS_MARKER + "\n")
        with self.assertRaisesRegex(RuntimeError, "server reported failure"):
            live.wait_for_session_completion(client, server, 1, "test", ("SERVER_DONE",))

    def test_integrated_rejoin_has_slow_save_wall_clock_floor(self):
        self.assertGreaterEqual(live.INTEGRATED_REJOIN_MIN_TIMEOUT, 600)

    def test_mixin_crash_fails_before_ready_timeout(self):
        pump = self.pump("Critical injection failure\n")
        with self.assertRaisesRegex(RuntimeError, "reported failure"):
            pump.wait_for(live.SERVER_READY_MARKERS, 1, live.SERVER_FATAL_MARKERS)


    def test_prelogin_transport_failure_retries_once_but_assertion_failure_does_not(self):
        scenario = next(s for s in live.SCENARIOS if s.id == "million-gameplay")
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            with patch.object(live, "prepare_server") as prepare_server, \
                 patch.object(live, "prepare_client") as prepare_client, \
                 patch.object(live.subprocess, "run"), \
                 patch.object(live, "run_live_session", side_effect=[live.TransientPreLoginFailure("transport"), None]) as run_session:
                live._run_scenario(root, "fabric-1.20.1", "fabric", scenario, 1)
            self.assertEqual(2, run_session.call_count)
            self.assertEqual(2, prepare_server.call_count)
            self.assertEqual(2, prepare_client.call_count)

        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            with patch.object(live, "prepare_server"), \
                 patch.object(live, "prepare_client"), \
                 patch.object(live.subprocess, "run"), \
                 patch.object(live, "run_live_session", side_effect=RuntimeError("real assertion")) as run_session:
                with self.assertRaisesRegex(RuntimeError, "real assertion"):
                    live._run_scenario(root, "fabric-1.20.1", "fabric", scenario, 1)
            self.assertEqual(1, run_session.call_count)

    def test_cold_restart_retries_prelogin_transport_without_destroying_phase_a_world(self):
        scenario = next(s for s in live.SCENARIOS if s.id == "create-cold-restart")
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            effects = [
                live.TransientPreLoginFailure("phase-a transport"),
                None,
                live.TransientPreLoginFailure("phase-b transport"),
                None,
            ]
            with patch.object(live, "prepare_server") as prepare_server, \
                 patch.object(live, "prepare_client") as prepare_client, \
                 patch.object(live.subprocess, "run"), \
                 patch.object(live, "verify_missing_allocator_rejected"), \
                 patch.object(live, "run_live_session", side_effect=effects) as run_session:
                live._run_scenario(root, "forge-1.20.1", "forge-1.20.1", scenario, 1)

            self.assertEqual(4, run_session.call_count)
            self.assertEqual(2, prepare_server.call_count)
            self.assertEqual(4, prepare_client.call_count)
            self.assertEqual("A", run_session.call_args_list[1].args[5]["ENDLESS_TEST_COLD_RESTART_PHASE"])
            self.assertEqual("B", run_session.call_args_list[2].args[5]["ENDLESS_TEST_COLD_RESTART_PHASE"])
            self.assertEqual("B", run_session.call_args_list[3].args[5]["ENDLESS_TEST_COLD_RESTART_PHASE"])

    def test_both_loader_cold_restarts_enforce_default_contraption_evidence(self):
        scenario = live.SCENARIO_BY_ID["create-cold-restart"]
        for target in ("forge-1.20.1", "neoforge-1.21.1"):
            with self.subTest(target=target), tempfile.TemporaryDirectory() as tmp:
                with patch.object(live, "prepare_server"), patch.object(live, "prepare_client"), \
                     patch.object(live.subprocess, "run"), patch.object(live, "verify_missing_allocator_rejected"), \
                     patch.object(live, "run_live_session") as run_session:
                    live._run_scenario(Path(tmp), target, target, scenario, 1)
                self.assertEqual(2, run_session.call_count)
                self.assertEqual(live.cold_restart_server_markers(scenario, "B"), run_session.call_args.args[6])

    def test_missing_default_contraption_marker_cannot_pass_completion(self):
        scenario = live.SCENARIO_BY_ID["create-cold-restart"]
        markers = live.cold_restart_server_markers(scenario, "B")
        limitation = "ENDLESS_CREATE_CONTRAPTION_EXACT_POSITION_PASS"
        server = self.pump("\n".join(marker for marker in markers if marker != limitation) + "\n")
        client = self.pump(live.PASS_MARKER + "\n")
        with self.assertRaisesRegex(RuntimeError, "before server/client completion"):
            live.wait_for_session_completion(client, server, 1, "test", markers)

    def test_missing_kinetic_accounting_evidence_cannot_pass_completion(self):
        scenario = live.SCENARIO_BY_ID["create-cold-restart"]
        markers = live.cold_restart_server_markers(scenario, "B")
        for missing in ("ENDLESS_CREATE_PARTIAL_MIGRATION_PASS", "ENDLESS_CREATE_UNAVAILABLE_SOURCE_PASS",
                        "ENDLESS_CREATE_ALIASED_LEGACY_ROOTS_PASS",
                        "ENDLESS_CREATE_INTERRUPTED_SAVE_PASS", "ENDLESS_CREATE_MARKED_INTERRUPTED_SAVE_PASS", "ENDLESS_CREATE_UNRESOLVED_ALIASES_PASS"):
            server = self.pump("\n".join(marker for marker in markers if marker != missing) + "\n")
            client = self.pump(live.PASS_MARKER + "\n")
            with self.assertRaisesRegex(RuntimeError, "before server/client completion"):
                live.wait_for_session_completion(client, server, 1, "test", markers)

    def test_fixed_contraption_and_expanded_machines_are_mandatory(self):
        scenario = live.SCENARIO_BY_ID["create-cold-restart"]
        markers = live.cold_restart_server_markers(scenario, "B")
        self.assertIn("ENDLESS_CREATE_CONTRAPTION_EXACT_POSITION_PASS", markers)
        self.assertIn("ENDLESS_CREATE_EXPANDED_MACHINES_PASS", markers)
        for missing in ("ENDLESS_CREATE_CONTRAPTION_EXACT_POSITION_PASS", "ENDLESS_CREATE_EXPANDED_MACHINES_PASS"):
            server = self.pump("\n".join(marker for marker in markers if marker != missing) + "\n")
            client = self.pump(live.PASS_MARKER + "\n")
            with self.assertRaisesRegex(RuntimeError, "before server/client completion"):
                live.wait_for_session_completion(client, server, 1, "test", markers)

    def test_create_review_markers_cannot_be_omitted(self):
        cold = live.SCENARIO_BY_ID["create-cold-restart"]
        self.assertIn("ENDLESS_CREATE_MOVING_RESTART_PREPARED", live.cold_restart_server_markers(cold, "A"))
        markers = live.cold_restart_server_markers(cold, "B")
        for missing in ("ENDLESS_CREATE_POSITION_CODECS_PASS", "ENDLESS_CREATE_CHORUS_TELEPORT_PASS", "ENDLESS_CREATE_MOVING_RESTART_PASS",
                        "ENDLESS_CREATE_FACTORY_RESTART_PASS", "ENDLESS_CREATE_LOGISTICS_RESTART_PASS",
                        "ENDLESS_CREATE_GANTRY_RESTART_PASS", "ENDLESS_CREATE_CLOCKWORK_RESTART_PASS", "ENDLESS_CREATE_CART_RESTART_PASS"):
            self.assertIn(missing, markers)
            server = self.pump("\n".join(marker for marker in markers if marker != missing) + "\n")
            client = self.pump(live.PASS_MARKER + "\n")
            with self.assertRaisesRegex(RuntimeError, "before server/client completion"):
                live.wait_for_session_completion(client, server, 1, "test", markers)
        gameplay = live.SCENARIO_BY_ID["create-compat"]
        self.assertIn("ENDLESS_CREATE_SURVIVAL_SERVER_PASS", gameplay.required_server_markers)
        for marker in ("ENDLESS_CREATE_SURVIVAL_CLIENT_PASS", "ENDLESS_CREATE_DESTRUCTION_POSITIONS_PASS"):
            self.assertIn(marker, gameplay.required_client_markers)

    def test_failure_receipt_survives_exception(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            with patch.object(live.subprocess, "check_output", side_effect=["abc123\n", " M changed\n"]), \
                 patch.object(live, "_run_scenario", side_effect=RuntimeError("test crash")):
                with self.assertRaisesRegex(RuntimeError, "test crash"):
                    live.run_scenario(root, "fabric-1.20.1", "fabric", live.SCENARIOS[0], 1)
            result = json.loads(next(root.rglob("result.json")).read_text())
            self.assertEqual("fail", result["status"])
            self.assertTrue(result["dirty"])
            self.assertEqual("abc123", result["head"])
            self.assertIn("test crash", result["error"])


class AllocatorNegativeControlTest(unittest.TestCase):
    def test_only_independent_mismatch_is_accepted_and_phase_a_is_restored(self):
        scenario = live.SCENARIO_BY_ID["create-cold-restart"]
        for result in ("mismatch", "unrelated", "success"):
            with self.subTest(result=result), tempfile.TemporaryDirectory() as tmp:
                root = Path(tmp)
                world = root / "forge-1.20.1/run/live-join/server/live-join-world"
                allocator = world / "data/endless_create_kinetic_ids.dat"
                allocator.parent.mkdir(parents=True)
                allocator.write_bytes(b"original allocator")
                (world / "endless-live-create-expected-ids.txt").write_text("2033\n2034\n2032\n")
                def session(*args):
                    self.assertFalse(allocator.exists())
                    if result == "success": return
                    evidence = root / "build/live-join-evidence/forge-1.20.1/create-cold-restart-missing-allocator/phase-B"
                    evidence.mkdir(parents=True)
                    (evidence / "server.log").write_text(
                        "ENDLESS_CREATE_PERSISTENCE_MISMATCH" if result == "mismatch" else "unrelated crash")
                    raise RuntimeError("fixture failure")
                with patch.object(live, "prepare_client"), patch.object(live, "run_live_session", side_effect=session):
                    if result == "mismatch":
                        live.verify_missing_allocator_rejected(root, "forge-1.20.1", "forge-1.20.1", scenario, 1)
                    else:
                        with self.assertRaisesRegex(RuntimeError, "unrelated reason|unexpectedly passed"):
                            live.verify_missing_allocator_rejected(root, "forge-1.20.1", "forge-1.20.1", scenario, 1)
                self.assertEqual(b"original allocator", allocator.read_bytes())


if __name__ == "__main__":
    unittest.main()
