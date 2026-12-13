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
from pathlib import Path

from report import SCENES
from smoke import ROOT, server

BUILD = ROOT / "build"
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


def stage(check):
    check("forceload add -48 -16 48 64", "Marked")
    check("execute if loaded 48 69 64", "Test passed", retry=True)
    check("gamerule minecraft:advance_time false", "false")
    check("gamerule minecraft:random_tick_speed 0", "0")
    check("gamerule minecraft:spawn_mobs false", "false")
    check("time set 12600", "12600")
    check("weather clear", "clear")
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
    check("whitehour phase whiteout", "whiteout")
    check("whitehour time 510", "510s")


def wait_for(client, marker, seconds=180):
    deadline = time.monotonic() + seconds
    while not marker.is_file():
        if client.poll() is not None or time.monotonic() > deadline:
            raise RuntimeError(f"Capture failed waiting for {marker.name}")
        time.sleep(0.2)


def install(directory, jars):
    (directory / "mods").mkdir(parents=True)
    for jar in jars:
        shutil.copyfile(jar, directory / "mods" / Path(jar).name)


def capture(directory, output, runtime, mod, frames, size, *, baseline=False):
    client, world = directory / "client", directory / "server"
    jars = [mod, runtime["api"], runtime["jade"]]
    install(world, jars)
    install(client, [*jars, *runtime["ui"], BUILD / "benchmark/capture.jar"])
    (client / "options.txt").write_text(OPTIONS)
    (client / "config").mkdir()
    (client / "config/modmenu.json").write_text('{"update_checker":false,"button_update_badge":false}')
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = runtime.get("port", sock.getsockname()[1])
    (world / "eula.txt").write_text("eula=true\n")
    (world / "config/whitehour").mkdir(parents=True)
    # Keep automatic illusions out of long captures. Only the harness triggers cues.
    (world / "config/whitehour/server.json").write_text('{"preparationSeconds":0,"disorientationSeconds":86400}')
    (world / "server.properties").write_text(PROPERTIES + f"server-port={port}\n")
    # Historical baselines such as alpha.2 only have Jade's standard block tooltip.
    # The candidate must always supply its readings, even if its entrypoint is missing.
    with zipfile.ZipFile(mod) as jar:
        plain = baseline and "jade" not in json.loads(jar.read("fabric.mod.json"))["entrypoints"]
    args = [runtime["java"], "-Xmx3G", "--enable-native-access=ALL-UNNAMED",
            f"-Dcapture.plainJade={str(plain).lower()}", f"-Dcapture.baseline={str(baseline).lower()}",
            "-Drenderpearl.vulkan.allowcpudevice=true", f"-Dcapture.frames={frames}", f"-Dcapture.port={port}",
            "-cp", runtime["client"], "net.fabricmc.loader.impl.launch.knot.KnotClient",
            "--gameDir", ".", "--assetsDir", runtime["assets"], "--assetIndex", runtime["index"],
            "--username", "Capture", "--uuid", "38501155b20a311e9d4615756d0ea0bf", "--accessToken", "0",
            "--version", runtime["version"], "--userType", "legacy", "--width", str(size), "--height", str(size*9//16)]
    log = directory / "client.log"
    with server(world, runtime["server"], java=runtime["java"]) as check:
        stage(check)
        with log.open("wb") as stream:
            process = subprocess.Popen(args, cwd=client, stdout=stream, stderr=subprocess.STDOUT)
            try:
                wait_for(process, client / "ui.png", 180)
                check("execute if entity @a[name=Capture]", "Test passed", retry=True)
                check("tp Capture 0.5 103 0.5 28 17", "Teleported")
                wait_for(process, client / "fog.png")
                check("tp Capture 0.5 70 0.5 0 5", "Teleported")
                wait_for(process, client / "event.png")
                check("tp Capture 0.5 70 0.5 0 13", "Teleported")
                wait_for(process, client / "passerby.png")
                # Turn around only after the client has scheduled the steps behind it.
                wait_for(process, client / "echo-trace.json")
                check("tp Capture 0.5 70 0.5 180 19", "Teleported")
                wait_for(process, client / "echo.png")
                # Stage these after the encounter so ward protection cannot suppress it.
                check("whitehour stop", "White Hour · clear")
                # Vanilla lantern textures animate independently of the frozen world clock.
                # Remove the lanterns first so breaking their supports drops no items.
                check("fill 4 73 4 4 73 30 air replace lantern", "Successfully filled 3 block")
                check("fill 4 70 4 4 72 30 air replace spruce_fence", "Successfully filled 9 block")
                check("setblock 0 69 3 stone_bricks", "Changed the block")
                check("setblock 0 70 3 whitehour:ward_lantern", "Changed the block")
                check("execute if block 0 70 3 whitehour:ward_lantern[stage=2]", "Test passed", retry=True)
                check("setblock 3 70 3 whitehour:gauge_post", "Changed the block")
                check("tp Capture 3.5 70 0.5 0 20", "Teleported")
                wait_for(process, client / "jade_gauge.png")
                check("tp Capture 0.5 70 0.5 0 20", "Teleported")
                wait_for(process, client / "jade_lantern.png")
                check("time set 11000", "11000")
                check("tp Capture 0.5 70 6.5 0 8", "Teleported")
                equip = "item replace entity Capture weapon."
                check(equip + "mainhand with whitehour:ward_lantern", "Replaced")
                check(equip + "offhand with whitehour:gauge_post", "Replaced")
                wait_for(process, client / "hands_gauge.png")
                check(equip + "mainhand with whitehour:mist_clock", "Replaced")
                check(equip + "offhand with whitehour:ward_lantern", "Replaced")
                wait_for(process, client / "hands_clock.png")
                check("tp Capture 0.5 70 11.5 180 -7", "Teleported")
                check(equip + "mainhand with whitehour:ward_lantern", "Replaced")
                wait_for(process, client / "lantern_front.png")
                check(equip + "offhand with whitehour:gauge_post", "Replaced")
                wait_for(process, client / "lantern_side.png")
                if process.wait(timeout=45):
                    raise RuntimeError("Client failed at shutdown")
            except BaseException:
                if process.poll() is None:
                    process.kill()
                    process.wait()
                print(log.read_text(errors="replace")[-5500:])
                raise
    logs = log.read_text(errors="replace")
    device = re.search(r"Using graphics device: ([^\r\n]+)", logs)
    if "Using graphics backend Vulkan," not in logs or not device:
        raise RuntimeError("Expected Vulkan, refusing to compare a fallback renderer")
    output.mkdir(parents=True, exist_ok=True)
    results = {"renderer": "Vulkan " + device[1], "scenes": {}}
    for scene in SCENES:
        data = json.loads((client / f"{scene}.json").read_text())
        if len(data["samples"]) != frames:
            raise RuntimeError(f"Incomplete measurement for {scene}")
        results["scenes"][scene] = data["samples"]
        if scene == "ui":
            results["uiFallback"] = data["fallback"]
        shutil.copyfile(client / f"{scene}.png", output / f"{scene}.png")
    shutil.copyfile(client / "echo-trace.json", output / "echo-trace.json")
    (output / "metrics.json").write_text(json.dumps(results, indent=2))


def environment():
    config = json.loads((BUILD / "benchmark/runtime.json").read_text())
    head, config["api"], config["server"] = (BUILD / "smoke-runtime.txt").read_text().splitlines()
    config["java"] = str(Path(os.environ["JAVA_HOME"]) / "bin/java") if "JAVA_HOME" in os.environ else "java"
    return head, config


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base", type=Path)
    parser.add_argument("--frames", type=int, default=100)
    parser.add_argument("--width", type=int, default=960)
    args = parser.parse_args()
    if os.environ.get("MINECRAFT_EULA") != "true":
        parser.error("Set MINECRAFT_EULA=true only if you accept https://aka.ms/MinecraftEULA")
    head, runtime = environment()
    for side, mod in (("base", args.base), ("head", head)):
        with tempfile.TemporaryDirectory(prefix="capture-") as work:
            capture(Path(work), BUILD / "comparison" / side, runtime, mod, args.frames, args.width,
                    baseline=side == "base")


if __name__ == "__main__":
    main()
