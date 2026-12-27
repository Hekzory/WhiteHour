#!/usr/bin/env python3
"""Boot the built JAR twice with Fabric API in a disposable, loopback-only world."""

import os
import queue
import shutil
import subprocess
import tempfile
import threading
import time
from contextlib import contextmanager
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PROPERTIES = """\
server-ip=127.0.0.1
server-port=0
online-mode=false
white-list=true
level-type=minecraft:flat
generator-settings={"layers":[{"block":"minecraft:bedrock","height":1}],"biome":"minecraft:plains"}
generate-structures=false
pause-when-empty-seconds=-1
view-distance=4
simulation-distance=3
"""


class Commands:
    def __init__(self, stdin, wait):
        self.stdin = stdin
        self.wait = wait
        self.sequence = 0

    def _send(self, command):
        # A distinct marker bounds each result even if the command prints nothing.
        self.sequence += 1
        marker = f"WHITEHOUR_CHECK_END_{self.sequence}_"
        self.stdin.write(f"{command}\nsay {marker}\n")
        return marker

    def __call__(self, command, expected, *, retry=False, timeout=30):
        deadline = time.monotonic() + timeout
        print(f"> {command}", flush=True)
        while True:
            marker = self._send(command)
            self.stdin.flush()
            result = self.wait(marker, 30)
            if expected in result:
                return
            if not retry or time.monotonic() >= deadline:
                raise AssertionError(f"{command!r} expected {expected!r}, received {result!r}")
            time.sleep(0.1)

    @contextmanager
    def batch(self):
        """Pipeline static setup commands. Keep retries and readiness checks outside."""
        pending = []

        def flush():
            self.stdin.flush()
            for command, expected, marker in pending:
                result = self.wait(marker, 30)
                if expected not in result:
                    raise AssertionError(f"{command!r} expected {expected!r}, received {result!r}")
            pending.clear()

        def enqueue(command, expected):
            print(f"> {command}", flush=True)
            pending.append((command, expected, self._send(command)))
            if len(pending) == 16:
                flush()

        yield enqueue
        if pending:
            flush()


@contextmanager
def server(directory, classpath, *, java=None):
    java = java or (str(Path(os.environ["JAVA_HOME"]) / "bin/java") if "JAVA_HOME" in os.environ else "java")
    args = [java, "-Xmx1G", "--enable-native-access=ALL-UNNAMED", "-cp", classpath,
            "net.fabricmc.loader.impl.launch.knot.KnotServer", "nogui"]
    process = subprocess.Popen(args, cwd=directory, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                               stderr=subprocess.STDOUT, text=True, encoding="utf-8")
    lines = queue.Queue()

    def drain():
        for line in process.stdout:
            if "WHITEHOUR_CHECK_END" not in line:
                print(line, end="", flush=True)
            lines.put(line)
        lines.put(None)

    def wait(marker, timeout):
        deadline = time.monotonic() + timeout
        output = []
        while True:
            try:
                line = lines.get(timeout=max(0, deadline - time.monotonic()))
            except queue.Empty:
                raise TimeoutError(f"Server did not reach {marker!r}") from None
            if line is None:
                if marker is None:
                    return
                raise RuntimeError(f"Server exited before {marker!r}")
            if "/ERROR]" in line or "/FATAL]" in line:
                raise RuntimeError(line.strip())
            if marker is not None and marker in line:
                return "".join(output)
            output.append(line)

    threading.Thread(target=drain, daemon=True).start()
    try:
        wait("Done (", 180)
        yield Commands(process.stdin, wait)
        process.stdin.write("stop\n")
        process.stdin.flush()
        wait(None, 90)
        if process.wait(timeout=10):
            raise RuntimeError(f"Server exited with {process.returncode}")
    finally:
        if process.poll() is None:
            process.kill()
            process.wait()


def exercise(directory, classpath):
    with server(directory, classpath) as check:
        check("whitehour status", "White Hour · clear")
        settings = directory / "config/whitehour/server.json"
        settings.write_text('{"visibilityBlocks": 97}\n', encoding="utf-8")
        check("whitehour reload", "visibilityBlocks must be in 12..96")
        settings.write_text('{"preparationSeconds": 0, "visibilityBlocks": 30}\n', encoding="utf-8")
        check("whitehour reload", "White Hour · clear")
        check("forceload add 8 8", "Marked chunk")
        check("execute if loaded 8 70 8", "Test passed", retry=True)
        # Exercise actual template placement and block registration in the loaded chunk.
        sites = [
            ("outpost", "lantern", 7, 2, 5),
            ("niche", "lantern", 3, 2, 3),
            ("marks", "gauge", 4, 2, 6),
            ("mosaic", "clock", 4, 2, 4),
        ]
        for village in ("plains", "snowy", "taiga", "desert", "savanna"):
            sites.append((f"workshop/{village}", "lantern", 3, 1, 3))
        with check.batch() as enqueue:
            for index, (site, instrument, x, y, z) in enumerate(sites):
                floor = 120 + 12 * index
                enqueue(f"place template whitehour:{site} 0 {floor} 0", "Loaded template")
                enqueue(f"execute if block {x} {floor + y} {z} whitehour:{instrument}_inscription", "Test passed")
        check("setblock 4 69 4 stone_bricks", "Changed the block")
        check("setblock 4 70 4 whitehour:ward_lantern", "Changed the block")
        check("execute if block 4 70 4 whitehour:ward_lantern[stage=2]", "Test passed", retry=True)
        check("whitehour inspect 6 70 4", "ward=true")
        check("setblock 5 70 4 stone", "Changed the block")
        check("whitehour inspect 6 70 4", "ward=false")
        check("setblock 5 70 4 glass", "Changed the block")
        check("whitehour inspect 6 70 4", "ward=true")
        check("setblock 5 70 4 tinted_glass", "Changed the block")
        check("whitehour inspect 6 70 4", "ward=false")
        check("setblock 5 70 4 oak_trapdoor[facing=west,open=true]", "Changed the block")
        check("whitehour inspect 6 70 4", "ward=false")
        check("setblock 5 70 4 oak_trapdoor[facing=west,open=false]", "Changed the block")
        check("whitehour inspect 6 70 4", "ward=true")

        # Existing charged and newly placed lamps must follow dimension changes without a chunk reload.
        settings.write_text('{"preparationSeconds": 0, "dimensions": []}\n', encoding="utf-8")
        check("whitehour reload", "White Hour · clear")
        check("execute if block 4 70 4 whitehour:ward_lantern[stage=0]", "Test passed", retry=True)
        check("setblock 6 69 4 stone_bricks", "Changed the block")
        check("setblock 6 70 4 whitehour:ward_lantern", "Changed the block")
        settings.write_text('{"preparationSeconds": 0, "visibilityBlocks": 30}\n', encoding="utf-8")
        check("whitehour reload", "White Hour · clear")
        for x in (4, 6):
            check(f"execute if block {x} 70 4 whitehour:ward_lantern[stage=2]", "Test passed", retry=True)
        check("setblock 6 70 4 air", "Changed the block")

        # A second field above the range of the standing lantern.
        check("setblock 4 85 4 chiseled_stone_bricks", "Changed the block")
        check("setblock 4 84 4 whitehour:ward_lantern[hanging=true]", "Changed the block")
        check("execute if block 4 84 4 whitehour:ward_lantern[hanging=true,stage=2]", "Test passed", retry=True)
        check("whitehour inspect 6 84 4", "ward=true")

        check("fill 8 68 8 12 72 12 glass hollow", "Successfully filled")
        check("whitehour inspect 10 70 10", "shelter=true")
        check("setblock 8 70 10 air", "Changed the block")
        check("whitehour inspect 10 70 10", "shelter=false")
        check("whitehour phase whiteout", "White Hour · whiteout")
        check("whitehour pattern windy 65535", "windy · seed 65535")
        # A longer wave keeps its deadline when the next wave's configured duration shrinks.
        check("whitehour time 800", "whiteout · 800s")
        settings.write_text('{"preparationSeconds": 0, "whiteoutSeconds": 600}\n', encoding="utf-8")
        check("whitehour reload", "whiteout · 800s")

    # Changing the default mist line must not move existing settlements into fog.
    (directory / "config/whitehour/server.json").write_text(
        '{"preparationSeconds": 0, "ceiling": 110, "whiteoutSeconds": 300}\n', encoding="utf-8"
    )
    with server(directory, classpath) as check:
        check("whitehour status", "whiteout · 800s · Y 96 · windy · seed 65535")
        check("execute if loaded 4 70 4", "Test passed", retry=True)
        check("whitehour inspect 6 70 4", "ward=true", retry=True)
        check("whitehour inspect 6 84 4", "ward=true", retry=True)
        # A brick base below a hanging light cannot power a decorative chain.
        check("setblock 4 83 4 stone_bricks", "Changed the block")
        check("setblock 4 85 4 iron_chain[axis=y]", "Changed the block")
        check("execute if block 4 84 4 whitehour:ward_lantern[hanging=true,stage=0]", "Test passed")
        check("whitehour inspect 6 84 4", "ward=false")
        check("setblock 4 85 4 chiseled_deepslate", "Changed the block")
        check("execute if block 4 84 4 whitehour:ward_lantern[hanging=true,stage=1]", "Test passed")
        check("whitehour inspect 6 84 4", "ward=false")
        check("setblock 4 85 4 air", "Changed the block")
        check("execute if block 4 84 4 air", "Test passed")
        check("setblock 4 69 4 stone", "Changed the block")
        check("execute if block 4 70 4 whitehour:ward_lantern[stage=0]", "Test passed")
        check("whitehour inspect 6 70 4", "ward=false")
        check("setblock 4 69 4 stone_bricks", "Changed the block")
        check("execute if block 4 70 4 whitehour:ward_lantern[stage=1]", "Test passed")
        check("whitehour inspect 6 70 4", "ward=false")
        check("whitehour status", "whiteout · 800s")


def main():
    if os.environ.get("MINECRAFT_EULA") != "true":
        raise SystemExit("Set MINECRAFT_EULA=true only if you accept https://aka.ms/MinecraftEULA")
    subprocess.run(["./gradlew", "--no-daemon", "smokeRuntime"], cwd=ROOT, timeout=360, check=True)
    mod, api, classpath = (ROOT / "build/smoke-runtime.txt").read_text(encoding="utf-8").splitlines()
    with tempfile.TemporaryDirectory(prefix="whitehour-") as temp:
        path = Path(temp)
        (path / "mods").mkdir()
        for jar in (mod, api):
            shutil.copyfile(jar, path / "mods" / Path(jar).name)
        (path / "eula.txt").write_text("eula=true\n", encoding="utf-8")
        (path / "server.properties").write_text(PROPERTIES, encoding="utf-8")
        config = path / "config/whitehour"
        config.mkdir(parents=True)
        # No players join, so the clear-weather counter never advances.
        (config / "server.json").write_text('{"preparationSeconds": 0}\n', encoding="utf-8")
        exercise(path, classpath)
    print("White Hour dedicated server checks passed")


if __name__ == "__main__":
    main()
