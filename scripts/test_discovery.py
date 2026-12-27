"""Check the structure capture plan without launching Minecraft."""

import math
import unittest
from unittest.mock import MagicMock, Mock, patch

import discovery
from smoke import ROOT


class DiscoveryTests(unittest.TestCase):
    @patch("motion.request")
    def test_templates_and_cameras_share_one_loaded_area(self, request):
        check, shot = MagicMock(), Mock()
        discovery.capture(None, check, shot)
        commands = [call.args[0] for call in check.call_args_list]
        self.assertEqual([cmd for cmd in commands if cmd.startswith("tp ")],
                         ["tp Capture {x} {y} {z} {yaw} {pitch}".format(**discovery.ANCHOR)])
        batch = check.batch.return_value.__enter__.return_value.call_args_list
        templates = [call.args[0].split()[2] for call in batch if call.args[0].startswith("place template ")]
        root = ROOT / "src/main/resources/data/whitehour/structure"
        self.assertCountEqual(templates, ["whitehour:" + path.relative_to(root).with_suffix("").as_posix()
                                         for path in root.rglob("*.nbt")])
        self.assertEqual(tuple(call.args[0] for call in shot.call_args_list), discovery.SCENES)
        self.assertEqual(tuple(call.kwargs["name"] for call in request.call_args_list), discovery.SCENES)
        for call in request.call_args_list:
            pose = call.kwargs
            with self.subTest(scene=pose["name"]):
                self.assertEqual({k: pose[k] for k in discovery.ANCHOR}, discovery.ANCHOR)
                camera = pose["camera"]
                x, y, z = pose["marker"]
                # The server streams six chunks around the player, not the detached camera.
                self.assertLess(math.hypot(x - pose["x"], z - pose["z"]), 6 * 16)
                dx, dy, dz = x + 0.5 - camera["x"], y + 0.5 - camera["y"], z + 0.5 - camera["z"]
                yaw = math.degrees(math.atan2(-dx, dz))
                pitch = math.degrees(math.atan2(-dy, math.hypot(dx, dz)))
                self.assertLess(abs(math.remainder(yaw - camera["yaw"], 360)), 30)
                self.assertLess(abs(pitch - camera["pitch"]), 30)
