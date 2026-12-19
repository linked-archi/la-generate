"""Hold everything that names the version of the build to it.

    python ci/check_release.py [TAG]

1. build.gradle.kts sets the version once, as <major>.<minor>.<patch>.
2. The first section of CHANGELOG.md is that version's: `## <version> — unreleased`, or
   `## <version> — <date>` once it is released.
3. A file of the distribution named in README.md or under docs/, such as la-generate-0.2.0.zip,
   has that version, and so has a release a download address names, such as
   releases/download/v0.2.0.
4. With a tag, which the workflow gives when one is pushed: the tag is v<version>, and the
   changelog has the date of the release.

Prints the version.
"""
from datetime import date
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[1]
NAMED = re.compile(r"\bla-generate-(\d+\.\d+\.\d+)\b")
DOWNLOAD = re.compile(r"/releases/download/v(\d+\.\d+\.\d+)\b")


def refuse(message):
    raise SystemExit(f"check_release: {message}")


def build_version():
    build = (ROOT / "build.gradle.kts").read_text(encoding="utf-8")
    found = re.findall(r'^version = "([^"]*)"$', build, re.M)
    if len(found) != 1 or not re.fullmatch(r"\d+\.\d+\.\d+", found[0]):
        refuse('build.gradle.kts: expected one line version = "<major>.<minor>.<patch>"')
    return found[0]


def release_date(version):
    """The date the changelog gives the version, or None while it is unreleased."""
    first = re.search(r"^## (.*)$", (ROOT / "CHANGELOG.md").read_text(encoding="utf-8"), re.M)
    heading = first.group(1).strip() if first else ""
    name, _, state = heading.partition(" — ")
    if name != version:
        refuse(f"CHANGELOG.md: the first section is '{heading}', and the build is {version}")
    if state == "unreleased":
        return None
    try:
        if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", state):
            raise ValueError(state)
        return date.fromisoformat(state)
    except ValueError:
        refuse(f"CHANGELOG.md: '## {heading}' has to end in 'unreleased' or in the date of the release, "
               "written as 2026-01-31")


def pages(version):
    checked = 0
    for page in [ROOT / "README.md", *sorted((ROOT / "docs").rglob("*.md"))]:
        for number, line in enumerate(page.read_text(encoding="utf-8").splitlines(), 1):
            for named in NAMED.findall(line):
                if named != version:
                    refuse(f"{page.relative_to(ROOT).as_posix()}:{number}: names la-generate-{named}, "
                           f"and the build is {version}")
                checked += 1
            for named in DOWNLOAD.findall(line):
                if named != version:
                    refuse(f"{page.relative_to(ROOT).as_posix()}:{number}: downloads the release v{named}, "
                           f"and the build is {version}")
    if not checked:
        refuse("README.md and docs/ name no file of the distribution: expected la-generate-<version>.zip")


def main():
    if len(sys.argv) > 2:
        refuse("usage: check_release.py [TAG]")
    version = build_version()
    released = release_date(version)
    pages(version)
    if len(sys.argv) == 2:
        tag = sys.argv[1]
        if tag != f"v{version}":
            refuse(f"the tag is '{tag}', and the build is {version}: its release is tagged v{version}")
        if released is None:
            refuse(f"CHANGELOG.md: {version} is 'unreleased'. Give it the date of the release before tagging it")
    print(version)


if __name__ == "__main__":
    main()
