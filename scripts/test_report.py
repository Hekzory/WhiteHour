"""Frame comparison and bot comment checks. No GitHub writes."""

import json
import os
import subprocess
import tempfile
import unittest
from functools import partial
from io import StringIO
from itertools import pairwise
from pathlib import Path
from unittest.mock import patch

import benchmark
import motion
import report
import report_comment as comment
from PIL import Image

SHA = "a" * 40
URL = "https://github.com/user-attachments/assets/7b321c58-2e13-4998-b7ed-083c15a93ae8"
ARTIFACT = "https://github.com/test/mod/actions/runs/99/artifacts/42"


class BenchmarkCliTests(unittest.TestCase):
    @patch.dict(os.environ, MINECRAFT_EULA="")
    def test_nonpositive_frames_are_rejected_before_setup(self):
        for count in ("0", "-1"):
            with self.subTest(count=count), patch("sys.argv", ["benchmark.py", "base.jar", "--frames", count]):
                with patch("sys.stderr", new_callable=StringIO) as stderr, self.assertRaises(SystemExit) as error:
                    benchmark.main()
                self.assertEqual(error.exception.code, 2)
                self.assertIn("--frames must be a positive integer", stderr.getvalue())


class ComparisonTests(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.folder = Path(tmp.name)
        self.output = self.folder / "report"
        self.enterContext(patch.dict(
            os.environ, HEAD_SHA=SHA, BASE_SHA="b" * 40, GITHUB_REPOSITORY="test/mod",
            GITHUB_REPOSITORY_ID="45", ARTIFACT_URL=ARTIFACT, PR_NUMBER="2", BENCHMARK_ATTACHMENTS_TOKEN="", GH_TOKEN="job",
        ))
        for side in ("base", "head"):
            path = self.folder / side
            path.mkdir()
            for scene in report.SCENES:
                image = Image.new("RGB", (192, 96))
                if side == "head" and scene == "fog":
                    image.putpixel((1, 1), (0, 0, 1))
                image.save(path / f"{scene}.png")
            (path / "metrics.json").write_text(json.dumps({
                "renderer": "Vulkan (Mesa llvmpipe)",
                "uiFallback": side == "base",
                "scenes": {name: [4, 8, 24] if side == "base" else [5, 6, 30] for name in report.SCENES},
            }))
            steps = [{"tick": tick, "sound": f"minecraft:block.{material}.step"}
                     for tick, material in zip((0, 7, 15, 23), ("wood", "wood", "gravel", "gravel"))]
            replay = ([{"tick": tick, "sound": "minecraft:block.gravel.step"} for tick in (5, 12, 19)]
                      if side == "base" else [s | {"tick": s["tick"] + 5} for s in steps])
            (path / "echo-trace.json").write_text(json.dumps({"input": steps, "echo": replay}))

    def test_timings(self):
        self.assertEqual(report.timings(list(range(20, 0, -1))), (10.5, 19))
        for bad in ([], [0], [-4], [True], [float("inf")], [float("nan")], ["10"], 8):
            with self.assertRaises(ValueError):
                report.timings(bad)

    def test_gallery_and_native_pixel_count(self):
        report.generate(self.folder)
        changes = json.loads((self.output / "changes.json").read_text())
        self.assertEqual(changes["fog"], [1, 192 * 96])
        self.assertEqual(changes["menu"], [0, 192 * 96])
        md = (self.output / "report.md").read_text()
        self.assertIn("8.00 → 6.00 | -25.0%", md)
        self.assertIn("24.00 → 30.00 | +25.0%", md)
        self.assertEqual(md.count("n/a"), 2)
        html = (self.output / "index.html").read_text()
        self.assertNotIn('id="journal"', html)
        self.assertNotIn("Field Journal", md)
        for scene in report.SCENES:
            self.assertIn(f'id="{scene}"', html)
            self.assertIn(f'src="{scene}.png"', html)
            self.assertTrue((self.output / f"{scene}.png").is_file())
        with Image.open(self.output / "fog.png") as strip:
            self.assertEqual(strip.getpixel((4 + 1, 22 + 1)), (0, 0, 0))
            self.assertEqual(strip.getpixel((8 + 192 + 1, 22 + 1)), (0, 0, 1))
            self.assertEqual(strip.getpixel((12 + 384 + 1, 22 + 1)), (8, 3, 1))

    def write_ui_stills(self):
        for views in report.UI_STILLS.values():
            for index, frame in enumerate(views, 1):
                image = Image.new("RGB", (192, 96))
                image.save(self.folder / "base" / f"{frame}.png")
                image.putpixel((1, 1), (0, 0, index))
                image.save(self.folder / "head" / f"{frame}.png")

    def test_ui_stills_append_labelled_rows_without_extra_timings_or_attachments(self):
        self.write_ui_stills()
        report.generate(self.folder)
        changes = json.loads((self.output / "changes.json").read_text())
        self.assertEqual(list(changes), list(report.SCENES))
        html = (self.output / "index.html").read_text()
        height = 96 + 22 + 4
        for scene, views in report.UI_STILLS.items():
            self.assertEqual(changes[scene], [len(views), 192 * 96 * (len(views) + 1)])
            with Image.open(self.output / f"{scene}.png") as sheet:
                self.assertEqual(sheet.height, height * (len(views) + 1))
                header = sheet.crop((0, 0, 192, 22))
                for row, (frame, title) in enumerate(views.items(), 1):
                    self.assertIn(title, html)
                    for side in ("base", "head"):
                        self.assertIn(f'href="../{side}/{frame}.png"', html)
                    y = height * row
                    self.assertNotEqual(sheet.crop((0, y, 192, y + 22)), header)
                    self.assertEqual(sheet.getpixel((5, y + 23)), (0, 0, 0))
                    self.assertEqual(sheet.getpixel((201, y + 23)), (0, 0, row))
                    self.assertEqual(sheet.getpixel((397, y + 23)), (8 * row, 3 * row, row))
        writes, _ = self.publish([[]])
        self.assertEqual(writes[0][2].count(f"]({URL})"), 22)

    def test_offhand_jade_comparison_requires_both_views_but_accepts_older_pairs(self):
        self.write_ui_stills()
        (self.folder / "head" / "compact_reading.png").unlink()
        with self.assertRaises(FileNotFoundError):
            report.generate(self.folder)
        (self.folder / "base" / "compact_reading.png").unlink()
        report.generate(self.folder)
        html = (self.output / "index.html").read_text()
        self.assertIn("clock_reading.png", html)
        self.assertNotIn("compact_reading.png", html)

    def test_partial_or_mismatched_ui_views_are_rejected(self):
        path = self.folder / "head" / "clock_tooltip.png"
        Image.new("RGB", (192, 96)).save(path)
        with self.assertRaises(FileNotFoundError):
            report.generate(self.folder)
        self.write_ui_stills()
        Image.new("RGB", (96, 48)).save(path)
        with self.assertRaisesRegex(ValueError, "different dimensions"):
            report.generate(self.folder)
        Image.new("RGB", (96, 48)).save(self.folder / "base" / path.name)
        with self.assertRaisesRegex(ValueError, "different width"):
            report.generate(self.folder)

    def write_stills(self, flag, paired=False):
        for side in ("base", "head"):
            path = self.folder / side / "metrics.json"
            enabled = paired or side == "head"
            path.write_text(json.dumps(json.loads(path.read_text()) | {flag: enabled}))
            if enabled:
                for index, frame in enumerate(report.STILL_GROUPS[flag].views, 1):
                    image = Image.new("RGB", (192, 96))
                    if side == "head":
                        image.putpixel((1, 1), (0, 0, index))
                    image.save(path.parent / f"{frame}.png")

    def test_discovery_head_only_has_three_new_views_per_sheet_and_no_fake_diffs(self):
        self.write_ui_stills()
        report.generate(self.folder)
        previous = (self.output / "changes.json").read_bytes()
        self.write_stills("discovery")
        report.generate(self.folder)
        self.assertEqual(previous, (self.output / "changes.json").read_bytes())
        html = (self.output / "index.html").read_text()
        md = (self.output / "report.md").read_text()
        self.assertIn('id="discovery"', html)
        self.assertIn("### Discovery", md)
        self.assertEqual(md.count("New · Head only"), 15)
        colors = {name: index for index, name in enumerate(report.DISCOVERY_STILLS, 1)}
        attached = []
        for scene, frames in report.DISCOVERY_SHEETS.items():
            self.assertEqual(len(frames), 3)
            attached.extend(frames)
            with Image.open(self.output / f"{scene}.png") as sheet:
                for index, frame in enumerate(frames):
                    self.assertEqual(sheet.getpixel((5 + index * 196, sheet.height - 99)), (0, 0, colors[frame]))
                    self.assertIn(f'href="../head/{frame}.png"', html)
                    self.assertNotIn(f'../base/{frame}.png', html)
                    self.assertFalse((self.output / f"{frame}.png").exists())
                    self.assertIn(report.DISCOVERY_STILLS[frame], md)
        self.assertCountEqual(attached, report.DISCOVERY_STILLS)
        writes, _ = self.publish([[]])
        self.assertEqual(writes[0][2].count(f"]({URL})"), 22)
        self.assertIn("New · Head only", writes[0][2])

    def test_discovery_pairs_get_individual_native_counts_and_full_size_diffs_without_timings(self):
        self.write_stills("discovery", paired=True)
        report.generate(self.folder)
        changes = json.loads((self.output / "changes.json").read_text())
        html = (self.output / "index.html").read_text()
        md = (self.output / "report.md").read_text().split("### Discovery")[1]
        self.assertNotIn("New", md)
        self.assertNotIn("ms)", md)
        for scene, frames in report.DISCOVERY_SHEETS.items():
            self.assertEqual(changes[scene], [0, 192 * 96])
            with Image.open(self.output / f"{scene}.png") as sheet:
                self.assertEqual(sheet.height, 4 * (96 + 22 + 4))
            for frame in frames:
                self.assertEqual(changes[frame], [1, 192 * 96])
                self.assertIn(report.DISCOVERY_STILLS[frame], md)
                for directory in ("../base/", "../head/", ""):
                    self.assertIn(f'href="{directory}{frame}.png"', html)
                with Image.open(self.output / f"{frame}.png") as diff:
                    self.assertEqual(diff.size, (192, 96))
                    self.assertEqual(diff.getbbox(), (1, 1, 2, 2))
        self.assertEqual(md.count("1 (0.01%)"), len(report.DISCOVERY_STILLS))
        writes, _ = self.publish([[]])
        self.assertEqual(writes[0][2].count(f"]({URL})"), 22)

    def test_discovery_requires_all_promised_captures_at_matching_sizes(self):
        self.write_stills("discovery")
        path = self.folder / "head/discovery_known.png"
        path.unlink()
        with self.assertRaises(FileNotFoundError):
            report.generate(self.folder)
        Image.new("RGB", (96, 48)).save(path)
        with self.assertRaisesRegex(ValueError, "different dimensions"):
            report.generate(self.folder)
        self.write_stills("discovery", paired=True)
        path = self.folder / "base/workshop_inside.png"
        path.unlink()
        with self.assertRaises(FileNotFoundError):
            report.generate(self.folder)
        Image.new("RGB", (96, 48)).save(path)
        with self.assertRaisesRegex(ValueError, "different dimensions"):
            report.generate(self.folder)

    def test_discovery_downscales_only_the_attachment(self):
        noise = Image.effect_noise((192, 96), 64)
        for paired in (False, True):
            self.write_stills("discovery", paired)
            shot = self.folder / "head/marks.png"
            Image.merge("RGB", (noise, noise, Image.new("L", noise.size, 255))).save(shot)
            original = shot.read_bytes()
            with patch.object(report, "ATTACHMENT_LIMIT", 16 * 1024):
                report.generate(self.folder)
                self.assertLess((self.output / "hands_clock.png").stat().st_size, report.ATTACHMENT_LIMIT)
            self.assertEqual(shot.read_bytes(), original)
            if paired:
                changes = json.loads((self.output / "changes.json").read_text())
                self.assertEqual(changes["marks"], [192 * 96, 192 * 96])
                with Image.open(self.output / "marks.png") as diff:
                    self.assertEqual(diff.size, noise.size)

    def test_new_journal_shares_menu_sheet_without_changing_discovery_or_timed_counts(self):
        self.write_stills("discovery", paired=True)
        report.generate(self.folder)
        previous = (self.output / "changes.json").read_bytes()
        self.write_stills("journal")
        report.generate(self.folder)
        self.assertEqual(previous, (self.output / "changes.json").read_bytes())
        html = (self.output / "index.html").read_text()
        self.assertIn('href="#journal"', html)
        self.assertIn('id="journal"', html)
        md = (self.output / "report.md").read_text()
        self.assertIn("### Field Journal", md)
        self.assertEqual(md.count("New · Head only"), 2)
        self.assertIn("| Inside the lantern workshop | Third person · Three-quarter view | 1 (0.01%) |", md)
        self.assertEqual(list(report.JOURNAL_STILLS), ["journal_lantern", "journal_wisp"])
        with Image.open(self.output / "menu.png") as sheet:
            self.assertEqual(sheet.height, 2 * (96 + 22 + 4))
            for index, (frame, title) in enumerate(report.JOURNAL_STILLS.items()):
                self.assertEqual(sheet.getpixel((98 + 5 + index * 196, sheet.height - 99)), (0, 0, index + 1))
                self.assertIn(f"| {title} | Main menu | New · Head only |", md)
                self.assertIn(f'href="../head/{frame}.png"', html)
                self.assertNotIn(f'../base/{frame}.png', html)
                self.assertFalse((self.output / f"{frame}.png").exists())
        writes, _ = self.publish([[]])
        self.assertEqual(writes[0][2].count(f"]({URL})"), 22)
        self.assertIn("### Field Journal", writes[0][2])

    def test_journal_pairs_have_full_size_diffs_and_independent_counts(self):
        self.write_stills("journal", paired=True)
        report.generate(self.folder)
        changes = json.loads((self.output / "changes.json").read_text())
        html = (self.output / "index.html").read_text()
        md = (self.output / "report.md").read_text().split("### Field Journal")[1]
        self.assertEqual(changes["menu"], [0, 192 * 96])
        with Image.open(self.output / "menu.png") as sheet:
            self.assertEqual(sheet.height, 3 * (96 + 22 + 4))
        for frame, title in report.JOURNAL_STILLS.items():
            self.assertEqual(changes[frame], [1, 192 * 96])
            self.assertIn(f"| {title} | Main menu | 1 (0.01%) |", md)
            for directory in ("../base/", "../head/", ""):
                self.assertIn(f'href="{directory}{frame}.png"', html)
            with Image.open(self.output / f"{frame}.png") as diff:
                self.assertEqual(diff.size, (192, 96))
                self.assertEqual(diff.getbbox(), (1, 1, 2, 2))

    def test_journal_requires_both_pages_on_each_supported_side(self):
        for side in ("head", "base"):
            self.write_stills("journal", paired=side == "base")
            path = self.folder / side / "journal_wisp.png"
            path.unlink()
            with self.assertRaises(FileNotFoundError):
                report.generate(self.folder)
            Image.new("RGB", (96, 48)).save(path)
            with self.assertRaisesRegex(ValueError, "different dimensions"):
                report.generate(self.folder)

    def test_attachment_limit_also_applies_to_still_only_sheets(self):
        noise = Image.effect_noise((192, 96), 64)
        Image.merge("RGB", (Image.new("L", noise.size, 255), noise, noise)).save(self.folder / "head/menu.png")
        with patch.object(report, "ATTACHMENT_LIMIT", 16 * 1024):
            report.generate(self.folder)
            self.assertLess((self.output / "menu.png").stat().st_size, report.ATTACHMENT_LIMIT)
        with Image.open(self.output / "menu.png") as sheet:
            self.assertLess(sheet.width, 192 * 3)
        changes = json.loads((self.output / "changes.json").read_text())
        self.assertEqual(changes["menu"], [192 * 96, 192 * 96])

    def test_bad_inputs_are_not_comparable(self):
        path = self.folder / "head" / "metrics.json"
        valid = json.loads(path.read_text())
        for patch_data in ({"renderer": "Other GPU"}, {"renderer": "foo\n@user"}, {"scenes": {}},
                           {"uiFallback": 1}, {"discovery": "false"}, {"journal": 1}):
            path.write_text(json.dumps(valid | patch_data))
            with self.assertRaises(ValueError):
                report.load_metrics(self.folder)
        path.write_text(json.dumps(valid))
        Image.new("RGB", (128, 64)).save(self.folder / "head/menu.png")
        with self.assertRaisesRegex(ValueError, "different dimensions"):
            report.generate(self.folder)

    def test_waterfront_counts_cliff_pixels_in_the_lower_view(self):
        client = self.folder / "client"
        client.mkdir()
        Image.new("RGB", (192, 96)).save(client / "water.png")
        for side in ("base", "head"):
            shore = Image.new("RGB", (192, 96), "navy")
            if side == "base":
                for y in range(96):
                    shore.putpixel((112, y), (180, 218, 255))
            shore.save(client / "shore.png")
            benchmark.save_scene(client, self.folder / side, "water")
        report.generate(self.folder)
        changes = json.loads((self.output / "changes.json").read_text())
        self.assertEqual(changes["water"], [96, 192 * 96 * 2])
        with Image.open(self.folder / "base/water.png") as strip:
            self.assertEqual(strip.getpixel((112, 95)), (0, 0, 0))
            self.assertEqual(strip.getpixel((112, 96)), (180, 218, 255))

    def test_motion_compares_signed_changes_and_keeps_still_metrics(self):
        for route in motion.ROUTES:
            for i in range(motion.frame_count(route)):
                # Identical camera motion cancels. A residual that flips from +12 to -12 should register.
                for side in ("base", "head"):
                    gray = 50 + 10 * (i % motion.STEPS)
                    if side == "head":
                        gray += 12 if i < 2 else -12
                    Image.new("L", (192, 96), gray).save(self.folder / side / f"{route}_{i}.png")
        report.generate(self.folder)
        stats = json.loads((self.output / "motion.json").read_text())
        self.assertEqual(set(stats), set(motion.ROUTES))
        changes = json.loads((self.output / "changes.json").read_text())
        self.assertEqual(set(changes), set(report.SCENES))
        html = (self.output / "index.html").read_text()
        self.assertEqual(html.count('type="range"'), len(motion.ROUTES))
        for route, (scene, title) in motion.ROUTES.items():
            self.assertEqual(len(stats[route]), motion.frame_count(route) - 1)
            self.assertEqual(stats[route][:2], [[10, 10, 0], [10, 14, 1]])
            self.assertEqual(changes[scene], [int(scene == "fog"), 192 * 96])
            self.assertIn(f'id="motion-{route}"', html)
            self.assertIn(title, html)
            for source in ("../base/", "../head/", ""):
                self.assertIn(f'src="{source}{route}_1.png"', html)
            with Image.open(self.output / f"{route}_1.png") as heat:
                self.assertEqual(heat.getpixel((0, 0)), (96, 36, 12))
            with Image.open(self.output / f"{scene}.png") as strip:
                self.assertGreater(strip.height, 96 + 22 + 4)
        self.assertIn("Peak motion mismatch   100.00%", html)
        self.assertIn('id="motion-road" data-delay="50"', html)
        self.assertIn('src="road_60.png"', html)
        writes, _ = self.publish([[]])
        self.assertEqual(writes[0][2].count(f"]({URL})"), 22)

    def test_road_moves_every_frame_without_more_teleports(self):
        commands, shots = [], []
        motion.road(self.folder, lambda line, _: commands.append(line), shots.append)
        self.assertEqual(len(commands), 1)
        self.assertEqual(shots, ["road_60"])
        request = json.loads((self.folder / "pose.json").read_text())
        path = request["path"]
        self.assertEqual(len(path), 61)
        expected = ([0, 0, 0.2, 0, 0], [0.2, 0, 0, 0, 0], [0, 0, 0, 1.5, 0])
        for i, (start, end) in enumerate(pairwise(path)):
            delta = [round(end[key] - start[key], 5) for key in ("x", "y", "z", "yaw", "pitch")]
            self.assertEqual(delta, expected[i // 20])

    def test_warning_sweep_starts_fresh_after_shore_and_only_advances(self):
        for patterns in (False, True):
            with self.subTest(patterns=patterns):
                commands = []

                def check(command, *args, **kwargs):
                    if command.startswith("whitehour "):
                        commands.append(command)

                def shot(name):
                    if name.startswith("warning_"):
                        pose = json.loads((self.folder / "pose.json").read_text())
                        self.assertEqual(commands[-1], f"whitehour time {round(86400 * (1 - pose['warning']))}")

                benchmark.shore(check, patterns, shot)
                self.assertEqual(commands[-1], "whitehour time 21600")
                commands.clear()
                motion.capture(self.folder, check, shot, partial(benchmark.set_phase, check, patterns))
                warning = commands[:commands.index("whitehour phase retreat")]
                expected = ["whitehour phase warning"]
                if patterns:
                    expected.append("whitehour pattern normal 0")
                expected.extend(f"whitehour time {s}" for s in (79488, 64800, 50112, 36288, 21600, 6912))
                self.assertEqual(warning, expected)

    def test_camera_paths_preserve_every_stop_and_real_player_checks(self):
        teleports, requests, frames = [], [], []

        def check(command, *args, **kwargs):
            if command.startswith("tp Capture "):
                teleports.append(command)

        def shot(marker):
            pose = json.loads((self.folder / "pose.json").read_text())
            name = pose["name"]
            requests.append(pose)
            if "path" in pose:
                self.assertEqual(len(pose["path"]), motion.frame_count(name))
                self.assertEqual(pose.get("continuous", False), name in ("road", "flight"))
                frames.extend(f"{name}_{i}" for i in range(len(pose["path"])))
            else:
                frames.append(name)
            self.assertEqual(marker, frames[-1])

        motion.capture(self.folder, check, shot, lambda **kwargs: None)
        self.assertCountEqual(frames, [f"{name}_{i}" for name in motion.ROUTES for i in range(motion.frame_count(name))])
        self.assertEqual(len(frames), 151)
        self.assertEqual(len(requests), 51)
        self.assertEqual(len(teleports), 46)
        self.assertEqual(teleports.count("tp Capture 0.5 70 0.5 0 5"), 1)
        paths = {p["name"]: p for p in requests if "path" in p}
        self.assertEqual(set(paths), {"road", "flight", "treeline", "turn", "cliff", "dew", "glass", "snow", "stairs"})
        for name in ("dew", "cliff", "turn"):
            self.assertEqual(paths[name]["y"], 70.09375)
        for pose in requests:
            if "path" not in pose:
                self.assertEqual(pose["boat"], pose["name"].startswith("boat_"))
                self.assertIn("tp Capture {x} {y} {z} {yaw} {pitch}".format(**pose), teleports)

    def test_snow_and_crest_sweeps_keep_the_observer_over_the_same_spot(self):
        requests = []

        def shot(name):
            requests.append(json.loads((self.folder / "pose.json").read_text()))

        motion.capture(self.folder, lambda *args, **kwargs: None, shot, lambda **kwargs: None)
        views = {p["name"]: p for p in requests}
        flight = views["flight"]["path"]
        self.assertEqual(len(flight), motion.frame_count("flight"))
        self.assertGreater(min(flight[0]["y"], flight[-1]["y"]), 96)
        self.assertLess(min(view["y"] for view in flight), 80)
        self.assertEqual(views["treeline"]["z"], -12.5)
        distances = [p["z"] + 71.5 for p in views["treeline"]["path"]]
        self.assertIn(64, distances)
        self.assertTrue(all(a > b for a, b in pairwise(distances)))
        self.assertLess(distances[-1], 40)
        snow = views["snow"]["path"]
        crest = [views[f"crest_{i}"] for i in range(motion.frame_count("crest"))]
        self.assertEqual(len({(p["x"], p["z"], p["yaw"]) for p in snow + crest}), 1)
        self.assertEqual(views["snow"]["y"], 70)
        self.assertGreaterEqual(snow[0]["pitch"], 40)
        self.assertLessEqual(snow[-1]["pitch"], -35)
        self.assertTrue(all(a["pitch"] > b["pitch"] for a, b in pairwise(snow)))
        self.assertEqual(len({p["pitch"] for p in crest}), 1)
        self.assertTrue(all(a["y"] < b["y"] for a, b in pairwise(crest)))
        self.assertFalse(any(p.get("last") for p in requests[:-1]))
        self.assertTrue(requests[-1]["last"])

    def test_incomplete_or_resized_motion_is_rejected(self):
        with patch.dict(motion.ROUTES, {"route": ("water", "River")}, clear=True):
            for side in ("base", "head"):
                Image.new("L", (192, 96)).save(self.folder / side / "route_0.png")
            with self.assertRaises(FileNotFoundError):
                report.generate(self.folder)
            for side in ("base", "head"):
                Image.new("L", (96, 48)).save(self.folder / side / "route_1.png")
            with self.assertRaisesRegex(ValueError, "different dimensions"):
                report.generate(self.folder)

    def test_jade_previews_focus_on_the_tooltip_but_count_the_whole_frame(self):
        for scene in ("jade_gauge", "jade_lantern"):
            before = Image.new("RGB", (960, 540))
            after = before.copy()
            after.putpixel((480, 70), (255, 255, 255))
            after.putpixel((0, 500), (255, 255, 255))
            before.save(self.folder / "base" / f"{scene}.png")
            after.save(self.folder / "head" / f"{scene}.png")
        report.generate(self.folder)
        changes = json.loads((self.output / "changes.json").read_text())
        for scene in ("jade_gauge", "jade_lantern"):
            self.assertEqual(changes[scene], [2, 960 * 540])
            with Image.open(self.output / f"{scene}.png") as strip:
                self.assertEqual(strip.size, (3 * 480 + 16, 144 + 24 + 4))
                self.assertEqual(strip.getpixel((8 + 480 + 240, 24 + 70)), (255, 255, 255))

    def test_echo_chart_shows_actual_materials_and_ticks_without_changing_scene_metrics(self):
        for side in ("base", "head"):
            Image.new("RGB", (960, 540)).save(self.folder / side / "echo.png")
        report.generate(self.folder)
        changes = json.loads((self.output / "changes.json").read_text())
        self.assertEqual(changes["echo"], [0, 960 * 540])
        with Image.open(self.output / "echo.png") as strip:
            self.assertEqual(strip.height, 48 + 540 + 192 + 7)
            # First queued beat, then the fourth one that only the new recording contains.
            for tick, left, right in ((5, "#a9cedb", "#f0bf80"), (28, "#17292e", "#a9cedb")):
                x = 7 + int(960 * (0.2 + tick * 0.025)) - 61
                y = 48 + 540 + 144
                self.assertEqual(strip.getpixel((x, y)), tuple(bytes.fromhex(left[1:])))
                self.assertEqual(strip.getpixel((x + 967, y)), tuple(bytes.fromhex(right[1:])))

    def publish(self, comments, sha=SHA, *, upload_denied=False):
        writes, uploads = [], []

        def api(method, endpoint, *args, **kwargs):
            if endpoint.endswith("/pulls/2"):
                return {"state": "open", "head": {"sha": sha}}
            if method == "GET":
                return comments
            if endpoint.startswith("https://uploads.github.com"):
                uploads.append(kwargs["token"])
                if upload_denied:
                    raise subprocess.CalledProcessError(1, ["gh", "api"], stderr="HTTP 403")
                return {"url": URL}
            writes.append((method, endpoint, json.loads(kwargs["body"])["body"]))

        with patch.object(comment, "api", side_effect=api), patch("builtins.print"):
            comment.publish(self.folder)
        return writes, uploads

    def test_untrusted_markdown_is_never_posted_and_stale_runs_are_skipped(self):
        report.generate(self.folder)
        (self.output / "report.md").write_text("untrusted @mention")
        writes, uploads = self.publish([[]], upload_denied=True)
        self.assertEqual(uploads, ["job"])
        self.assertEqual(writes[0][:2], ("POST", "repos/test/mod/issues/2/comments"))
        self.assertIn(ARTIFACT, writes[0][2])
        self.assertNotIn("@mention", writes[0][2])
        self.assertEqual(self.publish([[]], sha="old"), ([], []))
        os.environ["ARTIFACT_URL"] = "https://other.invalid"
        with self.assertRaises(ValueError):
            self.publish([[]], upload_denied=True)

    def test_default_token_is_tried_before_linking_the_artifact(self):
        report.generate(self.folder)
        writes, uploads = self.publish([[]])
        self.assertEqual(uploads, ["job"] * 3)
        self.assertIn(URL, writes[0][2])
        self.assertNotIn(ARTIFACT, writes[0][2])

    def test_native_attachments_are_cached_and_only_bot_comments_are_edited(self):
        report.generate(self.folder)
        os.environ["BENCHMARK_ATTACHMENTS_TOKEN"] = "upload"
        writes, uploads = self.publish([[]])
        self.assertEqual(uploads, ["upload"] * 3)  # Identical strips share an upload.
        body = writes[0][2]
        self.assertEqual(body.count(f"]({URL})"), len(report.SCENES))
        self.assertIn("#### Jade · Mist Gauge", body)
        self.assertIn("#### Jade · Ward Lantern", body)
        self.assertEqual(len(report.SCENES), 22)
        for name in ("hands_gauge", "hands_clock", "lantern_front", "lantern_side", "passerby", "echo",
                     "bridge", "forest", "ward", "shelter", "breach", "companion", "ceiling", "water", "transition", "wind"):
            self.assertIn("#### " + report.SCENES[name], body)
        human = {"id": 5, "user": {"login": "human"}, "body": body}
        bot = {"id": 7, "user": {"login": "github-actions[bot]"}, "body": body}
        writes, uploads = self.publish([[human], [bot]])
        self.assertEqual(uploads, [])
        self.assertEqual(writes[0][:2], ("PATCH", "repos/test/mod/issues/comments/7"))
        self.assertFalse(comment.cached(body.replace("github.com", "other.invalid")))
        (self.output / "fog.png").write_bytes(b"not a PNG")
        with self.assertRaises(ValueError):
            self.publish([[bot]])

    def test_only_uploads_get_the_attachment_credential(self):
        os.environ.update(GH_TOKEN="job", BENCHMARK_ATTACHMENTS_TOKEN="secret", GH_DEBUG="api")
        with patch.object(subprocess, "run") as process:
            process.return_value.stdout = "{}"
            for token in (None, "secret"):
                comment.api("GET", "endpoint", token=token)
                env = process.call_args.kwargs["env"]
                self.assertEqual(env["GH_TOKEN"], token or "job")
                self.assertNotIn("BENCHMARK_ATTACHMENTS_TOKEN", env)
                self.assertNotIn("GH_DEBUG", env)


if __name__ == "__main__":
    unittest.main()
