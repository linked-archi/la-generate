"""Hold the documentation to the distribution it describes.

    python ci/check_docs.py build/install/la-generate

1. The help text in docs/reference/commands.md is what the launcher prints.
2. The examples of the pages below run as they are written: every `bash` block of a page, in
   order and in one shell, in a copy of the distribution's examples with its bin on PATH.
3. A `bash` block anywhere else is refused. An example that is an illustration is fenced as `sh`.
4. A link from one page to another names a file that is there.
"""
from pathlib import Path
import os
import re
import shutil
import subprocess
import sys
import tempfile

RUN = ["install.md", "first-document.md", "guide/templates.md", "guide/generate.md", "guide/reviews.md",
       "guide/saved-results.md", "guide/automation.md", "guide/other-metamodels.md", "authoring/modules.md"]
ROOT = Path(__file__).resolve().parents[1]
DOCS = ROOT / "docs"
FENCE = re.compile(r"^```(\w+)([^\n]*)\n(.*?)^```\s*$", re.M | re.S)
LINK = re.compile(r"\]\(([^)\s]+)\)")


def fences(page):
    return [(m.group(1), m.group(2).strip(), m.group(3)) for m in FENCE.finditer(page.read_text(encoding="utf-8"))]


def help_text(distribution):
    launcher = distribution / "bin" / "la-generate"
    checked = 0
    for language, attributes, shown in fences(DOCS / "reference" / "commands.md"):
        title = re.fullmatch(r'title="(la-generate(?: \w+){0,2} --help)"', attributes)
        if language != "text" or not title:
            continue
        printed = subprocess.run([launcher, *title.group(1).split()[1:]], check=True, capture_output=True)
        if printed.stdout.decode("utf-8").rstrip() != shown.rstrip():
            raise SystemExit(f"docs/reference/commands.md: `{title.group(1)}` prints other text than the page shows")
        checked += 1
    if checked != 6:
        raise SystemExit(f"docs/reference/commands.md: expected the help text of six commands, found {checked}")
    return checked


def examples(distribution):
    environment = dict(os.environ, PATH=str(distribution / "bin") + os.pathsep + os.environ["PATH"])
    run = 0
    for page in sorted(DOCS.rglob("*.md")):
        name = page.relative_to(DOCS).as_posix()
        blocks = [body for language, _, body in fences(page) if language == "bash"]
        if name not in RUN:
            if blocks:
                raise SystemExit(f"docs/{name}: a bash block is run by this check. Fence an illustration as sh, "
                                 "or add the page to RUN.")
            continue
        if not blocks:
            raise SystemExit(f"docs/{name}: expected examples to run")
        with tempfile.TemporaryDirectory() as work:
            shutil.copytree(distribution / "examples", Path(work) / "examples")
            script = "set -euo pipefail\n" + "\n".join(blocks)
            done = subprocess.run(["bash", "-c", script], cwd=work, env=environment, capture_output=True)
            if done.returncode:
                raise SystemExit(f"docs/{name}: its examples stop with exit {done.returncode}\n"
                                 + done.stdout.decode("utf-8")[-1500:] + done.stderr.decode("utf-8")[-1500:])
        run += len(blocks)
    return run


def links():
    checked = 0
    for page in sorted(DOCS.rglob("*.md")):
        text = FENCE.sub("", page.read_text(encoding="utf-8"))
        for target in LINK.findall(text):
            if re.match(r"[a-z]+:", target) or target.startswith("#"):
                continue
            if not (page.parent / target.split("#")[0]).is_file():
                raise SystemExit(f"docs/{page.relative_to(DOCS).as_posix()}: {target} names no file")
            checked += 1
    for page in (ROOT / "README.md", ROOT / "examples" / "reviews" / "README.md", ROOT / "examples" / "modules" / "README.md"):
        text = FENCE.sub("", page.read_text(encoding="utf-8"))
        for target in LINK.findall(text):
            if re.match(r"[a-z]+:", target) or target.startswith("#"):
                continue
            if not (page.parent / target.split("#")[0]).exists():
                raise SystemExit(f"{page.relative_to(ROOT).as_posix()}: {target} names no file")
            checked += 1
    return checked


def main():
    if len(sys.argv) != 2:
        raise SystemExit("Pass the unpacked distribution, or run ./gradlew checkDocs")
    distribution = Path(sys.argv[1]).resolve(strict=True)
    print(f"Documentation: the help text of {help_text(distribution)} commands, {examples(distribution)} examples "
          f"of {len(RUN)} pages and {links()} links between files.")


if __name__ == "__main__":
    main()
