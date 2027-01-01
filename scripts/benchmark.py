"""Run two packaged revisions against the same disposable Vulkan scenes."""

import argparse
import json
import os
import re
import shutil
import socket
import subprocess
import tempfile
import time
import zipfile
from functools import partial
from pathlib import Path

import discovery
import motion
from report import DISCOVERY_STILLS, JOURNAL_STILLS, SCENES, UI_STILLS
from smoke import ROOT, server

BUILD = ROOT / "build"
LATE_WARNING_SECONDS = 21600  # 75% through the one-day warning.
OPTIONS = """version:5136
enableVsync:false
graphicsPreset:"custom"
vignette:false
maxFps:260
preferredGraphicsBackend:"vulkan"
onboardAccessibility:false
skipMultiplayerWarning:true
joinedFirstServer:true
tutorialStep:none
hideSplashTexts:true
panoramaScrollSpeed:0.0
musicToast:"never"
pauseOnLostFocus:false
chunkSectionFadeInTime:0.0
renderDistance:6
renderClouds:"false"
guiScale:2
soundCategory_master:0.0
chatVisibility:2
realmsNotifications:false
"""
PROPERTIES = """server-ip=127.0.0.1
online-mode=false
white-list=false
enforce-secure-profile=false
level-type=minecraft:flat
generator-settings={"layers":[{"block":"minecraft:stone","height":133},{"block":"minecraft:grass_block","height":1}],"biome":"minecraft:plains"}
generate-structures=false
level-seed=67190
gamemode=creative
difficulty=peaceful
view-distance=6
simulation-distance=3
pause-when-empty-seconds=-1
"""


def stage(check, patterns):
    check("forceload add -48 -16 48 64", "Marked")
    check("execute if loaded 48 69 64", "Test passed", retry=True)
    check("gamerule minecraft:advance_time false", "false")
    check("gamerule minecraft:random_tick_speed 0", "0")
    check("gamerule minecraft:spawn_mobs false", "false")
    check("time set 12600", "12600")
    check("weather clear", "clear")
    with check.batch() as place:
        build_road(place)
    set_phase(check, patterns)


def build_road(check):
    check("setblock 0 102 0 stone", "Changed the block")
    check("fill -2 69 -8 2 69 64 gravel", "Successfully filled")
    check("fill -2 69 -8 2 69 -6 oak_planks", "Successfully filled")
    for x, z, height in [(-7, 6, 8), (9, 8, 11), (-8, 18, 12), (7, 25, 16), (-20, 32, 24),
                         (-13, 47, 21), (18, 48, 23), (28, 42, 18), (-37, 45, 28), (32, 31, 26)]:
        top = 70 + height
        check(f"fill {x} 70 {z} {x} {top} {z} spruce_log", "Successfully filled")
        # Fixed, layered canopies. Worldgen features would add random differences.
        for dy, radius in enumerate((0, 1, 2, 1, 3, 2, 3, 2, 4, 3, 2, 4, 3, 5, 3, 4, 5)):
            if dy >= height - 2:
                break
            y, r = top + 1 - dy, min(radius, height // 4)
            check(f"fill {x-r} {y} {z-r} {x+r} {y} {z+r} spruce_leaves[persistent=true] keep",
                  "Successfully filled")
    for z in (4, 17, 30):
        check(f"fill 4 70 {z} 4 72 {z} spruce_fence", "Successfully filled")
        check(f"setblock 4 73 {z} lantern", "Changed the block")


def wait_for(client, marker, seconds=180):
    deadline = time.monotonic() + seconds
    while not marker.is_file():
        if client.poll() is not None or time.monotonic() > deadline:
            raise RuntimeError(f"Capture failed waiting for {marker.name}")
        time.sleep(0.025)


def install(directory, jars):
    (directory / "mods").mkdir(parents=True)
    for jar in jars:
        shutil.copyfile(jar, directory / "mods" / Path(jar).name)


# The first shot of each sequence is timed. Additional views extend the
# comparison vertically without counting pauses between poses.
SEQUENCES = {
    "event": ("wisp",),
    "hands_gauge": ("hands_reading",),
    "ward": ("ward_gauge",),
    "shelter": ("shelter_window",),
    "ceiling": ("ceiling_high",),
    "water": ("shore",),
    "transition": ("transition_peak",),
    "wind": ("wind_1", "wind_2"),
    "companion": ("companion_signal", "companion_safe"),
}


def save_scene(client, output, scene):
    if scene not in SEQUENCES:
        shutil.copyfile(client / f"{scene}.png", output / f"{scene}.png")
        return
    from PIL import Image

    names = (scene, *SEQUENCES[scene])
    for index, name in enumerate(names):
        with Image.open(client / f"{name}.png") as image:
            if not index:
                strip = Image.new("RGB", (image.width, image.height * len(names)))
            if image.size != (strip.width, strip.height // len(names)):
                raise RuntimeError(f"Mismatched frames for {scene}")
            strip.paste(image, (0, index * image.height))
    strip.save(output / f"{scene}.png")


def set_phase(check, patterns, pattern="normal", *, warning_seconds=None):
    phase = "warning" if warning_seconds is not None else "whiteout"
    check(f"whitehour phase {phase}", phase)
    if patterns:
        check(f"whitehour pattern {pattern} 0", f"{pattern} · seed 0")
    seconds = warning_seconds if warning_seconds is not None else 510
    check(f"whitehour time {seconds}", f"{seconds}s")


def landscape(check, patterns, shot):
    check("clear Capture", "Removed")
    check("setblock 0 102 0 air", "Changed the block")
    check("setblock 0 70 3 air", "Changed the block")
    check("setblock 3 70 3 air", "Changed the block")
    check("forceload add 49 -16 95 64", "Marked")
    check("execute if loaded 95 69 64", "Test passed", retry=True)
    with check.batch() as place:
        place("fill 51 68 -8 92 69 56 water", "Successfully filled")
        place("fill 69 70 -8 75 70 56 spruce_planks", "Successfully filled")
        for x in (69, 75):
            place(f"fill {x} 71 -8 {x} 71 56 spruce_fence", "Successfully filled")
            for z in range(6, 55, 12):
                place(f"fill {x} 69 {z} {x} 72 {z} stripped_spruce_log", "Successfully filled")
                place(f"setblock {x} 73 {z} lantern", "Changed the block")
    check("time set 17000", "17000")
    set_phase(check, patterns)
    check("tp Capture 72.5 71 0.5 0 5", "Teleported")
    shot("bridge")

    for z in (4, 17, 30):
        check(f"fill 4 70 {z} 4 72 {z} spruce_fence", "Successfully filled")
        check(f"setblock 4 73 {z} lantern", "Changed the block")
    set_phase(check, patterns, "low")
    check("tp Capture 0.5 70 0.5 0 5", "Teleported")
    shot("forest")

    check("whitehour stop", "White Hour · clear")
    check("setblock 4 73 17 air", "Changed the block")
    check("fill 4 70 17 4 72 17 stone_bricks", "Successfully filled")
    check("setblock 4 73 17 whitehour:ward_lantern", "Changed the block")
    check("execute if block 4 73 17 whitehour:ward_lantern[stage=2]", "Test passed", retry=True)
    set_phase(check, patterns, "deep")
    check("tp Capture 0.5 70 2.5 -8 4", "Teleported")
    shot("ward")
    check("item replace entity Capture weapon.mainhand with whitehour:gauge_post", "Replaced")
    shot("ward_gauge")
    check("clear Capture whitehour:gauge_post", "Removed")

    # The camera stays inside. Check the actual server grace period, not
    # just whether the door has a model or the window faces the road.
    check("fill -4 69 -12 4 74 -5 spruce_planks hollow", "Successfully filled")
    check("fill -3 71 -5 1 72 -5 glass", "Successfully filled")
    check("setblock 2 70 -5 spruce_door[half=lower,facing=south]", "Changed the block")
    check("setblock 2 71 -5 spruce_door[half=upper,facing=south]", "Changed the block")
    check("setblock -3 73 -6 lantern[hanging=true]", "Changed the block")
    check("setblock -3 70 -6 barrel", "Changed the block")
    check("setblock -3 71 -6 potted_fern", "Changed the block")
    inside = "tp Capture 0.5 70 -9.5 -7 5"
    check(inside, "Teleported")
    debug = "execute as Capture at @s run whitehour debug"
    check(debug, "sheltered=true", retry=True)
    shot("shelter")
    # Look obliquely through clear glass. A two-block step in the eaves
    # puts both a straight roof edge and its corner across the fog bank.
    check("fill -4 74 -4 4 74 -3 spruce_planks", "Successfully filled")
    check("fill 0 74 -2 4 74 -1 spruce_planks", "Successfully filled")
    check("tp Capture 0.57 70 -6.35 18 1.47", "Teleported")
    shot("shelter_window")
    # Restore the original geometry and pose before starting door grace.
    check("fill -4 74 -4 4 74 -1 air replace spruce_planks", "Successfully filled 28 block")
    check(inside, "Teleported")
    check(debug, "sheltered=true", retry=True)
    check("setblock 2 70 -5 spruce_door[half=lower,facing=south,open=true]", "Changed the block")
    check(debug, "sheltered=false", retry=True)
    shot("breach")

    check("time set 12100", "12100")
    check("setblock 0 94 -14 stone", "Changed the block")
    set_phase(check, patterns)
    check("tp Capture 0.5 95 -13.5 0 18", "Teleported")
    shot("ceiling")
    check("setblock 0 95 -14 stone", "Changed the block")
    check("tp Capture 0.5 96 -13.5 0 18", "Teleported")
    shot("ceiling_high")
    set_phase(check, patterns, "still")
    check("setblock 84 70 11 lily_pad", "Changed the block")
    check("tp Capture 84.5 70.1 11.5 32 10", "Teleported")
    shot("water")
    check("tp Capture 72.5 71 3.5 0 6", "Teleported")
    set_phase(check, patterns, warning_seconds=LATE_WARNING_SECONDS)
    shot("mist_warning")
    shot("transition")
    set_phase(check, patterns)
    shot("transition_peak")
    set_phase(check, patterns, "windy")
    check("tp Capture 72.5 71 8.5 0 4", "Teleported")
    shot("wind_2")


def shore(check, patterns, shot):
    # Build last so the cliff cannot affect the bridge or open-water shots.
    # A six-block overhang leaves open air below a 14-block height jump.
    # At grazing angles a false surface between shelf and water shows up as
    # bright vertical streaks, especially during the warning phase.
    check("fill 76 68 10 76 80 31 stone", "Successfully filled")
    check("fill 76 81 10 82 82 31 stone", "Successfully filled")
    check("fill 76 83 10 82 83 31 grass_block", "Successfully filled")
    check("time set 6000", "6000")
    set_phase(check, patterns, warning_seconds=LATE_WARNING_SECONDS)
    check("tp Capture 84.5 70.1 11.5 0 -8", "Teleported")
    shot("shore")


def companion(directory, runtime, jars, port, check, patterns, shot):
    # This player must be tracked by the server and rendered with a real
    # player nameplate. A mannequin would bypass both checks.
    helper = directory / "walker"
    install(helper, [*jars, BUILD / "benchmark/walker.jar"])
    (helper / "options.txt").write_text(OPTIONS.replace("maxFps:260", "maxFps:10").replace(
        "renderDistance:6", "renderDistance:2"))
    args = [runtime["java"], "-Xmx1500m", "--enable-native-access=ALL-UNNAMED",
            "-Drenderpearl.vulkan.allowcpudevice=true", "-cp", runtime["client"],
            "net.fabricmc.loader.impl.launch.knot.KnotClient", "--gameDir", ".",
            "--assetsDir", runtime["assets"], "--assetIndex", runtime["index"],
            "--username", "Walker", "--uuid", "af30774e86c2437ca979a906b7c8a9db", "--accessToken", "0",
            "--version", runtime["version"], "--width", "320", "--height", "240",
            "--quickPlayMultiplayer", f"127.0.0.1:{port}"]
    check("whitehour stop", "White Hour · clear")
    check("setblock 0 70 3 whitehour:ward_lantern", "Changed the block")
    check("execute if block 0 70 3 whitehour:ward_lantern[stage=2]", "Test passed", retry=True)
    check("setblock 4 73 17 air", "Changed the block")
    log = directory / "walker.log"
    with log.open("wb") as stream:
        process = subprocess.Popen(args, cwd=helper, stdout=stream, stderr=subprocess.STDOUT)
        try:
            check("execute if entity @a[name=Walker]", "Test passed", retry=True, timeout=180)
            check("tp Walker 1.5 70 16.5 180 0", "Teleported")
            check("item replace entity Walker weapon.mainhand with whitehour:ward_lantern", "Replaced")
            # A server-side join can precede the end of the helper's loading screen.
            wait_for(process, helper / "walker.ready")
            check("time set 13500", "13500")
            set_phase(check, patterns)
            check("tp Capture 0.5 70 9.5 0 5", "Teleported")
            check("whitehour inspect 0 70 9", "ward=true")
            check("whitehour inspect 1 70 16", "ward=false")
            shot("companion")
            shot("companion_signal")
            check("whitehour stop", "White Hour · clear")
            check("setblock -2 69 23 stone_bricks", "Changed the block")
            check("setblock -2 70 23 whitehour:ward_lantern", "Changed the block")
            check("execute if block -2 70 23 whitehour:ward_lantern[stage=2]", "Test passed", retry=True)
            set_phase(check, patterns)
            check("whitehour inspect 1 70 16", "ward=true")
            shot("companion_safe")
        except BaseException:
            print(log.read_text(errors="replace")[-3500:])
            raise
        finally:
            process.kill()
            process.wait()


def capture_finds(client, check, shot, *, journal, baseline):
    equip = "item replace entity Capture weapon."
    check(equip + "mainhand with whitehour:lantern_drawing", "Replaced")
    check(equip + "offhand with whitehour:clock_tablet", "Replaced")
    for name in ("discovery_hands", "discovery_items", "discovery_unread", "discovery_known", "discovery_copy"):
        motion.request(client, name=name, last=not journal and name == "discovery_copy")
        shot(name)
        if name == "discovery_known" and not baseline:
            # The tooltip confirms the book update. Check that the server spent the drawing too.
            check("execute unless items entity Capture weapon.mainhand whitehour:lantern_drawing", "Test passed")
    if journal:
        # The lantern recipe was learned from the drawing above. Fill the other two
        # bookmarks only after the unread and known item tooltips are on disk.
        for recipe in ("gauge_post", "mist_clock"):
            check(f"recipe give Capture whitehour:{recipe}", "Unlocked")
        check(equip + "mainhand with whitehour:field_journal", "Replaced")
        for name in ("journal_wisp", "journal_lantern"):
            motion.request(client, name=name, last=name == "journal_lantern")
            shot(name)


def capture(directory, output, runtime, mod, frames, size, *, baseline=False, gpu_timing=False):
    side = "base" if baseline else "head"
    start = last = time.monotonic()

    def elapsed(label):
        nonlocal last
        now = time.monotonic()
        print(f"Capture {side} · {label}: {now - last:.1f}s ({now - start:.1f}s total)", flush=True)
        last = now

    client, world = directory / "client", directory / "server"
    jars = [mod, runtime["api"], runtime["jade"]]
    install(world, jars)
    install(client, [*jars, *runtime["ui"], BUILD / "benchmark/capture.jar"])
    (client / "options.txt").write_text(OPTIONS)
    (client / "config/whitehour").mkdir(parents=True)
    # Keep opt-in readings visible in the clock and lantern comparison frames.
    (client / "config/whitehour/client.json").write_text('{"hints":{"clock":true,"lantern":true}}\n')
    (client / "config/modmenu.json").write_text('{"update_checker":false,"button_update_badge":false}')
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = runtime.get("port", sock.getsockname()[1])
    (world / "eula.txt").write_text("eula=true\n")
    (world / "config/whitehour").mkdir(parents=True)
    # Keep automatic illusions out of long captures. Only the harness triggers cues.
    (world / "config/whitehour/server.json").write_text(json.dumps({
        "preparationSeconds": 0, "disorientationSeconds": 86400, "warningSeconds": 86400,
    }))
    (world / "server.properties").write_text(PROPERTIES + f"server-port={port}\n")
    # Historical baselines such as alpha.2 only have Jade's standard block tooltip.
    # The candidate must always supply its readings, even if its entrypoint is missing.
    with zipfile.ZipFile(mod) as jar:
        patterns = "dev/hekzory/whitehour/MistPattern.class" in jar.namelist()
        hidden_names = not baseline or "dev/hekzory/whitehour/NameVisibility.class" in jar.namelist()
        legacy_hud = baseline and "dev/hekzory/whitehour/client/ReadingHud.class" not in jar.namelist()
        # The candidate must always pass the new scenes. Only pre-discovery baselines skip them.
        finds = not baseline or "dev/hekzory/whitehour/knowledge/Discovery.class" in jar.namelist()
        journal = not baseline or "dev/hekzory/whitehour/journal/JournalScreen.class" in jar.namelist()
        plain = baseline and "jade" not in json.loads(jar.read("fabric.mod.json"))["entrypoints"]
    args = [runtime["java"], "-Xmx3G", "--enable-native-access=ALL-UNNAMED",
            f"-Dcapture.gpu={str(gpu_timing).lower()}",
            f"-Dcapture.plainJade={str(plain).lower()}", f"-Dcapture.baseline={str(baseline).lower()}",
            f"-Dcapture.legacyHud={str(legacy_hud).lower()}",
            f"-Dcapture.hiddenNames={str(hidden_names).lower()}",
            "-Drenderpearl.vulkan.allowcpudevice=true", f"-Dcapture.frames={frames}", f"-Dcapture.port={port}",
            "-cp", runtime["client"], "net.fabricmc.loader.impl.launch.knot.KnotClient",
            "--gameDir", ".", "--assetsDir", runtime["assets"], "--assetIndex", runtime["index"],
            "--username", "Capture", "--uuid", "38501155b20a311e9d4615756d0ea0bf", "--accessToken", "0",
            "--version", runtime["version"], "--userType", "legacy", "--width", str(size), "--height", str(size*9//16)]
    log = directory / "client.log"
    with server(world, runtime["server"], java=runtime["java"]) as check:
        stage(check, patterns)
        elapsed("server and road")
        with log.open("wb") as stream:
            process = subprocess.Popen(args, cwd=client, stdout=stream, stderr=subprocess.STDOUT)
            try:
                wait_for(process, client / "ui.png", 180)
                elapsed("client, menu and settings")
                check("execute if entity @a[name=Capture]", "Test passed", retry=True)
                check("tp Capture 0.5 103 0.5 28 17", "Teleported")
                wait_for(process, client / "fog.png")
                check("tp Capture 0.5 70 0.5 0 5", "Teleported")
                wait_for(process, client / "wisp.png")
                check("tp Capture 0.5 70 0.5 0 13", "Teleported")
                wait_for(process, client / "passerby.png")
                # Turn around only after the client has scheduled the steps behind it.
                wait_for(process, client / "echo-trace.json")
                check("tp Capture 0.5 70 0.5 180 19", "Teleported")
                wait_for(process, client / "echo.png")
                # Stage these after the encounter so ward protection cannot suppress it.
                check("whitehour stop", "White Hour · clear")
                # Remove the lanterns first so breaking their supports drops no items.
                check("fill 4 73 4 4 73 30 air replace lantern", "Successfully filled 3 block")
                check("fill 4 70 4 4 72 30 air replace spruce_fence", "Successfully filled 9 block")
                check("setblock 0 69 3 stone_bricks", "Changed the block")
                check("setblock 0 70 3 whitehour:ward_lantern", "Changed the block")
                check("execute if block 0 70 3 whitehour:ward_lantern[stage=2]", "Test passed", retry=True)
                check("setblock 3 70 3 whitehour:gauge_post", "Changed the block")
                check("tp Capture 3.5 70 0.5 0 20", "Teleported")
                wait_for(process, client / "post_reading.png")
                check("tp Capture 0.5 70 0.5 0 20", "Teleported")
                wait_for(process, client / "lantern_reading.png")
                equip = "item replace entity Capture weapon."
                check(equip + "offhand with whitehour:mist_clock", "Replaced")
                wait_for(process, client / "compact_reading.png")
                check("time set 11000", "11000")
                check("tp Capture 0.5 70 6.5 0 8", "Teleported")
                check(equip + "mainhand with whitehour:ward_lantern", "Replaced")
                check(equip + "offhand with whitehour:gauge_post", "Replaced")
                wait_for(process, client / "hands_gauge.png")
                wait_for(process, client / "hands_reading.png")
                check(equip + "mainhand with whitehour:mist_clock", "Replaced")
                check(equip + "offhand with whitehour:ward_lantern", "Replaced")
                wait_for(process, client / "clock_reading.png")
                # Trigger the real warning while the previous clock reading is still active.
                check("whitehour phase warning", "warning")
                if patterns:
                    check("whitehour pattern normal 0", "normal · seed 0")
                wait_for(process, client / "clock_warning.png", 30)
                wait_for(process, client / "lantern_tooltip.png")
                check("whitehour stop", "White Hour · clear")
                check("tp Capture 0.5 70 11.5 180 -7", "Teleported")
                check(equip + "mainhand with whitehour:ward_lantern", "Replaced")
                wait_for(process, client / "lantern_front.png")
                check(equip + "offhand with whitehour:gauge_post", "Replaced")
                wait_for(process, client / "lantern_side.png")

                def shot(scene):
                    wait_for(process, client / f"{scene}.png")

                elapsed("encounters and instruments")
                landscape(check, patterns, shot)
                elapsed("landscape")
                companion(directory, runtime, jars, port, check, patterns, shot)
                elapsed("companion")
                shore(check, patterns, shot)
                route_start = time.monotonic()

                def motion_shot(scene):
                    nonlocal route_start
                    shot(scene)
                    route, _, step = scene.rpartition("_")
                    if int(step) + 1 == motion.frame_count(route):
                        now = time.monotonic()
                        print(f"Motion {side} · {route} including setup: {now - route_start:.2f}s", flush=True)
                        route_start = now

                motion.capture(client, check, motion_shot, partial(set_phase, check, patterns), last=not finds)
                elapsed("shore and motion")
                if finds:
                    discovery.capture(client, check, shot)
                    capture_finds(client, check, shot, journal=journal, baseline=baseline)
                    elapsed("discovery")
                if process.wait(timeout=45):
                    raise RuntimeError("Client failed at shutdown")
            except BaseException:
                if process.poll() is None:
                    process.kill()
                    process.wait()
                print(log.read_text(errors="replace")[-5500:])
                for crash in sorted((client / "crash-reports").glob("*-client.txt"))[-1:]:
                    # The exception comes before the long mod and graphics inventory.
                    print(crash.read_text(errors="replace").split("-- System Details --")[0][:4500])
                raise
    logs = log.read_text(errors="replace")
    device = re.search(r"Using graphics device: ([^\r\n]+)", logs)
    if "Using graphics backend Vulkan," not in logs or not device:
        raise RuntimeError("Expected Vulkan, refusing to compare a fallback renderer")
    output.mkdir(parents=True, exist_ok=True)
    results = {"renderer": "Vulkan " + device[1], "scenes": {}, "discovery": finds, "journal": journal}
    if finds:
        for name in DISCOVERY_STILLS:
            shutil.copyfile(client / f"{name}.png", output / f"{name}.png")
    if journal:
        for name in JOURNAL_STILLS:
            shutil.copyfile(client / f"{name}.png", output / f"{name}.png")
    for scene in SCENES:
        data = json.loads((client / f"{scene}.json").read_text())
        if len(data["samples"]) != frames:
            raise RuntimeError(f"Incomplete measurement for {scene}")
        results["scenes"][scene] = data["samples"]
        for key in ("renderMs", "terrain"):
            results.setdefault(key, {})[scene] = data[key]
        if gpu_timing:
            for key in ("fogGpuMs", "frameGpuMs"):
                results.setdefault(key, {})[scene] = data[key]
        if scene == "ui":
            results["uiFallback"] = data["fallback"]
        save_scene(client, output, scene)
    for views in UI_STILLS.values():
        for name in views:
            shutil.copyfile(client / f"{name}.png", output / f"{name}.png")
    for route in motion.ROUTES:
        for step in range(motion.frame_count(route)):
            name = f"{route}_{step}.png"
            shutil.copyfile(client / name, output / name)
    shutil.copyfile(client / "echo-trace.json", output / "echo-trace.json")
    (output / "metrics.json").write_text(json.dumps(results, indent=2))
    elapsed("shutdown and export")


def environment():
    config = json.loads((BUILD / "benchmark/runtime.json").read_text())
    head, config["api"], config["server"] = (BUILD / "smoke-runtime.txt").read_text().splitlines()
    config["java"] = str(Path(os.environ["JAVA_HOME"]) / "bin/java") if "JAVA_HOME" in os.environ else "java"
    return head, config


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base", type=Path)
    parser.add_argument("--frames", type=int, default=100)
    parser.add_argument("--gpu-timing", action="store_true", help="Record Vulkan frame and fog timings in metrics.json")
    parser.add_argument("--width", type=int, default=960)
    args = parser.parse_args()
    if args.frames < 1:
        parser.error("--frames must be a positive integer")
    if os.environ.get("MINECRAFT_EULA") != "true":
        parser.error("Set MINECRAFT_EULA=true only if you accept https://aka.ms/MinecraftEULA")
    head, runtime = environment()
    for side, mod in (("base", args.base), ("head", head)):
        with tempfile.TemporaryDirectory(prefix="capture-") as work:
            capture(Path(work), BUILD / "comparison" / side, runtime, mod, args.frames, args.width,
                    baseline=side == "base", gpu_timing=args.gpu_timing)


if __name__ == "__main__":
    main()
