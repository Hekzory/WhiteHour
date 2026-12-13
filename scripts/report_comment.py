"""Publish one comparison per PR. Read only data from the comparison job."""

import hashlib
import json
import os
import re
import subprocess
import sys
from pathlib import Path
from urllib.parse import urlencode

from report import SCENES, markdown, summary

MARKER = "<!-- whitehour-comparison -->"
CACHE = "<!-- whitehour-attachments: "
ASSET = re.compile(r"https://github\.com/user-attachments/assets/[0-9a-fA-F-]+")


def api(method, endpoint, *args, body=None, token=None):
    env = os.environ.copy()
    env.pop("BENCHMARK_ATTACHMENTS_TOKEN", None)
    env.pop("GH_DEBUG", None)
    if token:
        env["GH_TOKEN"] = token
    result = subprocess.run(
        ["gh", "api", "--method", method, endpoint, *args],
        env=env, input=body, check=True, capture_output=True, text=True,
    )
    return json.loads(result.stdout)


def cached(body):
    for line in body.splitlines():
        if line.startswith(CACHE) and line.endswith(" -->"):
            try:
                entries = json.loads(line[len(CACHE):-4])
            except ValueError:
                break
            if isinstance(entries, dict):
                return {
                    digest: url for digest, url in entries.items()
                    if re.fullmatch(r"[a-f0-9]{64}", digest) and isinstance(url, str) and ASSET.fullmatch(url)
                }
    return {}


def previews(folder, known, token):
    urls, sections = {}, []
    for scene, title in SCENES.items():
        path = folder / "report" / f"{scene}.png"
        size = path.stat().st_size
        if path.is_symlink() or not 0 < size <= 10 * 1024 * 1024:
            raise ValueError(f"Invalid attachment size or type for {path.name}")
        raw = path.read_bytes()
        if not raw.startswith(b"\x89PNG\r\n\x1a\n"):
            raise ValueError(f"Invalid PNG signature for {path.name}")
        digest = hashlib.sha256(raw).hexdigest()
        url = known.get(digest) or urls.get(digest)
        if not url:
            query = urlencode({
                "name": path.name, "content_type": "image/png", "repository_id": os.environ["GITHUB_REPOSITORY_ID"],
            })
            result = api(
                "POST", "https://uploads.github.com/user-attachments/assets?" + query,
                "--input", str(path), "-H", "Content-Type: application/octet-stream",
                "-H", f"Content-Length: {size}", token=token,
            )
            url = result["url"]
            if not ASSET.fullmatch(url):
                raise ValueError("Unexpected GitHub attachment URL")
        urls[digest] = url
        sections.extend([f"#### {title}", "", f"![{title} before, after and pixel difference]({url})", ""])
    return "\n".join([
        "", "<details><summary>Scenes before, after and pixel difference</summary>", "",
        *sections, "</details>", "", CACHE + json.dumps(urls, sort_keys=True) + " -->", "",
    ])


def publish(folder):
    repo, pr = os.environ["GITHUB_REPOSITORY"], os.environ["PR_NUMBER"]
    pull = api("GET", f"repos/{repo}/pulls/{pr}")
    if pull["state"] != "open" or pull["head"]["sha"] != os.environ["HEAD_SHA"]:
        print("Skipping a closed or superseded pull request")
        return
    endpoint = f"repos/{repo}/issues/{pr}/comments"
    pages = api("GET", endpoint + "?per_page=100", "--paginate", "--slurp")
    previous = next((item for page in pages for item in page
                     if item["user"]["login"] == "github-actions[bot]" and item["body"].startswith(MARKER + "\n")), None)
    # Never paste Markdown or HTML supplied by the PR artifact into a bot comment.
    body = MARKER + "\n" + markdown(*summary(folder))
    # Try the built-in token without requesting any extra permissions. Repositories
    # where uploads require a user token can still opt into native attachments.
    token = os.environ.get("BENCHMARK_ATTACHMENTS_TOKEN") or os.environ["GH_TOKEN"]
    try:
        body += previews(folder, cached(previous["body"]) if previous else {}, token)
    except subprocess.CalledProcessError:
        print("::warning::GitHub declined an attachment. Linking the comparison artifact instead.")
        artifact = os.environ["ARTIFACT_URL"]
        if not re.fullmatch(rf"https://github\.com/{re.escape(repo)}/actions/runs/\d+/artifacts/\d+", artifact):
            raise ValueError("Invalid comparison artifact link")
        body += (f"\n[Download all four scene comparisons]({artifact}). "
                 "Unzip and open `report/index.html` to see the before, after and pixel difference views.\n")
    if previous:
        endpoint = f"repos/{repo}/issues/comments/{previous['id']}"
    api("PATCH" if previous else "POST", endpoint, "--input", "-", body=json.dumps({"body": body}))


if __name__ == "__main__":
    publish(Path(sys.argv[1]))
