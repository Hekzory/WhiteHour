"""Compare the frame times and visible pixels of matching Minecraft scenes."""

import json
import math
import os
import re
import statistics
import sys
from concurrent.futures import ThreadPoolExecutor
from html import escape
from pathlib import Path
from typing import NamedTuple

SCENES = {
    "menu": "Main menu", "ui": "Settings", "fog": "Fog", "event": "Illusion · Roadside figure and wandering light",
    "jade_gauge": "Jade · Mist Gauge", "jade_lantern": "Jade · Ward Lantern",
    "hands_gauge": "First person · Lantern and gauge", "hands_clock": "First person · Clock and lantern",
    "lantern_front": "Third person · Two lanterns", "lantern_side": "Third person · Three-quarter view",
    "passerby": "Illusion · Unseen passerby", "echo": "Illusion · Footstep echo",
    "bridge": "Night bridge", "forest": "Woodland lanterns", "ward": "Ward boundary · Empty hand and Mist Gauge",
    "shelter": "Shelter · Closed door and window under stepped eaves", "breach": "Shelter · Open door after grace",
    "companion": "Companion · Exposed, signalling and protected", "ceiling": "Mist ceiling · Y 95 and 96",
    "water": "Waterfront · Open water and cliff overhang", "transition": "Warning and whiteout",
    "wind": "Wind · Three moments",
}

# Extra untimed views share their parent scene's sheet and pixel counts.
UI_STILLS = {
    "hands_clock": {"clock_reading": "Clock reading", "clock_warning": "Clock warning",
                    "compact_reading": "Offhand clock and Jade"},
    "hands_gauge": {"post_reading": "Mist Gauge reading"},
    "ward": {"lantern_reading": "Ward Lantern reading"},
    "ui": {"clock_tooltip": "Clock tooltip", "gauge_tooltip": "Mist Gauge tooltip",
           "lantern_tooltip": "Ward Lantern tooltip"},
    "transition": {"mist_warning": "Mist warning"},
}
# These views have no frame samples. Keep their pixel counts separate from the timed scenes.
DISCOVERY_STILLS = {
    "workshop_plains": "Lantern workshop in a plains village",
    "workshop_taiga": "Lantern workshop in a taiga village",
    "workshop_desert": "Lantern workshop in a desert village",
    "workshop_savanna": "Lantern workshop in a savanna village",
    "workshop_snowy": "Lantern workshop in a snowy village",
    "workshop_inside": "Inside the lantern workshop",
    "outpost": "Lantern outpost", "niche": "Lantern niche",
    "marks": "Gauge markings", "mosaic": "Clock mosaic",
    "discovery_items": "Drawings, tablets and inscriptions",
    "discovery_hands": "Drawing and tablet in hand",
    "discovery_unread": "Lantern drawing before reading",
    "discovery_known": "Lantern tablet after learning the recipe",
    "discovery_copy": "Copying an inscription",
}
# Keep the same attachment names for the PR publisher running on the base revision.
DISCOVERY_SHEETS = {
    "lantern_front": ("workshop_plains", "workshop_taiga", "workshop_desert"),
    "lantern_side": ("workshop_savanna", "workshop_snowy", "workshop_inside"),
    "ward": ("outpost", "niche", "discovery_copy"),
    "hands_clock": ("marks", "mosaic", "discovery_hands"),
    "ui": ("discovery_items", "discovery_unread", "discovery_known"),
}
JOURNAL_STILLS = {
    "journal_lantern": "Field Journal · Ward Lantern",
    "journal_wisp": "Field Journal · A green light",
}


class StillGroup(NamedTuple):
    title: str
    views: dict[str, str]
    sheets: dict[str, tuple[str, ...]]


STILL_GROUPS = {
    "discovery": StillGroup("Discovery", DISCOVERY_STILLS, DISCOVERY_SHEETS),
    "journal": StillGroup("Field Journal", JOURNAL_STILLS, {"menu": tuple(JOURNAL_STILLS)}),
}
ATTACHMENT_LIMIT = 10 * 1024 * 1024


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


def compare_images(base, head):
    """Count all visible RGB differences at native resolution. Amplify only the preview."""
    from PIL import Image, ImageChops

    # Identical captures need one decode for the preview and no channel arithmetic.
    if base.stat().st_size == head.stat().st_size and base.read_bytes() == head.read_bytes():
        with Image.open(base, formats=["PNG"]) as before:
            left = before.convert("RGB")
        return (left, left, Image.new("RGB", left.size)), 0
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
        delta,
    ))
    return (left, right, heat), changed


def pixels(base, head, title=None, diff=None):
    (left, right, heat), changed = compare_images(base, head)
    width, height = left.size
    total = width * height
    if diff:
        heat.save(diff)
    if base.stem.startswith("jade_"):
        # GUI scale 2 holds the tooltip at the top centre even in a 1080p run.
        # Zoom the preview only. Keep the originals and count the full frame.
        width, height = min(width, 480), min(height, 144)
        x = (left.width - width) // 2
        left, right, heat = (panel.crop((x, 0, x + width, height)) for panel in (left, right, heat))
    captions = (f"{title} / Before" if title else "Before", "After", "Pixel difference")
    timeline = (base, head) if base.stem == "echo" else ()
    return labelled_strip(captions, (left, right, heat), timeline), changed, total


def labelled_strip(captions, panels, timeline=()):
    from PIL import Image, ImageDraw, ImageFont

    width, height = panels[0].size
    margin = max(4, width // 125)
    bar = max(22, width // 20)
    font = ImageFont.load_default(size=bar // 2)
    extra = width // 5 if timeline else 0
    strip = Image.new("RGB", (width * 3 + margin * 4, height + bar + margin + extra), "#101c22")
    draw = ImageDraw.Draw(strip)
    # A pair of new views shares the width of a three-column comparison row.
    inset = (3 - len(panels)) * (width + margin) // 2
    for index, (caption, panel) in enumerate(zip(captions, panels, strict=True)):
        if panel.size != (width, height):
            raise ValueError(f"{caption} has different dimensions from other views on its row")
        x = inset + margin + (width + margin) * index
        draw.text((x, bar // 2), caption, fill="#dbeddc", font=font, anchor="lm")
        strip.paste(panel, (x, bar))
    if timeline:
        counts = []
        for index, frame in enumerate(timeline):
            panel, count = echo_timeline(frame.with_name("echo-trace.json"), width)
            counts.append(count)
            strip.paste(panel, (margin + index * (width + margin), bar + height))
        x = margin * 3 + 2 * width + width // 2
        y = bar + height + extra // 2
        label = f"Queued steps   {counts[0]} before, {counts[1]} after\nTiming in game ticks"
        draw.multiline_text((x, y), label, fill="#dbeddc", font=ImageFont.load_default(size=width // 27),
                            spacing=margin, anchor="mm", align="center")
    return strip


def motion_strip(folder, route, title, steps, width):
    """Keep the original frames for playback. Only downsample the contact sheet."""
    from PIL import Image, ImageChops, ImageDraw, ImageFont, ImageStat

    size = max(8, width // 90)
    font = ImageFont.load_default(size=size)
    gap = max(2, size // 4)
    gutter = 6 * size
    columns = min(7, steps)
    selected = {round(col * (steps - 1) / (columns - 1)): col for col in range(columns)}
    thumb = (width - gutter) // columns - gap
    previous = None
    jumps = []
    for i in range(steps):
        name = f"{route}_{i}.png"
        (before, after, diff), _ = compare_images(folder / "base" / name, folder / "head" / name)
        if not i:
            frame_size = before.size
            height = round(thumb * before.height / before.width)
            strip = Image.new("RGB", (width, 3 * (height + gap) + 4 * size), "#17292e")
            draw = ImageDraw.Draw(strip)
            draw.text((gap, size), f"Motion / {title}", fill="#f0bf80", font=font, anchor="lm")
            for row, label in enumerate(("Before", "After", "Difference")):
                mid = 2 * size + row * (height + gap) + height // 2
                draw.text((gap, mid), label, fill="#dbeddc", font=font, anchor="lm")
        elif before.size != frame_size:
            raise ValueError(f"{name} has different dimensions along the route")
        diff.save(folder / "report" / name)
        # Track the signed luma residual in two channels so an edge that flips
        # from brighter to darker counts even when the absolute diff is unchanged.
        a, b = before.convert("L"), after.convert("L")
        means = [ImageStat.Stat(frame).mean[0] for frame in (a, b)]
        pos, neg = ImageChops.subtract(b, a), ImageChops.subtract(a, b)
        label = "1"
        if previous is not None:
            last, plus, minus = previous
            change = ImageChops.add(ImageChops.difference(pos, plus), ImageChops.difference(neg, minus))
            mismatch = sum(change.histogram()[24:]) / (change.width * change.height)
            jumps.append([abs(means[0] - last[0]), abs(means[1] - last[1]), mismatch])
            label = f"{i + 1}   {mismatch:.2%}"
        previous = means, pos, neg
        # A long tracking shot gets seven checkpoints on the PR sheet.
        # Its peak statistics and the HTML player still use every frame.
        if i in selected:
            x = gutter + selected[i] * (thumb + gap)
            for row, panel in enumerate((before, after, diff)):
                strip.paste(panel.resize((thumb, height), Image.Resampling.LANCZOS), (x, 2 * size + row * (height + gap)))
            draw.text((x + thumb // 2, strip.height - size), label, fill="#b4ccc5", font=font, anchor="mm")

    summary = motion_summary(jumps)
    draw.text((width - gap, size), summary, fill="#dbeddc", font=font, anchor="rm")
    return strip, jumps


def motion_summary(jumps):
    before, after, mismatch = map(max, zip(*jumps))
    return f"Peak brightness jump   {before:.2f} to {after:.2f} / 255   |   Peak motion mismatch   {mismatch:.2%}"


def save_sheet(strips, output):
    """Assemble all rows before encoding. Only the GitHub preview may be downscaled."""
    from PIL import Image

    sheet = strips[0]
    if len(strips) > 1:
        sheet = Image.new("RGB", (sheet.width, sum(panel.height for panel in strips)))
        y = 0
        for panel in strips:
            sheet.paste(panel, (0, y))
            y += panel.height
    sheet.save(output)
    while output.stat().st_size >= ATTACHMENT_LIMIT:
        sheet = sheet.resize((sheet.width * 3 // 4, sheet.height * 3 // 4), Image.Resampling.LANCZOS)
        sheet.save(output)


def new_view_strip(folder, frames, titles):
    """Show only the new captures when their feature is absent on the base."""
    from PIL import Image

    panels = []
    for frame in frames:
        with Image.open(folder / "head" / f"{frame}.png", formats=["PNG"]) as image:
            panels.append(image.convert("RGB"))
    captions = [f"New · Head only / {titles[frame]}" for frame in frames]
    return labelled_strip(captions, panels)


def render_scene(folder, scene, views, routes, base, head):
    from motion import frame_count

    filename = f"{scene}.png"
    still, changed, total = pixels(folder / "base" / filename, folder / "head" / filename)
    strips = [still]
    for name, title in views.items():
        frame = f"{name}.png"
        strip, count, area = pixels(folder / "base" / frame, folder / "head" / frame, title)
        strips.append(strip)
        changed += count
        total += area
    stats = {}
    for route, (parent, title) in routes.items():
        if parent == scene:
            strip, stats[route] = motion_strip(folder, route, title, frame_count(route), still.width)
            strips.append(strip)
    counts = {scene: (changed, total)}
    for flag, group in STILL_GROUPS.items():
        if not head.get(flag) or scene not in group.sheets:
            continue
        frames = group.sheets[scene]
        if not base.get(flag):
            strips.append(new_view_strip(folder, frames, group.views))
            continue
        for name in frames:
            frame = f"{name}.png"
            strip, count, area = pixels(folder / "base" / frame, folder / "head" / frame,
                                        group.views[name], folder / "report" / frame)
            counts[name] = (count, area)
            strips.append(strip)
    if any(strip.width != still.width for strip in strips):
        raise ValueError(f"A view on {filename} has a different width from the main capture")
    save_sheet(strips, folder / "report" / filename)
    return counts, stats


def load_metrics(folder):
    builds = []
    for side in ("base", "head"):
        raw = json.loads((folder / side / "metrics.json").read_text())
        if set(raw["scenes"]) != set(SCENES):
            raise ValueError(f"{side} must capture every comparison scene")
        renderer = raw["renderer"]
        if not isinstance(renderer, str) or not re.fullmatch(r"[a-zA-Z0-9., /_():+-]{1,160}", renderer):
            raise ValueError(f"Invalid {side} renderer")
        for flag in ("uiFallback", *STILL_GROUPS):
            if type(raw.get(flag, False)) is not bool:
                raise ValueError(f"{flag} must be a boolean")
        builds.append(raw)
    if builds[0]["renderer"] != builds[1]["renderer"]:
        raise ValueError("Both builds must use the same renderer")
    return builds


def pixel_count(changes, scene):
    changed, total = changes[scene]
    if type(changed) is not int or type(total) is not int or not (0 <= changed <= total and 0 < total <= 100_000_000):
        raise ValueError(f"Invalid pixel counts for {scene}")
    return f"{changed:,} ({changed / total:.2%})"


def rows(base, head, changes):
    output = []
    for scene, name in SCENES.items():
        before, after = (build["scenes"][scene] for build in (base, head))
        left, right = timings(before), timings(after)
        fallback = scene == "ui" and any(build.get("uiFallback") for build in (base, head))

        def compare(a, b, fallback=fallback):
            delta = "n/a" if fallback else f"{100 * (b / a - 1):+.1f}%"
            return f"{a:.2f} → {b:.2f}", delta

        output.append((
            name + ("*" if fallback else ""),
            f"{len(before)} → {len(after)}",
            *compare(left[0], right[0]),
            *compare(left[1], right[1]),
            pixel_count(changes, scene),
        ))
    return output


HEADINGS = ("Scene", "Frames", "Median (ms)", "Δ", "p95 (ms)", "Δ", "Changed pixels")
NOTES = (
    "Lower frame times are better. p95 uses the nearest rank. "
    "The pixel count includes any RGB change in the full frame. Black means identical and brighter colors "
    "show larger changes. Jade previews zoom in on the tooltip. "
    "The echo preview adds a timeline of the input and queued steps below the game frame. "
    "Frame times and pixel counts exclude this chart. "
    "Read stacked views from top to bottom. Only the first view is timed. A wandering light replaces the figure, "
    "the observer checks the offhand gauge, equips it at the ward boundary, "
    "the companion raises a lantern, then gains ward protection, "
    "the lookout rises one block, the warning becomes a whiteout and the wind advances in three steps."
)
FALLBACK = "* Mod Menu's mod list replaces missing White Hour settings. Timing deltas are omitted for this scene."


def summary(folder, builds=None):
    """Build Markdown from typed data, including in the privileged publisher."""
    changes = json.loads((folder / "report" / "changes.json").read_text())
    base, head = builds or load_metrics(folder)
    data = rows(base, head, changes)
    stills = {}
    for flag, group in STILL_GROUPS.items():
        if head.get(flag):
            stills[flag] = {frame: pixel_count(changes, frame) if base.get(flag) else None for frame in group.views}
    before, after = (os.environ[key] for key in ("BASE_SHA", "HEAD_SHA"))
    if not all(re.fullmatch(r"[0-9a-f]{7,40}", ref) for ref in (before, after)):
        raise ValueError("Expected hexadecimal base and head commit IDs")
    caption = f"Base {before[:8]} → PR {after[:8]} · {base['renderer']}"
    notes = [NOTES]
    if any(row[0].endswith("*") for row in data):
        notes.append(FALLBACK)
    return caption, data, notes, stills


def markdown(caption, data, notes, stills):
    lines = ["## White Hour · Frame comparison", "", caption, ""]
    for row in (HEADINGS, ["---"] + ["---:"] * (len(HEADINGS) - 1), *data):
        lines.append("| " + " | ".join(row) + " |")
    lines.extend(["", "\n\n".join(notes)])
    for flag, counts in stills.items():
        group = STILL_GROUPS[flag]
        column = "Changed pixels" if any(counts.values()) else "Capture"
        lines.extend(["", f"### {group.title}", "", f"| Untimed view | Preview on | {column} |", "| --- | --- | ---: |"])
        for scene, frames in group.sheets.items():
            for frame in frames:
                result = counts[frame] or "New · Head only"
                lines.append(f"| {group.views[frame]} | {SCENES[scene]} | {result} |")
    return "\n".join(lines) + "\n"


def player(route, title, jumps):
    """Use relative image URLs so the unpacked report works offline."""
    from motion import FPS

    frames = len(jumps) + 1
    delay = 1000 / FPS if route == "road" else 700
    intro = (f"Continuous camera at {FPS} fps. Four blocks forward, four sideways, then a 30° turn. "
             if route == "road" else "")
    html = [f'<article id="motion-{route}" data-delay="{delay:g}"><h3>{escape(title)}</h3>',
            f'<p>{intro}{motion_summary(jumps)}</p>',
            '<div class="controls"><button type="button">Play</button>',
            f'<input aria-label="{escape(title)} frame" type="range" min="1" max="{frames}" value="1">',
            f'<output>1 / {frames}</output></div>']
    for i in range(frames):
        hidden = " hidden" if i else ""
        html.append(f'<div class="pose"{hidden}>')
        for caption, directory in (("Before", "../base/"), ("After", "../head/"), ("Pixel difference", "")):
            path = f"{directory}{route}_{i}.png"
            html.append(f'<a href="{path}">{caption}<img loading="lazy" src="{path}" '
                        f'alt="{escape(title)}, {caption}, frame {i + 1}"></a>')
        if i:
            left, right, mismatch = jumps[i - 1]
            label = f"Brightness jump   {left:.2f} to {right:.2f} / 255   |   Motion mismatch   {mismatch:.2%}"
        else:
            label = "First frame"
        html.append(f'<small>{label}</small></div>')
    return "\n".join([*html, "</article>"])


CONTROLS = """<script>
for (const player of document.querySelectorAll("article")) {
  const frames = player.querySelectorAll(".pose");
  const slider = player.querySelector("input"), button = player.querySelector("button");
  let timer;
  function show(index) {
    frames.forEach((frame, i) => frame.hidden = i !== index);
    // Let the browser load the next few frames before they become visible.
    for (let i = index + 1; i < Math.min(index + 6, frames.length); i++) {
      for (const image of frames[i].querySelectorAll("img")) image.loading = "eager";
    }
    slider.value = index + 1;
    player.querySelector("output").value = (index + 1) + " / " + frames.length;
  }
  function pause() {
    clearInterval(timer);
    timer = null;
    button.textContent = "Play";
  }
  slider.oninput = () => {
    pause();
    show(slider.valueAsNumber - 1);
  };
  button.onclick = () => {
    if (timer) return pause();
    button.textContent = "Pause";
    show(slider.valueAsNumber === frames.length ? 0 : slider.valueAsNumber - 1);
    timer = setInterval(() => {
      show(slider.valueAsNumber % frames.length);
      if (slider.valueAsNumber === frames.length && player.id === "motion-road") pause();
    }, Number(player.dataset.delay));
  };
}
</script>"""


def gallery(caption, data, notes, players, ui_stills, stills):
    html = ["""<!doctype html>
<html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>White Hour · Frame comparison</title>
<style>
body{background:#101c22;color:#e3eceb;font:16px/1.5 system-ui;margin:3vw auto;width:min(94vw,1500px)}
h1,h2{font-weight:550;letter-spacing:-.03em}p{color:#b4ccc5}div{overflow:auto}
table{width:100%;border-collapse:collapse;font-variant-numeric:tabular-nums;white-space:nowrap}
td,th{padding:.75em;text-align:right;border-bottom:1px solid #3c5157}td:first-child,th:first-child{text-align:left}
a{color:#c3efbd}img{width:100%;display:block}section{margin-block:3rem}
article{background:#17292e;padding:1em;margin-block:1em;border-radius:8px;font-variant-numeric:tabular-nums}
h3{margin:0;color:#f0bf80}.controls{display:flex;align-items:center;gap:1em;margin-bottom:1em}
input{flex:1;min-width:0;accent-color:#c3efbd}button{background:#c3efbd;border:0;border-radius:4px;
color:#101c22;cursor:pointer;font:inherit;width:5em;padding:.35em}
.pose:not([hidden]){display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:1em}
.pose img{aspect-ratio:16/9;object-fit:contain}
small{grid-column:1/-1;color:#b4ccc5}@media(max-width:680px){.pose:not([hidden]){grid-template-columns:1fr}}
</style><h1>White Hour · Frame comparison</h1>""", f"<p>{escape(caption)}</p>", "<div><table>"]
    for row, tag in [(HEADINGS, "th"), *((values, "td") for values in data)]:
        html.append("<tr>" + "".join(f"<{tag}>{escape(val)}</{tag}>" for val in row) + "</tr>")
    html.append("</table></div>")
    html.extend(f"<p>{escape(note)}</p>" for note in notes)
    for flag in stills:
        html.append(f'<p><a href="#{flag}">{STILL_GROUPS[flag].title} · Untimed views</a></p>')
    for scene, name in SCENES.items():
        html.append(f'<section id="{scene}"><h2>{name}</h2><a href="{scene}.png">'
                    f'<img loading="lazy" src="{scene}.png" alt="{name} before, after and pixel difference"></a>')
        for frame, title in ui_stills.get(scene, {}).items():
            html.append(f'<p>{escape(title)} · <a href="../base/{frame}.png">Before</a> · '
                        f'<a href="../head/{frame}.png">After</a></p>')
        html.extend(players.get(scene, []))
        html.append("</section>")
    for flag, counts in stills.items():
        group = STILL_GROUPS[flag]
        html.append(f'<section id="{flag}"><h2>{group.title}</h2><p>Untimed views. Open an image at full size.</p>')
        for frame, count in counts.items():
            title = escape(group.views[frame])
            if count is None:
                path = f"../head/{frame}.png"
                html.append(f'<h3>{title} · New · Head only</h3><a href="{path}">'
                            f'<img loading="lazy" src="{path}" alt="{title}"></a>')
            else:
                html.append(f'<h3>{title} · {count} changed pixels</h3><div class="pose">')
                for label, directory in (("Before", "../base/"), ("After", "../head/"), ("Pixel difference", "")):
                    path = f"{directory}{frame}.png"
                    html.append(f'<a href="{path}">{label}<img loading="lazy" src="{path}" '
                                f'alt="{title}, {label}"></a>')
                html.append("</div>")
        html.append("</section>")
    if players:
        html.append(CONTROLS)
    return "\n".join(html) + "\n</html>\n"


def generate(folder):
    from motion import ROUTES, frame_count

    output = folder / "report"
    output.mkdir(exist_ok=True)
    builds = load_metrics(folder)
    # Older captures can omit a whole group. Once detected, compare every pair in it.
    has_ui = any((folder / side / f"{frame}.png").exists()
                 for views in UI_STILLS.values() for frame in views for side in ("base", "head"))
    has_motion = any((folder / side / f"{route}_{i}.png").exists()
                     for route in ROUTES for side in ("base", "head") for i in range(frame_count(route)))
    ui_stills = UI_STILLS if has_ui else {}
    if has_ui and not any((folder / side / "compact_reading.png").exists() for side in ("base", "head")):
        # The first HUD captures predate the combined Jade view.
        ui_stills = {scene: {k: v for k, v in views.items() if k != "compact_reading"}
                     for scene, views in UI_STILLS.items()}
    routes = ROUTES if has_motion else {}
    changes = {}
    stats = {}
    players = {}
    # Each worker owns one sheet and its route frames. Collect in stable scene order.
    with ThreadPoolExecutor(max_workers=min(4, os.cpu_count() or 1)) as pool:
        jobs = {scene: pool.submit(render_scene, folder, scene, ui_stills.get(scene, {}), routes, *builds)
                for scene in SCENES}
        for scene, job in jobs.items():
            counts, jumps = job.result()
            changes.update(counts)
            if jumps:
                stats.update(jumps)
                players[scene] = [player(key, routes[key][1], values) for key, values in jumps.items()]
    (output / "changes.json").write_text(json.dumps(changes))
    if stats:
        (output / "motion.json").write_text(json.dumps(stats))
    caption, data, notes, stills = summary(folder, builds)
    if ui_stills:
        notes.append("Labelled UI views contribute to the pixel counts of their scenes. Only the first view is timed.")
    if players:
        notes.append(
            "Motion strips show matched camera positions from left to right, outside the timed scenes. "
            "Brightness jump measures the absolute change in mean luma between consecutive positions. "
            "Motion mismatch gives the share of pixels where that step's signed luma change differs between "
            "builds by at least 24 out of 255. Peaks can reflect intentional changes as well as flicker."
        )
    (output / "report.md").write_text(markdown(caption, data, notes, stills))
    (output / "index.html").write_text(gallery(caption, data, notes, players, ui_stills, stills))


if __name__ == "__main__":
    generate(Path(sys.argv[1]))
