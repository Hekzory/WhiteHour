"""Prepare the tested binary, its sources and a pin manifest for a version tag."""

import hashlib
import json
import re
import shutil
import sys
import zipfile
from pathlib import Path


def prepare(root, tag):
    match = re.fullmatch(r"v(\d+\.\d+\.\d+(?:-(alpha|beta)\.\d+)?\+(\d+\.\d+(?:\.\d+)?))", tag)
    if not match:
        raise ValueError(f"Invalid White Hour release tag {tag}")
    version, channel, game = match.groups()
    # The tag names the compile target. Only a minor baseline can declare its patch line.
    accepted = {game}
    if game.count(".") == 1:
        accepted.add(f"{game}.x")
    binary = root / "build/libs" / f"whitehour-{version}.jar"
    sources = binary.with_stem(binary.stem + "-sources")
    with zipfile.ZipFile(binary) as archive:
        mod = json.loads(archive.read("fabric.mod.json"))
        minecraft_range = mod["depends"]["minecraft"]
        if mod["id"] != "whitehour" or mod["version"] != version or minecraft_range not in accepted:
            raise ValueError("The tag and tested mod must match")
        for entry in ("dev/hekzory/whitehour/WhiteHour.class", "dev/hekzory/whitehour/client/WhiteHourClient.class",
                      "assets/whitehour/shaders/core/valley.fsh", "LICENSE_whitehour"):
            archive.getinfo(entry)
    with zipfile.ZipFile(sources) as archive:
        archive.getinfo("dev/hekzory/whitehour/WhiteHour.java")
        archive.getinfo("dev/hekzory/whitehour/render/FogRenderer.java")
    out = root / "build/release"
    out.mkdir(exist_ok=True)
    for artifact in (binary, sources):
        shutil.copyfile(artifact, out / artifact.name)

    def sha512(file):
        return hashlib.sha512(file.read_bytes()).hexdigest()

    manifest = out / "release.json"
    manifest.write_text(json.dumps({
        "id": mod["id"], "version": version, "channel": channel or "release", "minecraft": game,
        "minecraft_range": minecraft_range, "loader": "fabric", "filename": binary.name, "sha512": sha512(binary),
    }, indent=2) + "\n")
    (out / "SHA512SUMS").write_text("".join(
        f"{sha512(file)}  {file.name}\n" for file in (binary, sources, manifest)
    ))
    print(f"Prepared {version} for Fabric {game}")


if __name__ == "__main__":
    prepare(Path(__file__).resolve().parents[1], sys.argv[1])
