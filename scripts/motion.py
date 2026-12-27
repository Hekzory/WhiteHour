"""Untimed camera paths with fixed poses or one position per rendered frame."""
import json

# Each strip is included below a related scene in the PR comment. Keep the
# 22 timed scenes stable across versions of the trusted comment publisher.
ROUTES = {
    "flight": ("ceiling", "Dive into the bank and climb out"),
    "treeline": ("fog", "Four chunks to the trees"),
    "cliff": ("water", "Cliff walk"),
    "turn": ("wind", "Shore turn"),
    "warning": ("fog", "The first bank reaches the road"),
    "dew": ("transition", "Dew across a chunk boundary"),
    "approach": ("ward", "Approach a ward"),
    "door": ("shelter", "Enter and shut the door"),
    "rise": ("ceiling", "Stairs above the bank"),
    "crest": ("ceiling", "Daylight above the mist"),
    "snow": ("forest", "Snow to sky in a clearing"),
    "boat": ("bridge", "Boat under a bridge"),
    "glass": ("forest", "Stained windows"),
    "road": ("forest", "Frozen wind · Forward, sideways and turn"),
    "hearth": ("breach", "A sheltered hearth"),
    "stairs": ("event", "Uphill encounter"),
}
STEPS = 6
FPS = 20
# One second along the gravel path, one across it and one looking left.
# The two corners are shared so neither one introduces a duplicate frame.
ROAD = [
    {"x": -1.5 + 4 * min(FPS, max(0, i - FPS)) / FPS,
     "y": 71.62, "z": 0.5 + 4 * min(FPS, i) / FPS,
     "yaw": 30 * max(0, i - 2 * FPS) / FPS, "pitch": 5}
    for i in range(3 * FPS + 1)
]


def frame_count(route):
    return len(ROAD) if route == "road" else STEPS


def request(client, **pose):
    tmp = client / "pose.tmp"
    tmp.write_text(json.dumps(pose))
    tmp.replace(client / "pose.json")


def road(client, check, shot):
    # Position the player only once. The capture mod then drives the camera
    # in consecutive renders, independent of server ticks and GPU speed.
    start = ROAD[0] | {"y": 70}
    check("tp Capture {x} {y} {z} {yaw} {pitch}".format(**start), "Teleported")
    request(client, name="road", continuous=True, path=ROAD, **start)
    shot(f"road_{len(ROAD) - 1}")


def capture(client, check, shot, set_phase, *, last=True):
    def sweep(route, y, views, *, anchor=0, warning=0, last=False):
        # A horizontal sequence keeps the real player's eye height. The capture
        # mod handles the camera, client ticks, visibility and all PNG writes.
        path = [dict(x=float(x), z=float(z), yaw=yaw, pitch=pitch) for x, z, yaw, pitch in views]
        if len(path) != frame_count(route):
            raise ValueError(f"Incomplete sweep for {route}")
        start = path[anchor] | {"y": y}
        check("tp Capture {x} {y} {z} {yaw} {pitch}".format(**start), "Teleported")
        request(client, name=route, path=path, warning=warning, last=last, **start)
        shot(f"{route}_{len(path) - 1}")

    def pose(route, i, x, y, z, yaw, pitch, *, warning=0):
        # /tp centers integer X/Z arguments in a block. Retain the decimal
        # point so the position we request is also the one the client waits for.
        x, z = float(x), float(z)
        boat = route == "boat"
        if boat:
            # The driver sends boat positions to the server. Reusing the last
            # boat lets a late packet move it back after a teleport. Spawn a
            # fresh seat at each stop and leave the others behind the camera.
            if i:
                check("ride Capture dismount", "stopped riding")
            # A source block is 8/9 full. In AbstractBoat.floatBoat gravity
            # balances buoyancy at 65% immersion of the 9/16-block hull.
            hull_y = y - 1 + 8 / 9 - 0.65 * (9 / 16)
            check(f'summon spruce_boat {x} {hull_y} {z} {{Tags:["skiff{i}"]}}', "Summoned")
        # All warning stops share one observer, but each has a new server deadline.
        if route != "warning" or i == 0:
            check(f"tp Capture {x} {y} {z} {yaw} {pitch}", "Teleported")
        if boat:
            check(f"ride Capture mount @e[tag=skiff{i},limit=1]", "started riding")
        name = f"{route}_{i}"
        request(client, name=name, x=x, y=y, z=z, yaw=yaw, pitch=pitch, boat=boat, warning=warning,
                **({"hullY": hull_y} if boat else {}))
        shot(name)

    # The companion scene uses two extra wards on the way to this house.
    check("setblock 0 70 3 air", "Changed the block")
    check("setblock -2 70 23 air", "Changed the block")
    check("fill 84 70 12 84 70 30 lily_pad", "Successfully filled")
    sweep("cliff", 70.09375, [(84.5, 12.5 + 2 * i, 38, -5) for i in range(STEPS)], warning=0.75)
    sweep("turn", 70.09375, [(84.5, 22.5, 15 + i * 20, 6) for i in range(STEPS)], warning=0.75)

    # Shore is already 75% through its warning. Extending the deadline
    # preserves progress, so start a fresh warning before the first pose.
    for i, progress in enumerate((0.08, 0.25, 0.42, 0.58, 0.75, 0.92)):
        seconds = round(86400 * (1 - progress))
        if i == 0:
            set_phase(warning_seconds=seconds)
        else:
            check(f"whitehour time {seconds}", f"{seconds}s")
        pose("warning", i, 0.5, 70, 0.5, 0, 5, warning=progress)

    # Look back across the water. Cover the old and new texture origins.
    check("whitehour phase retreat", "retreat")
    check("whitehour time 1", "1s")
    check("whitehour status", "White Hour · clear", retry=True)
    sweep("dew", 70.09375, [(84.5, z, -180, 8) for z in (15.5, 15.95, 16.05, 16.5, 23.95, 24.05)])

    check("time set 12600", "12600")
    set_phase()
    road(client, check, shot)

    # Move the low crowns across the opaque limit, with a much taller
    # landmark in the same columns. Look north, away from the original road.
    check("forceload add -64 -96 -16 -32", "Marked")
    check("execute if loaded -40 70 -76", "Test passed", retry=True)
    for x in (-52, -40, -28):
        check(f"fill {x} 70 -72 {x} 83 -72 spruce_log", "Successfully filled")
        for y, r in ((78, 4), (81, 3), (84, 2)):
            check(f"fill {x-r} {y} {-72-r} {x+r} {y+2} {-72+r} spruce_leaves[persistent=true] keep",
                  "Successfully filled")
    check("fill -36 70 -82 -33 117 -79 stone_bricks", "Successfully filled")
    check("fill -37 118 -83 -32 119 -78 copper_block", "Successfully filled")
    # Cross the height gate twice in six consecutive renders. A stale draw
    # list would leave a hole on the climb, even with no change in heading.
    start = dict(x=-39.5, y=70, z=2.5, yaw=180, pitch=12)
    path = [start | {"y": height, "z": start["z"] - i * 2}
            for i, height in enumerate((105, 84, 78, 72, 85, 105))]
    check("tp Capture {x} {y} {z} {yaw} {pitch}".format(**start), "Teleported")
    request(client, name="flight", continuous=True, path=path, **start)
    shot(f"flight_{len(path) - 1}")
    check("time set 6000", "6000")
    # Keep the distant tower and both ends of the track inside the client chunk window.
    sweep("treeline", 70, [(-39.5, z, -180, -10) for z in (2.5, -3.5, -7.5, -12.5, -20.5, -32.5)],
          anchor=3)
    check("whitehour stop", "White Hour · clear")

    # Restore the original roadside light removed for the companion shot.
    # Preparation takes place during clear weather, before this new wave.
    check("setblock 4 73 17 whitehour:ward_lantern", "Changed the block")
    check("execute if block 4 73 17 whitehour:ward_lantern[stage=2]", "Test passed", retry=True)
    check("whitehour inspect 1 70 0", "ward=false")
    check("whitehour inspect 1 70 12", "ward=true")
    set_phase()
    check("time set 16000", "16000")
    for i in range(STEPS):
        pose("approach", i, 1.5, 70, -0.5 + i * 2.5, -12, 3)

    # The house faces south. Look back through the door as the camera backs into safety.
    for i, z in enumerate((-2.5, -4.25, -5.75, -7, -8, -9)):
        if i == 4:
            check("setblock 2 70 -5 spruce_door[half=lower,facing=south,open=false]", "Changed the block")
            check("execute as Capture at @s run whitehour debug", "sheltered=true", retry=True)
        pose("door", i, 2.5, 70, z, 13, 6)

    for i, col in enumerate(("cyan", "orange", "purple")):
        x = i * 2 - 3
        check(f"fill {x} 71 -5 {x} 72 -5 {col}_stained_glass", "Successfully filled")
        check(f"setblock {x} 73 -7 lantern[hanging=true]", "Changed the block")
    check("setblock 0 70 -6 furnace[facing=north]", "Changed the block")
    check("item replace block 0 70 -6 container.0 with cobblestone 32", "Replaced")
    check("item replace block 0 70 -6 container.1 with coal 4", "Replaced")
    check("execute if block 0 70 -6 furnace[lit=true]", "Test passed", retry=True)
    sweep("glass", 70, [(-3.5 + i, 2.5, -180, 1) for i in range(STEPS)])

    for i in range(STEPS):
        pose("hearth", i, -1.5 + 0.6 * i, 70, -9.5, -12 + 6 * i, 6)

    check("time set 12100", "12100")
    # Climb backwards so the next tread doesn't hide the valley.
    for i in range(STEPS):
        check(f"setblock -13 {92+i} {-9-i} stone_brick_stairs[facing=north]", "Changed the block")
    for i in range(STEPS):
        pose("rise", i, -12.5, 93 + i, -8.65 - i, -18, 19)

    check("fill 55 74 28 68 75 30 spruce_planks", "Successfully filled")
    for x in (58, 65):
        check(f"fill {x} 68 28 {x} 73 30 stripped_spruce_log", "Successfully filled")
        check(f"setblock {x} 76 29 lantern", "Changed the block")
    for i in range(STEPS):
        pose("boat", i, 61.5, 70, 23.5 + i * 2, 0, 3)
    check("ride Capture dismount", "stopped riding")

    # Keep the camera fixed while looking through the angles where the
    # near-field grid used to draw concentric arcs on snow and in the sky.
    check("time set 6000", "6000")
    check("fill -36 70 -14 -4 70 34 snow replace air", "Successfully filled")
    for x, z in ((-7, 6), (-8, 18), (-20, 32)):
        check(f"fill {x-3} 70 {z-3} {x+3} 70 {z+3} air replace snow", "Successfully filled")
    sweep("snow", 70, [(-13.5, 0.5, 0, pitch) for pitch in (48, 34, 15, 0, -26, -42)])

    # Keep the horizon in view from just above the ceiling to high overhead.
    for i, y in enumerate((96, 98, 102, 108, 116, 128)):
        check(f"setblock -14 {y-1} 0 stone", "Changed the block")
        pose("crest", i, -13.5, y, 0.5, 0, 8)
    check("time set 12100", "12100")

    # The centre of the departure path is 15 blocks ahead. The old model
    # requires a flat floor and should leave this flight of stairs empty.
    for i in range(3):
        check(f"fill 24 70 {14+i} 30 {70+i} {14+i} spruce_stairs[facing=south]", "Successfully filled")
    check("fill 24 70 17 30 72 22 spruce_planks", "Successfully filled")
    sweep("stairs", 70, [(27.5, 0.5, 0, -4)] * STEPS, last=last)
