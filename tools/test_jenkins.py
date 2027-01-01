import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import jenkins as ci
import live_join_test as live


class SuiteTest(unittest.TestCase):
    def test_partition_is_total_disjoint_and_repeatable(self):
        for count in range(1, len(live.LIVE_CASES) + len(ci.RENDERERS) + 1):
            plan = ci.plan(count)
            self.assertEqual(plan, ci.plan(count))
            self.assertEqual(len(plan), count)
            self.assertTrue(all(s["units"] > 0 for s in plan))
            self.assertCountEqual([case for s in plan for case in s["live"]], live.LIVE_CASES)
            self.assertCountEqual([row for s in plan for row in s["render"]], ci.RENDERERS)
        lanes = ci.plan(8)
        self.assertLessEqual(max(l["units"] for l in lanes), 36)
        self.assertLessEqual(sum(len({c[0] for c in l["live"]} |
                                    {r["target"] for r in l["render"]}) for l in lanes), 9)
        for count in (0, len(live.LIVE_CASES) + len(ci.RENDERERS) + 1):
            with self.assertRaises(ValueError):
                ci.plan(count)

    def test_renderer_override_cannot_reuse_default_receipt(self):
        for row in ci.RENDERERS:
            if 'pin' not in row:
                continue
            receipt = dict(row, dirty=False, head='a', backend='sodium', captures=len(ci.SHOTS))
            for wrong in (None, '0.6.13+mc1.21.1', '0.8.130'):
                with self.assertRaises(ValueError):
                    ci.check_render(dict(receipt, rendererVersion=wrong), 'a', row)
            ci.check_render(dict(receipt, rendererVersion='0.8.13+mc1.21.1'), 'a', row)

    def test_worker_ports_do_not_overlap(self):
        with ci.worker_port() as first, ci.worker_port() as second:
            self.assertNotEqual(first, second)

    def test_no_compile_only_preflight(self):
        with tempfile.TemporaryDirectory() as tmp, patch.object(live, "run_live_session") as session, \
                patch.object(live, "run_integrated_rejoin") as integrated, \
                patch.object(live.subprocess, "run") as gradle:
            for name in ("extended-server", "same-jvm-rejoin"):
                live._run_scenario(Path(tmp), "fabric-1.20.1", "fabric-1.20.1", live.SCENARIO_BY_ID[name], 300)
            session.assert_called_once()
            integrated.assert_called_once()
            gradle.assert_not_called()

    def test_shard_merge_rejects_missing_duplicate_stale_and_wrong_assignment(self):
        with tempfile.TemporaryDirectory() as tmp, patch.object(ci, "ROOT", Path(tmp)), \
                patch.object(ci, "clean_head", return_value="a"*40), patch.object(ci, "bundle") as bundle:
            frames = Path(tmp) / "build/render-smoke"
            frames.mkdir(parents=True)
            def native(rows):
                return [dict(lane=row, path=str(ci.RENDERERS.index(row)) + "/pass.json") for row in rows]
            with patch.object(ci, "live"), patch.object(ci, "render", side_effect=native):
                for i in reversed(range(8)):
                    ci.shard(i, 8)
            ci.collect(8)
            bundle.assert_called_once()
            self.assertEqual([r["lane"] for r in json.loads((frames / "matrix.json").read_text())], ci.RENDERERS)
            receipt = Path(tmp) / "build/worker-receipts/0.json"
            data = json.loads(receipt.read_text())
            receipt.unlink()
            with self.assertRaises(ValueError):
                ci.collect(8)
            for invalid in (dict(head="b"*40), dict(index=1), dict(count=7),
                            dict(live=data["live"] * 2), dict(frames=[])):
                receipt.write_text(json.dumps({**data, **invalid}))
                with self.assertRaises(ValueError):
                    ci.collect(8)
            bundle.assert_called_once()
