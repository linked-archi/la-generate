"""Exercise the distribution JAR: offline catalogue, review execution, a complete review, rendering a saved result and output preservation."""
import hashlib
import json
from pathlib import Path
import subprocess
import sys
import tempfile
from zipfile import ZipFile

if len(sys.argv) not in (2, 3):
    raise SystemExit("Pass the distribution JAR path or run ./gradlew checkJar")
JAR = Path(sys.argv[1]).resolve(strict=True)
REVIEWS = Path(__file__).resolve().parents[1] / "examples/reviews"
results = []

with ZipFile(JAR) as archive:
    if len(archive.namelist()) != len(set(archive.namelist())):
        raise SystemExit("Duplicate entries in the distribution JAR")
    corrupt = archive.testzip()
    if corrupt:
        raise SystemExit(f"Unreadable JAR entry {corrupt}")
    for notice in ("LICENSE", "NOTICE", "la-generate/LICENSE", "la-generate/NOTICE"):
        if not archive.read("META-INF/" + notice).strip():
            raise SystemExit(f"Empty JAR entry {notice}")


def discover(command, *args):
    response = subprocess.run(["java", "-jar", JAR, command, "--model", REVIEWS / "architecture.trig",
                               "--json", *args], check=True, capture_output=True, text=True)
    return json.loads(response.stdout)


catalogue = discover("list")
if len({entry["iri"] for entry in catalogue["templates"]}) != 7:
    raise SystemExit("Expected three Core and four ArchiMate templates in the JAR")
base = "https://example.org/retail/"
findings = {}
for project, cycle, changes, context in [("checkout", "c1", 3, 0), ("checkout", "c2", 1, 1), ("returns", "r1", 2, 1)]:
    result = discover("inspect", "--scope-file", REVIEWS / "scopes.json",
                      "--project", base + project, "--cycle", base + cycle,
                      "--template", "ArchitectureDefinitionDocument", "--format", "html")
    selected = result["scope"]["selected"]
    if (selected["changeCount"], selected["contextCount"], selected["views"]) != (changes, context, [base + cycle + "-view"]):
        raise SystemExit(f"Wrong scope for {cycle}")
    document, = result["templates"]
    if document["readiness"] != "incomplete" or [gap["code"] for gap in document["gaps"]] != ["missing-view"] * 6:
        raise SystemExit(f"Expected six missing viewpoints for {cycle}")
    findings[cycle] = document["diagnostics"]
    restricted = [d for d in findings[cycle] if d["code"] == "query-policy"]
    if len(findings[cycle]) != 16 or len({d["occurrenceId"] for d in restricted}) != 10:
        raise SystemExit(f"Expected six missing views and ten restricted questions for {cycle}")
    if any((d["state"], d["severity"]) != ("excluded", "info") for d in restricted):
        raise SystemExit(f"A question that no review asks must be a declared exclusion for {cycle}")

with tempfile.TemporaryDirectory() as work:
    folder = Path(work)
    broken = folder / "FOREIGN.trig"
    broken.write_text("FOREIGN invalid RDF")
    invalid = subprocess.run(["java", "-jar", JAR, "list", "--model", broken, "--json"],
                             capture_output=True, text=True)
    if invalid.returncode != 1 or invalid.stdout or "FOREIGN" in invalid.stderr or work in invalid.stderr:
        raise SystemExit("Unexpected output or disclosure for malformed RDF")
    issue, = json.loads(invalid.stderr)["diagnostics"]
    if issue["code"] != "invalid-model" or "line 1" not in issue["message"]:
        raise SystemExit("Expected a single JSON diagnostic with the RDF error location")
    review = ["java", "-jar", JAR, "generate", "--model", REVIEWS / "architecture.trig",
              "--scope-file", REVIEWS / "scopes.json", "--project", base + "returns", "--cycle", base + "r1",
              "--template", "ArchitectureDefinitionDocument", "--json",
              "--meta", '{"date":"2026-12-16","author":"Review team"}']
    outcomes = {}
    for kind, options in [
        ("partial", ["--format", "html", "--allow-partial"]),
        ("complete", ["--section", "5", "--format", "json"]),
        ("failed", ["--format", "markdown"]),
        ("unsupported", ["--format", "pdf", "--allow-partial"]),
    ]:
        issue = folder / kind
        issue.write_text("previous")
        result = subprocess.run([*review, *options, "--output", issue], capture_output=True, text=True)
        success = kind in ("partial", "complete")
        summary = json.loads(result.stdout if success else result.stderr)
        details = summary["diagnostics"]
        if kind in ("partial", "failed") and details != findings["r1"]:
            raise SystemExit(f"Preflight diagnostics changed during {kind} generation")
        if kind == "complete" and details:
            raise SystemExit("Unexpected diagnostic on full evidence for the excerpt")
        if kind == "unsupported" and not any(d["code"] == "format" and not d["draftEligible"] for d in details):
            raise SystemExit("Missing unsupported format diagnostic")
        results.append(summary)
        outcomes[kind] = {"exit": result.returncode, **{key: summary[key] for key in
                          ("version", "state", "format", "policy", "questions", "unavailable") if key in summary}}
        if (result.stderr if success else result.stdout) or base + "shop" in issue.read_text() + str(summary):
            raise SystemExit(f"Unexpected output for {kind}")
        if success:
            if summary["sha256"] != hashlib.sha256(issue.read_bytes()).hexdigest():
                raise SystemExit("Incorrect digest for generated artifact")
            if not summary.get("runId") or summary["runId"] == summary["sha256"]:
                raise SystemExit("Expected a request identity separate from the artifact digest")
        elif "runId" in summary:
            raise SystemExit("Unexpected run ID on a rejected request")
        elif issue.read_text() != "previous":
            raise SystemExit(f"Failed to preserve earlier document for {kind}")
        if kind == "partial" and not all(s in issue.read_text() for s in
                                          ("Partial draft", "Read-only context", base + "r1-view", "10 not asked")):
            raise SystemExit("Missing scope or coverage on the HTML draft")
        if kind == "complete":
            run = json.loads(issue.read_text())
            results.append(run)
            if run.get("runId") != summary["runId"]:
                raise SystemExit("The document and receipt disagree on the run ID")
            if run["section"] != 5 or len(run["context"]["sections"]) != 1 or run["inspection"]["scope"]["wholeModel"]:
                raise SystemExit("Expected a complete single-section review")
    # With a view for each required viewpoint the same review is complete, without draft consent.
    # The ten questions that no review asks are declared. They are no gap.
    evidence = folder / "returns.trig"
    evidence.write_text((REVIEWS / "architecture.trig").read_text() + (REVIEWS / "returns-views.trig").read_text())
    issue = folder / "review"
    issue.write_text("previous")
    approved = [str(REVIEWS / "scopes-returns-views.json") if part == REVIEWS / "scopes.json" else
                evidence if part == REVIEWS / "architecture.trig" else part for part in review]
    result = subprocess.run([*approved, "--format", "html", "--output", issue], capture_output=True, text=True)
    if result.returncode != 0 or result.stderr:
        raise SystemExit("A review with every required view must be complete")
    summary = json.loads(result.stdout)
    notes = summary["diagnostics"]
    if summary["gaps"] or len(notes) != 10 or any(
            (d["code"], d["state"], d["severity"]) != ("query-policy", "excluded", "info") for d in notes):
        raise SystemExit("Expected ten declared exclusions and no gap on the complete review")
    text = issue.read_text()
    if summary["sha256"] != hashlib.sha256(issue.read_bytes()).hexdigest() or "Partial draft" in text or not all(
            s in text for s in ("<strong>Complete</strong>", "never asks 10 of the 21 questions below", "10 not asked",
                                base + "r1-technology")):
        raise SystemExit("Missing state, exclusions or evidence on the complete review")
    results.append(summary)
    outcomes["review"] = {"exit": result.returncode, **{key: summary[key] for key in
                          ("version", "state", "format", "policy", "questions", "unavailable")}}
    expected = Path(__file__).resolve().parents[1] / "src/test/resources/golden/run-status.json"
    if outcomes != json.loads(expected.read_text()):
        raise SystemExit(f"Unexpected CLI outcomes {outcomes}")

    # Write the complete excerpt again from its saved result. No model is given.
    saved = folder / "complete"
    digest = hashlib.sha256(saved.read_bytes()).hexdigest()
    run = json.loads(saved.read_text())
    for fmt in ("markdown", "html"):
        issue = folder / ("rendered." + fmt)
        issue.write_text("previous")
        render = ["java", "-jar", JAR, "render", "--result", saved, "--format", fmt, "--json", "--output", issue]
        other = subprocess.run([*render, "--sha256", "0" * 64], capture_output=True, text=True)
        if (other.returncode != 1 or other.stdout or issue.read_text() != "previous"
                or json.loads(other.stderr)["diagnostics"][0]["code"] != "invalid-result"):
            raise SystemExit("A file with another digest must not be rendered")
        result = subprocess.run([*render, "--sha256", digest], capture_output=True, text=True)
        if result.returncode != 0 or result.stderr:
            raise SystemExit(f"Could not render the saved result as {fmt}")
        receipt = json.loads(result.stdout)
        text = issue.read_text()
        if (receipt["runId"] != run["runId"] or receipt["result"] != digest or receipt["format"] != fmt
                or receipt["sha256"] != hashlib.sha256(issue.read_bytes()).hexdigest()):
            raise SystemExit(f"The {fmt} receipt does not name the result and the document")
        if (run["runId"] not in text or "Generated by " + run["generator"] not in text
                or "5. Cross-Domain Overview" not in text or base + "shop" in text):
            raise SystemExit(f"The rendered {fmt} document differs from its result")
        results.append(receipt)

    # Check the real launcher, including the boundary between the two JVMs.
    oversized = folder / "oversized.trig"
    with oversized.open("wb") as stream:
        stream.truncate(64 * 1024 * 1024 + 1)
    issue = folder / "previous.json"
    issue.write_bytes(b"previous")
    for model, code in [(oversized, "run-limit"), (broken, "invalid-model")]:
        attempt = subprocess.run(["java", "-jar", JAR, "generate", "--json", "--allow-partial",
                                  "--template", "ArchitectureDefinitionDocument", "--format", "json",
                                  "--model", model, "--output", issue], capture_output=True, text=True, timeout=30)
        if attempt.returncode != 1 or attempt.stdout or work in attempt.stderr or "FOREIGN" in attempt.stderr:
            raise SystemExit("Unexpected output on worker failure")
        problem = json.loads(attempt.stderr)
        if (problem["state"] != "failed" or problem["diagnostics"][0]["code"] != code
                or "runId" in problem or issue.read_bytes() != b"previous"):
            raise SystemExit(f"Worker did not preserve the previous issue on {code}")
    if list(folder.glob(".la-generate-*")):
        raise SystemExit("Temporary files survived generation")

    template = folder / "issue.ttl"
    template.write_text("""
        @prefix arch: <https://meta.linked.archi/core#> .
        @prefix skos: <http://www.w3.org/2004/02/skos/core#> .
        @prefix ex: <https://example.org/> .
        ex:Issue a arch:DeliverableTemplate ; skos:prefLabel "Issue" ;
            arch:templateHasFormat "text/markdown", "text/html" ; arch:templateHasSection ex:Rows .
        ex:Rows arch:sectionOrder 1 ; skos:prefLabel "Evidence" ;
            arch:sectionQuery "SELECT ?name WHERE { ?s <https://example.org/name> ?name }" .
    """)
    command = ["java", "-jar", JAR, "--template-file", template, "--template-id", "Issue"]
    triple = '<https://example.org/shop> <https://example.org/name> "Shop"'
    for suffix, document in {
        "ttl": triple + " .",
        "trig": "<https://example.org/g> { " + triple + " . }",
        "nt": triple + " .",
        "nq": triple + " <https://example.org/g> .",
    }.items():
        model = folder / ("model." + suffix)
        model.write_text(document + "\n")
        out = folder / suffix
        subprocess.run([*command, "--data", model, "--format", "all", "--output-dir", out], check=True)
        for ext, marker in (("md", "| Shop |"), ("html", "<td>Shop</td>")):
            if marker not in (out / ("Issue." + ext)).read_text():
                raise SystemExit(f"Missing evidence for {suffix} in {ext}")
    issue = folder / "issued.pdf"
    issue.write_bytes(b"previous")
    attempt = subprocess.run([*command, "--data", model, "--format", "pdf", "-o", issue], capture_output=True)
    if attempt.returncode != 4 or issue.read_bytes() != b"previous":
        raise SystemExit("An unsupported PDF request must preserve the previous issue")

if len(sys.argv) == 3:
    report = Path(sys.argv[2])
    report.parent.mkdir(parents=True, exist_ok=True)
    report.write_text(json.dumps(results, ensure_ascii=False) + "\n", encoding="utf-8")
