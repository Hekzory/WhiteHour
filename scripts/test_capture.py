"""Capture controller checks without a running game."""

import unittest
from io import StringIO
from unittest.mock import MagicMock, Mock, call, patch

import benchmark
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
