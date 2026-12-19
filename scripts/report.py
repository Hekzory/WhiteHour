"""Compare the frame times and visible pixels of matching Minecraft scenes."""

import json
import math
import os
import re
import statistics
import sys
from html import escape
from pathlib import Path

SCENES = {
    "menu": "Main menu", "ui": "Settings", "fog": "Fog", "event": "Event",
    "jade_gauge": "Jade · Mist Gauge", "jade_lantern": "Jade · Ward Lantern",
    "hands_gauge": "First person · Lantern and gauge", "hands_clock": "First person · Clock and lantern",
    "lantern_front": "Third person · Two lanterns", "lantern_side": "Third person · Three-quarter view",
    "passerby": "Illusion · Unseen passerby", "echo": "Illusion · Footstep echo",
    "bridge": "Night bridge", "forest": "Woodland lanterns", "ward": "Ward boundary · Empty hand and Mist Gauge",
    "shelter": "Shelter · Closed door", "breach": "Shelter · Open door after grace",
    "companion": "Companion · Exposed and protected", "ceiling": "Mist ceiling · Y 95 and 96",
    "water": "Waterfront · Open water and cliff overhang", "transition": "Warning and whiteout",
    "wind": "Wind · Three moments",
}


def timings(samples):
    if not isinstance(samples, list) or not samples or not all(
        type(value) in (float, int) and 0 < value < 60_000 for value in samples
    ):
        raise ValueError("Expected positive, finite frame times in milliseconds")
    ordered = sorted(samples)
    return statistics.median(ordered), ordered[math.ceil(0.95 * len(ordered)) - 1]


def echo_timeline(path, width):
    """Draw the measured cue queue below the screenshot, outside the pixel count."""
    from PIL import Image, ImageDraw, ImageFont

    trace = json.loads(path.read_text())
    materials = {"minecraft:block.wood.step": ("Wood", "#f0bf80"),
                 "minecraft:block.gravel.step": ("Gravel", "#a9cedb")}
    panel = Image.new("RGB", (width, width // 5), "#17292e")
    draw = ImageDraw.Draw(panel)
    font = ImageFont.load_default(size=max(5, width // 31))
    for row, (key, title) in enumerate((("input", "Walk"), ("echo", "Echo"))):
        y = int(width * (0.05 + row * 0.1))
        draw.text((width * 0.02, y), title, fill="#ecf1e9", font=font, anchor="lm")
        for beat in trace[key]:
            tick = beat["tick"]
            material, color = materials[beat["sound"]]
            x = int(width * (0.2 + tick * 0.025))
            draw.rounded_rectangle((x - width * 0.073, y - width * 0.04, x + width * 0.073, y + width * 0.04),
                                   radius=width // 110, fill=color)
            draw.text((x, y - width * 0.017), material, fill="#122027", font=font, anchor="mm")
            draw.text((x, y + width * 0.019), str(tick), fill="#122027", font=font, anchor="mm")
    return panel, len(trace["echo"])


def pixels(base, head, output):
    """Count all visible RGB differences at native resolution. Amplify only the preview."""
    from PIL import Image, ImageChops, ImageDraw, ImageFont

    with Image.open(base, formats=["PNG"]) as before, Image.open(head, formats=["PNG"]) as after:
        if before.size != after.size:
            raise ValueError(f"{base.name} has different dimensions across builds")
        width, height = before.size
        left, right = before.convert("RGB"), after.convert("RGB")
    red, green, blue = ImageChops.difference(left, right).split()
    delta = ImageChops.lighter(red, ImageChops.lighter(green, blue))
    changed = width * height - delta.histogram()[0]
    heat = Image.merge("RGB", (
        delta.point(lambda v: min(255, v * 8)),
        delta.point(lambda v: min(255, v * 3)),
        delta.point(lambda v: v),
    ))
    total = width * height
    if base.stem.startswith("jade_"):
        # GUI scale 2 holds the tooltip at the top centre even in a 1080p run.
        # Zoom the preview only. Keep the originals and count the full frame.
        width, height = min(width, 480), min(height, 144)
        x = (left.width - width) // 2
        left, right, heat = (panel.crop((x, 0, x + width, height)) for panel in (left, right, heat))
    margin = max(4, width // 125)
    bar = max(22, width // 20)
    font = ImageFont.load_default(size=bar // 2)
    timeline = base.stem == "echo"
    extra = width // 5 if timeline else 0
    strip = Image.new("RGB", (width * 3 + margin * 4, height + bar + margin + extra), "#101c22")
    draw = ImageDraw.Draw(strip)
    for index, (caption, panel) in enumerate((
        ("Before", left), ("After", right), ("Pixel difference", heat),
    )):
        x = margin + (width + margin) * index
        draw.text((x, bar // 2), caption, fill="#dbeddc", font=font, anchor="lm")
        strip.paste(panel, (x, bar))
    if timeline:
        counts = []
        for index, frame in enumerate((base, head)):
            panel, count = echo_timeline(frame.with_name("echo-trace.json"), width)
            counts.append(count)
            strip.paste(panel, (margin + index * (width + margin), bar + height))
        x = margin * 3 + 2 * width + width // 2
        y = bar + height + extra // 2
        label = f"Queued steps   {counts[0]} before, {counts[1]} after\nTiming in game ticks"
        draw.multiline_text((x, y), label, fill="#dbeddc", font=ImageFont.load_default(size=width // 27),
                            spacing=margin, anchor="mm", align="center")
    strip.save(output)
    return changed, total


def load_metrics(folder):
    builds = []
    for side in ("base", "head"):
        raw = json.loads((folder / side / "metrics.json").read_text())
        if set(raw["scenes"]) != set(SCENES):
            raise ValueError(f"{side} must capture every comparison scene")
        renderer = raw["renderer"]
        if not isinstance(renderer, str) or not re.fullmatch(r"[a-zA-Z0-9., /_():+-]{1,160}", renderer):
            raise ValueError(f"Invalid {side} renderer")
        if type(raw.get("uiFallback", False)) is not bool:
            raise ValueError("uiFallback must be a boolean")
        builds.append(raw)
    if builds[0]["renderer"] != builds[1]["renderer"]:
        raise ValueError("Both builds must use the same renderer")
    return builds


def rows(folder, changes):
    base, head = load_metrics(folder)
    output = []
    for scene, name in SCENES.items():
        before, after = (build["scenes"][scene] for build in (base, head))
        left, right = timings(before), timings(after)
        changed, total = changes[scene]
        if type(changed) is not int or type(total) is not int or not (0 <= changed <= total and 0 < total <= 100_000_000):
            raise ValueError(f"Invalid pixel counts for {scene}")
        fallback = scene == "ui" and any(build.get("uiFallback") for build in (base, head))

        def compare(a, b, fallback=fallback):
            delta = "n/a" if fallback else f"{100 * (b / a - 1):+.1f}%"
            return f"{a:.2f} → {b:.2f}", delta

        output.append((
            name + ("*" if fallback else ""),
            f"{len(before)} → {len(after)}",
            *compare(left[0], right[0]),
            *compare(left[1], right[1]),
            f"{changed:,} ({changed / total:.2%})",
        ))
    return base["renderer"], output


HEADINGS = ("Scene", "Frames", "Median (ms)", "Δ", "p95 (ms)", "Δ", "Changed pixels")
NOTES = (
    "Lower frame times are better. p95 uses the nearest rank. "
    "The pixel count includes any RGB change in the full frame. Black means identical and brighter colors "
    "show larger changes. Jade previews zoom in on the tooltip. "
    "The echo preview adds a timeline of the input and queued steps below the game frame. "
    "Frame times and pixel counts exclude this chart. "
    "Read stacked views from top to bottom. Only the first view is timed. The observer equips the Mist Gauge, "
    "the companion gains ward protection, "
    "the lookout rises one block, the warning becomes a whiteout and the wind advances in three steps."
)
FALLBACK = "* Mod Menu's mod list replaces missing White Hour settings. Timing deltas are omitted for this scene."


def summary(folder):
    """Build Markdown from typed data, including in the privileged publisher."""
    changes = json.loads((folder / "report" / "changes.json").read_text())
    renderer, data = rows(folder, changes)
    base, head = (os.environ[key] for key in ("BASE_SHA", "HEAD_SHA"))
    if not all(re.fullmatch(r"[0-9a-f]{7,40}", ref) for ref in (base, head)):
        raise ValueError("Expected hexadecimal base and head commit IDs")
    caption = f"Base {base[:8]} → PR {head[:8]} · {renderer}"
    notes = [NOTES]
    if any(row[0].endswith("*") for row in data):
        notes.append(FALLBACK)
    return caption, data, notes


def markdown(caption, data, notes):
    lines = ["## White Hour · Frame comparison", "", caption, ""]
    for row in (HEADINGS, ["---"] + ["---:"] * (len(HEADINGS) - 1), *data):
        lines.append("| " + " | ".join(row) + " |")
    return "\n".join(lines) + "\n\n" + "\n\n".join(notes) + "\n"


def gallery(caption, data, notes):
    html = ["""<!doctype html>
<html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>White Hour · Frame comparison</title>
<style>
body{background:#101c22;color:#e3eceb;font:16px/1.5 system-ui;margin:3vw auto;width:min(94vw,1500px)}
h1,h2{font-weight:550;letter-spacing:-.03em}p{color:#b4ccc5}div{overflow:auto}
table{width:100%;border-collapse:collapse;font-variant-numeric:tabular-nums;white-space:nowrap}
td,th{padding:.75em;text-align:right;border-bottom:1px solid #3c5157}td:first-child,th:first-child{text-align:left}
a{color:#c3efbd}img{width:100%;display:block}section{margin-block:3rem}
</style><h1>White Hour · Frame comparison</h1>""", f"<p>{escape(caption)}</p>", "<div><table>"]
    for row, tag in [(HEADINGS, "th"), *((values, "td") for values in data)]:
        html.append("<tr>" + "".join(f"<{tag}>{escape(val)}</{tag}>" for val in row) + "</tr>")
    html.append("</table></div>")
    html.extend(f"<p>{escape(note)}</p>" for note in notes)
    for scene, name in SCENES.items():
        html.append(f'<section id="{scene}"><h2>{name}</h2><a href="{scene}.png">'
                    f'<img src="{scene}.png" alt="{name} before, after and pixel difference"></a></section>')
    return "\n".join(html) + "\n</html>\n"


def generate(folder):
    output = folder / "report"
    output.mkdir(exist_ok=True)
    changes = {}
    for scene in SCENES:
        filename = f"{scene}.png"
        changes[scene] = pixels(folder / "base" / filename, folder / "head" / filename, output / filename)
    (output / "changes.json").write_text(json.dumps(changes))
    report = summary(folder)
    (output / "report.md").write_text(markdown(*report))
    (output / "index.html").write_text(gallery(*report))


if __name__ == "__main__":
    generate(Path(sys.argv[1]))
