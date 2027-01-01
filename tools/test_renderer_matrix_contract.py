"""Protect the real optimized-renderer compatibility matrix from silent coverage loss."""
from pathlib import Path
import jenkins
import unittest

ROOT = Path(__file__).resolve().parents[1]
RUNNER = ROOT / "tools/render_smoke_test.py"

class RendererMatrixContractTest(unittest.TestCase):
    def test_every_supported_line_has_an_optimized_renderer(self):
        rows = [(r["target"], r["backend"], r["renderer"]) for r in jenkins.RENDERERS]
        self.assertEqual(len(rows), 15)
        self.assertEqual(len(rows), len(set(rows)), "Duplicate renderer matrix lane")
        supported = {
            ("forge-1.20.1", "embeddium"),
            ("fabric-1.20.1", "sodium"),
            ("fabric-1.21.1", "sodium"),
            ("neoforge-1.21.1", "sodium"),
            ("neoforge-1.21.1", "embeddium"),
            ("neoforge-26.1.2", "sodium"),
        }
        actual = {(target.strip(), renderer.strip()) for target, _, renderer in rows}
        self.assertFalse(supported - actual, f"Missing optimized renderer lanes: {supported - actual}")

    def test_matrix_requires_native_framebuffer_evidence_not_server_only_state(self):
        runner = RUNNER.read_text(encoding="utf-8")
        for row in jenkins.RENDERERS:
            args = jenkins.render_args(row)
            self.assertEqual(args[:4], ["--target", row["target"], "--renderer", row["renderer"]])
        lane = dict(target="fabric-1.21.1", renderer="sodium", backend="sodium-0.8", pin="SMxNOGZ6")
        valid = dict(lane, head="a"*40, dirty=False, backend="sodium", captures=10, rendererVersion="0.8.13")
        jenkins.check_render(valid, "a"*40, lane)
        for key, value in (("head","b"*40), ("dirty",True), ("backend","iris"), ("captures",0), ("captures",7), ("captures",9),
                           ("target","neoforge-1.21.1"), ("renderer","embeddium"), ("pin",None),
                           ("oculus_pin","unexpected")):
            with self.assertRaises(ValueError):
                jenkins.check_render({**valid, key:value}, "a"*40, lane)
        for scenario in (
            "fixture--80", "fixture-512", "fixture-1000000",
            "fixture-reload", "12-fixture-edit",
        ):
            self.assertIn(scenario, runner)
        self.assertIn("not record[renderer]", runner)
        self.assertIn("Missing or duplicate native framebuffer captures", runner)
        self.assertIn("complete mesh output", runner)

if __name__ == "__main__":
    unittest.main()
