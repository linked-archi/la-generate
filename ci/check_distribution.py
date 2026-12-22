"""Exercise a distribution through its launcher, with Java alone, and record or compare what it writes.

The same request gives the same bytes on every platform. Run it where the distribution is built
with --write, and on each other platform with --expect and the file that was written:

    python ci/check_distribution.py build/distributions/la-generate-0.4.1.zip --write outcomes.json
    python ci/check_distribution.py la-generate-0.4.1.zip --expect outcomes.json

The ZIP is unpacked under a long path with a space in it. A directory that is already unpacked
is used where it is. With --keep, what each request printed and wrote is copied into a directory,
to read when a platform differs.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import stat
import subprocess
import sys
import tempfile
from zipfile import ZipFile

BASE = "https://example.org/retail"
META = '{"date":"2026-12-16","author":"Review team"}'
# Longer than a Windows command line allows if the launcher named each JAR with this path.
NEST = Path("unpacked distribution") / ("a-directory-name-of-forty-characters-long" + "/and-another-one-of-the-same-length-again")
WINDOWS = os.name == "nt"


def unpack(archive, work):
    target = work / NEST
    target.mkdir(parents=True)
    with ZipFile(archive) as source:
        for entry in source.infolist():
            written = Path(source.extract(entry, target))
            mode = entry.external_attr >> 16
            if mode and not entry.is_dir() and not WINDOWS:
                written.chmod(mode & 0o777)
    root, = target.iterdir()
    return root


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def text(raw):
    """What a command printed, without the line ending of the platform."""
    return raw.decode("utf-8").replace("\r\n", "\n")


def usual_mode(directory):
    """The permissions that this process gives a file it creates in the directory."""
    probe = directory / "probe"
    probe.write_bytes(b"")
    try:
        return stat.S_IMODE(probe.stat().st_mode)
    finally:
        probe.unlink()


class Distribution:
    def __init__(self, root, work, keep=None):
        self.root = root
        self.work = work
        self.keep = keep
        self.reviews = root / "examples" / "reviews"
        self.modules = root / "examples" / "modules"
        self.launcher = root / "bin" / ("la-generate.bat" if WINDOWS else "la-generate")
        self.requests = 0
        self.outcomes = {}

    def run(self, arguments, file=None):
        """Call the launcher. By default the arguments go in a file on Windows, where cmd.exe would
        read the quotes of a JSON value, and on the command line elsewhere."""
        arguments = [str(a) for a in arguments]
        if WINDOWS if file is None else file:
            self.requests += 1
            request = self.work / f"request-{self.requests}.txt"
            lines = ['"' + a.replace("\\", "\\\\").replace('"', '\\"') + '"' for a in arguments]
            request.write_text("# One argument on each line.\n" + "\n".join(lines) + "\n", encoding="utf-8")
            arguments = ["@" + str(request)]
        # A batch file is run by cmd.exe, which keeps the quotes of a path only when it is asked to
        # run one quoted line: that is what shell=True sends.
        return subprocess.run([str(self.launcher), *arguments], capture_output=True, cwd=self.work, shell=WINDOWS)

    def expect(self, name, done, exit):
        if done.returncode != exit:
            raise SystemExit(f"{name}: exit {done.returncode}, expected {exit}\n{text(done.stderr)[:2000]}")

    def printed(self, name, arguments, exit=0, file=None):
        done = self.run(arguments, file)
        self.expect(name, done, exit)
        self.outcomes[name] = {"exit": exit, "stdout": sha256(text(done.stdout).encode("utf-8"))}
        if self.keep:
            (self.keep / f"{name}.txt").write_text(text(done.stdout), encoding="utf-8", newline="\n")
        return text(done.stdout)

    def document(self, name, command, arguments, suffix, exit=0, file=False, folder=None, replaces=None):
        """Write one document and hold its receipt to the bytes that were written. Where files have
        permissions, a new document has those of any new file, and one that replaces a file with the
        permissions [replaces] keeps them."""
        output = (folder or self.work) / f"{name}.{suffix}"
        mode = None if WINDOWS else usual_mode(output.parent)
        if replaces is not None and not WINDOWS:
            output.write_text("earlier", encoding="utf-8")
            output.chmod(replaces)
            mode = replaces
        done = self.run([command, *arguments, "--output", output, "--json"], file)
        self.expect(name, done, exit)
        receipt = json.loads(text(done.stdout))
        written = output.read_bytes()
        if self.keep:
            shutil.copyfile(output, self.keep / output.name)
        if (receipt["sha256"], receipt["bytes"]) != (sha256(written), len(written)):
            raise SystemExit(f"{name}: the receipt does not describe the file")
        if mode is not None and stat.S_IMODE(output.stat().st_mode) != mode:
            raise SystemExit(f"{name}: permissions {stat.S_IMODE(output.stat().st_mode):o}, expected {mode:o}")
        if text(done.stderr).strip():
            raise SystemExit(f"{name}: unexpected text on the error stream\n{text(done.stderr)[:2000]}")
        self.outcomes[name] = {"exit": exit, "state": receipt["state"], "runId": receipt["runId"],
                               "bytes": len(written), "sha256": receipt["sha256"]}
        return output, receipt

    def refused(self, name, command, arguments, exit, state):
        """A refused request leaves the file at the destination as it was and says why as JSON."""
        output = self.work / f"{name}.out"
        output.write_text("earlier", encoding="utf-8")
        done = self.run([command, *arguments, "--output", output, "--json"])
        self.expect(name, done, exit)
        refusal = json.loads(text(done.stderr))
        if done.stdout or refusal["state"] != state or output.read_text(encoding="utf-8") != "earlier":
            raise SystemExit(f"{name}: expected a refusal as {state} and the earlier file kept")
        self.outcomes[name] = {"exit": exit, "state": state, "codes": [d["code"] for d in refusal["diagnostics"]]}

    def model(self, name, *sources, replace=()):
        content = "".join((self.reviews / source).read_text(encoding="utf-8") for source in sources)
        for old, new in replace:
            if content.count(old) != 1:
                raise SystemExit(f"{name}: expected one {old!r} in the example")
            content = content.replace(old, new)
        target = self.work / name
        target.write_text(content, encoding="utf-8", newline="\n")
        return target

    def check(self):
        review = ["--project", BASE + "/returns", "--cycle", BASE + "/r1",
                  "--template", "ArchitectureDefinitionDocument", "--meta", META]
        draft = ["--model", self.reviews / "architecture.trig", "--scope-file", self.reviews / "scopes.json", *review]
        formats = {"markdown": "md", "html": "html", "json": "json"}

        if self.printed("version", ["--version"], file=False).strip() != self.root.name.removeprefix("la-generate-"):
            raise SystemExit("The launcher and the distribution name different versions")
        listed = json.loads(self.printed("list", ["list", "--model", self.reviews / "architecture.trig",
                                                  "--scope-file", self.reviews / "scopes.json", "--json"]))
        if len(listed["templates"]) != 7 or len(listed["scope"]["choices"]) != 3:
            raise SystemExit("Expected seven templates and three reviews in the example")
        inspected = json.loads(self.printed("inspect", ["inspect", *draft[:4], *review[:6], "--format", "html", "--json"]))
        if inspected["templates"][0]["readiness"] != "incomplete":
            raise SystemExit("Expected the Returns review to lack views")

        # The documented first run, with its arguments on the command line. Its date is the day it runs.
        first = self.work / "first.html"
        done = self.run(["generate", *draft[:4], *review[:6], "--section", "5", "--format", "html", "--output", first],
                        file=False)
        self.expect("first", done, 0)
        if not first.read_text(encoding="utf-8").startswith("<!DOCTYPE html>"):
            raise SystemExit("first: expected an HTML document")
        self.outcomes["first"] = {"exit": 0}

        landscape = self.model("landscape.trig", "architecture.trig", "landscape-views.trig")
        whole = ["--model", landscape, "--template", "ArchitectureDefinitionDocument", "--meta", META]
        complete = ["--model", self.model("returns.trig", "architecture.trig", "returns-views.trig"),
                    "--scope-file", self.reviews / "scopes-returns-views.json", *review]
        for fmt, suffix in formats.items():
            self.document(f"landscape-{fmt}", "generate", [*whole, "--format", fmt], suffix)
            self.document(f"returns-draft-{fmt}", "generate", [*draft, "--format", fmt, "--allow-partial"], suffix, exit=3)
            self.document(f"returns-complete-{fmt}", "generate", [*complete, "--format", fmt], suffix, replaces=0o640)

        result, receipt = self.document("excerpt", "generate", [*draft, "--section", "5", "--format", "json"], "json")
        for fmt in ("markdown", "html"):
            _, rendered = self.document(f"excerpt-rendered-{fmt}", "render",
                                        ["--result", result, "--sha256", receipt["sha256"], "--format", fmt], formats[fmt],
                                        replaces=0o604)
            if rendered["runId"] != receipt["runId"]:
                raise SystemExit("A rendered document carries the request of its result")

        # The distribution also holds the Architecture Decisions extension. A model that follows it
        # beside ArchiMate needs no stage, and a decision that names an element is one of its relationships.
        decided = self.model("decisions.trig", "architecture.trig", "decisions.trig")
        followed = json.loads(self.printed("decisions-list", ["list", "--model", decided, "--json"]))["manifests"]
        if len(followed) != 2 or not followed[0].endswith("#ArchitectureDecisions"):
            raise SystemExit("decisions: expected a model of ArchiMate and the Architecture Decisions extension")
        assessment = "https://meta.linked.archi/core-deliverable-templates#ChangeImpactAssessment"
        impact, _ = self.document("decisions-impact", "generate",
                                  ["--model", decided, "--template", assessment, "--param", "focus=" + BASE + "/refunds",
                                   "--meta", META, "--allow-partial"], "md", exit=3)
        decision = "| incoming | Related Concept | ADR 7: Refunds are paid through the Payment API |"
        if decision not in impact.read_text(encoding="utf-8"):
            raise SystemExit("decisions: the decision about Refunds is missing from its impact assessment")

        # A module of an organization's own: the same digest on every platform, a document that names
        # it and is pinned to it, and a review that its approvals let ask.
        module = self.modules / "acme-services"
        checked = json.loads(self.printed("module-check", ["module", "check", module, "--json"]))
        services = ["--model", self.modules / "services.ttl", "--module", module,
                    "--module-sha256", "acme-services=" + checked["sha256"], "--template", "ServiceBrief", "--meta", META]
        brief, _ = self.document("module-brief", "generate", [*services, "--whole-model"], "md")
        if f"- Module acme-services {checked['moduleVersion']} `{checked['sha256']}`" not in brief.read_text(encoding="utf-8"):
            raise SystemExit("module: the document does not name the module with the digest of its check")
        _, reviewed = self.document("module-review", "generate",
                                    [*services, "--scope-file", self.modules / "scopes.json",
                                     "--project", "https://example.org/acme/booking-rework",
                                     "--cycle", "https://example.org/acme/b1", "--format", "html"], "html")
        if reviewed.get("reviewApprovals") != ["acme-services " + checked["moduleVersion"]]:
            raise SystemExit("module: the review's receipt does not name the module's approvals")

        self.refused("without-consent", "generate", [*draft, "--format", "html"], 1, "failed")
        self.refused("unsupported-format", "generate", [*draft, "--format", "pdf", "--allow-partial"], 4, "unsupported")
        usage = self.run(["generate"])
        self.expect("usage", usage, 2)
        self.outcomes["usage"] = {"exit": 2}

        # Names outside ASCII in the model, the index and the metadata, and a space in the output path,
        # with the request in an argument file on every platform.
        index = (self.reviews / "scopes.json").read_text(encoding="utf-8")
        if index.count("Returns architect") != 1:
            raise SystemExit("names: expected one owner of the Returns review in the example")
        named = self.work / "scopes-named.json"
        named.write_text(index.replace("Returns architect", "Zoë Müller"), encoding="utf-8", newline="\n")
        renamed = self.model("named.trig", "architecture.trig",
                             replace=[('skos:prefLabel "Refunds"@en', 'skos:prefLabel "Rückerstattung → Zürich"@en')])
        folder = self.work / "issued documents"
        folder.mkdir()
        for fmt in ("markdown", "html"):
            output, _ = self.document(f"names-{fmt}", "generate",
                                      ["--model", renamed, "--scope-file", named, *review[:6], "--format", fmt,
                                       "--meta", '{"date":"2026-12-16","author":"Zoë Müller"}', "--allow-partial"],
                                      formats[fmt], exit=3, file=True, folder=folder)
            issued = output.read_text(encoding="utf-8")
            if "Zoë Müller" not in issued or "Rückerstattung → Zürich" not in issued:
                raise SystemExit("names: a name outside ASCII did not reach the document")

        left = sorted(str(p.relative_to(self.work)) for p in self.work.rglob(".la-generate-*") if NEST.parts[0] not in p.parts)
        if left:
            raise SystemExit(f"Staging files were left behind: {left}")
        return self.outcomes


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("distribution", type=Path, help="the distribution ZIP, or a directory it was unpacked into")
    group = parser.add_mutually_exclusive_group()
    group.add_argument("--write", type=Path, help="record the outcomes in this file")
    group.add_argument("--expect", type=Path, help="compare the outcomes with this file")
    parser.add_argument("--keep", type=Path, help="copy what each request printed and wrote into this directory")
    options = parser.parse_args()
    source = options.distribution.resolve(strict=True)
    keep = options.keep.resolve() if options.keep else None
    if keep:
        keep.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as temporary:
        work = Path(temporary).resolve()
        root = source if source.is_dir() else unpack(source, work)
        outcomes = Distribution(root, work, keep).check()
    if options.write:
        options.write.parent.mkdir(parents=True, exist_ok=True)
        options.write.write_text(json.dumps(outcomes, indent=2) + "\n", encoding="utf-8", newline="\n")
    if options.expect:
        expected = json.loads(options.expect.read_text(encoding="utf-8"))
        different = sorted(name for name in expected.keys() | outcomes.keys() if expected.get(name) != outcomes.get(name))
        for name in different:
            print(f"{name}\n  expected {expected.get(name)}\n  here     {outcomes.get(name)}", file=sys.stderr)
        if different:
            raise SystemExit(f"{len(different)} of {len(expected)} outcomes differ from {options.expect}")
    documents = sum("sha256" in outcome for outcome in outcomes.values())
    print(f"Checked {len(outcomes)} requests through {root.name} on {sys.platform}: {documents} documents"
          + (", equal to the recorded ones." if options.expect else "."))


if __name__ == "__main__":
    main()
