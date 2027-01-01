"""Capture controller checks without a running game."""

import unittest
from io import StringIO
from unittest.mock import MagicMock, Mock, call, patch

import benchmark
import motion
from smoke import Commands


class CommandTests(unittest.TestCase):
    def setUp(self):
        self.enterContext(patch("sys.stdout", new_callable=StringIO))
        self.stdin = Mock()
        self.wait = Mock(return_value="Successfully filled")
        self.check = Commands(self.stdin, self.wait)

    def test_bounded_groups_and_distinct_markers_in_order(self):
        with self.check.batch() as place:
            for i in range(17):
                place(f"fill {i}", "Successfully filled")
            self.assertEqual(self.wait.call_count, 16)
        self.assertEqual(self.stdin.flush.call_count, 2)
        sent = [write.args[0].split("\nsay ")[1].strip() for write in self.stdin.write.call_args_list]
        self.assertEqual(len(set(sent)), 17)
        self.assertEqual(self.wait.call_args_list, [call(marker, 30) for marker in sent])

    def test_empty_result_fails_even_between_matching_replies(self):
        self.wait.side_effect = ["Successfully filled", "", "Successfully filled"]
        with self.assertRaisesRegex(AssertionError, "fill 1.*received ''"):
            with self.check.batch() as place:
                for i in range(3):
                    place(f"fill {i}", "Successfully filled")

    @patch("smoke.time.sleep")
    def test_retry_waits_for_each_reply(self, sleep):
        self.wait.side_effect = ["", "Test passed"]
        self.check("execute if loaded 48 69 64", "Test passed", retry=True)
        self.assertEqual(self.stdin.flush.call_count, 2)
        sleep.assert_called_once_with(0.1)

    def test_stage_batches_only_blocks_after_loading_and_before_phase(self):
        check = MagicMock()
        benchmark.stage(check, patterns=True)
        loaded = call("execute if loaded 48 69 64", "Test passed", retry=True)
        phase = call("whitehour phase whiteout", "whiteout")
        calls = check.mock_calls
        self.assertLess(calls.index(loaded), calls.index(call.batch()))
        self.assertLess(calls.index(call.batch().__exit__(None, None, None)), calls.index(phase))
        blocks = check.batch.return_value.__enter__.return_value.call_args_list
        self.assertGreater(len(blocks), 100)
        self.assertTrue(all(block.args[0].startswith(("fill ", "setblock ")) for block in blocks))


class MarkerTests(unittest.TestCase):
    def test_window_is_untimed_and_restores_the_room_before_door_grace(self):
        run = MagicMock()
        benchmark.landscape(run.check, True, run.shot)
        self.assertEqual(benchmark.SEQUENCES["shelter"], ("shelter_window",))
        self.assertNotIn("shelter_window", benchmark.SCENES)
        inside = call.check("tp Capture 0.5 70 -9.5 -7 5", "Teleported")
        debug = "execute as Capture at @s run whitehour debug"
        closed = call.check(debug, "sheltered=true", retry=True)
        run.assert_has_calls([
            inside, closed, call.shot("shelter"),
            call.check("fill -4 74 -4 4 74 -3 spruce_planks", "Successfully filled"),
            call.check("fill 0 74 -2 4 74 -1 spruce_planks", "Successfully filled"),
            call.check("tp Capture 0.57 70 -6.35 18 1.47", "Teleported"),
            call.shot("shelter_window"),
            call.check("fill -4 74 -4 4 74 -1 air replace spruce_planks", "Successfully filled 28 block"),
            inside, closed,
            call.check("setblock 2 70 -5 spruce_door[half=lower,facing=south,open=true]", "Changed the block"),
            call.check(debug, "sheltered=false", retry=True), call.shot("breach"),
        ])

    @patch("motion.request")
    def test_discovery_follows_the_last_sweep_and_closes_after_the_copy_hint(self, request):
        check, shot = Mock(), Mock()
        motion.capture(None, check, shot, Mock(), last=False)
        self.assertEqual(request.call_args.kwargs["name"], "stairs")
        self.assertFalse(request.call_args.kwargs["last"])
        request.reset_mock()
        shot.reset_mock()
        benchmark.capture_finds(None, check, shot, journal=False, baseline=True)
        names = [item.kwargs["name"] for item in request.call_args_list]
        self.assertEqual(names, ["discovery_hands", "discovery_items", "discovery_unread",
                                 "discovery_known", "discovery_copy"])
        self.assertEqual([item.args[0] for item in shot.call_args_list], names)
        self.assertEqual([item.kwargs["last"] for item in request.call_args_list], [False] * 4 + [True])
        self.assertCountEqual([*benchmark.discovery.SCENES, *names], benchmark.DISCOVERY_STILLS)
        self.assertFalse(any("field_journal" in c.args[0] for c in check.call_args_list))
        self.assertFalse(any("unless items" in c.args[0] for c in check.call_args_list))

    @patch("motion.request")
    def test_journal_follows_discovery_and_finishes_on_the_recipe(self, request):
        check, shot = Mock(), Mock()
        benchmark.capture_finds(None, check, shot, journal=True, baseline=False)
        poses = [item.kwargs for item in request.call_args_list]
        names = [pose["name"] for pose in poses]
        self.assertEqual(names[-3:], ["discovery_copy", "journal_wisp", "journal_lantern"])
        self.assertEqual([item.args[0] for item in shot.call_args_list], names)
        self.assertEqual([pose["name"] for pose in poses if pose["last"]], ["journal_lantern"])
        self.assertCountEqual(names[-2:], benchmark.JOURNAL_STILLS)
        check.assert_any_call("execute unless items entity Capture weapon.mainhand whitehour:lantern_drawing",
                              "Test passed")
        check.assert_called_with("item replace entity Capture weapon.mainhand with whitehour:field_journal", "Replaced")

    @patch("motion.request")
    def test_boat_poses_follow_distinct_mounted_hulls_at_rest(self, request):
        check, shot = Mock(), Mock()
        motion.capture(None, check, shot, Mock())
        commands = [item.args[0] for item in check.call_args_list]
        poses = [item.kwargs for item in request.call_args_list if item.kwargs.get("boat")]
        self.assertEqual(len(poses), 6)
        self.assertEqual(commands.count("ride Capture dismount"), len(poses))
        for i, pose in enumerate(poses):
            self.assertEqual(pose["name"], f"boat_{i}")
            self.assertEqual(pose["y"], 70)
            self.assertAlmostEqual(pose["hullY"], 69.523264, places=5)
            summon = 'summon spruce_boat {x} {hullY} {z} {{Tags:["skiff{index}"]}}'.format(index=i, **pose)
            mount = f"ride Capture mount @e[tag=skiff{i},limit=1]"
            self.assertLess(commands.index(summon), commands.index(mount))
            shot.assert_any_call(pose["name"])
            shot.assert_any_call(f"hearth_{i}")

    @patch("benchmark.time.sleep")
    def test_marker_polling_and_client_exit(self, sleep):
        client, marker = Mock(), Mock()
        marker.name = "fog.png"
        marker.is_file.side_effect = [False, True, False]
        client.poll.side_effect = [None, 1]
        benchmark.wait_for(client, marker)
        with self.assertRaisesRegex(RuntimeError, "fog.png"):
            benchmark.wait_for(client, marker)
        sleep.assert_called_once_with(0.025)
