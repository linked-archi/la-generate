"""Validate packaged CLI results, an earlier document and RDF 1.2 cell constraints."""
import json
from pathlib import Path

from jsonschema import Draft202012Validator

root = Path(__file__).resolve().parents[1]
schema = json.loads((root / "src/main/resources/document-run.schema.json").read_bytes())
Draft202012Validator.check_schema(schema)
validator = Draft202012Validator(schema)
results = json.loads((root / "build/reports/cli-results.json").read_bytes())
if len(results) != 8 or {r["state"] for r in results} != {"complete", "partial", "failed", "unsupported"}:
    raise SystemExit("Run ./gradlew checkJar to obtain every CLI outcome")
for document in results:
    validator.validate(document)

failed, = (r for r in results if r["state"] == "failed")
unsupported, = (r for r in results if r["state"] == "unsupported")
partial, = (r for r in results if r["state"] == "partial")
for document in (failed, unsupported, partial):
    validator.validate({k: v for k, v in document.items() if k != "diagnostics"})
warning = next(d for d in failed["diagnostics"] if d["state"] == "incomplete")
note = next(d for d in failed["diagnostics"] if d["state"] == "excluded")
error = next(d for d in unsupported["diagnostics"] if d["state"] == "unsupported")
for invalid in (warning | {"severity": "error"}, error | {"draftEligible": True},
                warning | {"sectionId": "short"}, warning | {"section": None},
                note | {"severity": "warning"}, note | {"draftEligible": False},
                {k: v for k, v in note.items() if k != "occurrenceId"},
                {k: v for k, v in note.items() if k != "question"}):
    if validator.is_valid(failed | {"diagnostics": [warning, invalid]}):
        raise SystemExit(f"Accepted an inconsistent diagnostic {invalid}")
if any(validator.is_valid(invalid) for invalid in (
        partial | {"diagnostics": [error]},
        partial | {"state": "complete"},
        failed | {"runId": "a" * 64},
        failed | {"diagnostics": [error]},
        failed | {"diagnostics": [note]},
        unsupported | {"diagnostics": [warning]})):
    raise SystemExit("Accepted inconsistent diagnostics or an identity on a failed request")

# A review with every required view is complete. What no review asks is declared and is no gap.
review, = (r for r in results if r["state"] == "complete" and r.get("unavailable"))
if review["gaps"] or len(review["diagnostics"]) != review["unavailable"] or any(
        d["state"] != "excluded" for d in review["diagnostics"]):
    raise SystemExit("Expected the complete review with one declared exclusion for each unavailable answer")
validator.validate(review | {"diagnostics": []})
if any(validator.is_valid(invalid) for invalid in (
        review | {"diagnostics": review["diagnostics"] + [warning]},
        review | {"diagnostics": [error]})):
    raise SystemExit("Accepted missing evidence or an error on a complete document")
validator.validate(review | {"state": "partial", "diagnostics": review["diagnostics"] + [warning]})

saved = json.loads((root / "src/test/resources/golden/section5-v1.json").read_bytes())
validator.validate(saved)
generated, = (r for r in results if "context" in r)
# In a saved result a ready template has declared exclusions at most, and an incomplete one names a gap.
inspected = generated["inspection"]["templates"][0]
for diagnostics, readiness, valid in (([note], "ready", True), ([warning], "ready", False), ([note], "incomplete", False),
                                      ([note, warning], "incomplete", True)):
    changed = json.loads(json.dumps(generated))
    changed["inspection"]["templates"][0] |= {"diagnostics": diagnostics, "readiness": readiness}
    if validator.is_valid(changed) != valid:
        raise SystemExit(f"Wrong verdict on {readiness} with {[d['state'] for d in diagnostics]}")
if "diagnostics" in inspected:
    raise SystemExit("Unexpected diagnostic on the section 5 excerpt")


def without_optional(value, top=True):
    if isinstance(value, dict):
        return {key: without_optional(v, False) for key, v in value.items()
                if key not in {"runId", "sectionId", "occurrenceId"} and not (top and key == "generator")}
    if isinstance(value, list):
        return [without_optional(v, False) for v in value]
    return value


if without_optional(generated) != saved:
    raise SystemExit("The section 5 result differs from the earlier version 1 document beyond its optional fields")
if not generated["generator"].startswith("la-generate "):
    raise SystemExit("The result does not name the build that wrote it")
for bad in (None, 42, "", " la-generate", "la-generate  0", "x" * 101):
    if validator.is_valid(generated | {"generator": bad}):
        raise SystemExit(f"Accepted an invalid generator {bad!r}")

rendered = [r for r in results if "result" in r]
if len(rendered) != 2 or any(r["runId"] != generated["runId"] or r["state"] != "complete" for r in rendered):
    raise SystemExit("Expected the Markdown and HTML receipts of the rendered section 5 result")
if {r["format"] for r in rendered} != {"markdown", "html"} or len({r["result"] for r in rendered}) != 1:
    raise SystemExit("The rendered receipts do not name one result and both formats")
if validator.is_valid(failed | {"result": rendered[0]["result"]}) or validator.is_valid(rendered[0] | {"result": "short"}):
    raise SystemExit("Accepted a result digest on a failed request or an invalid one")

plan = generated["inspection"]["templates"][0]["sections"][0]
metadata = generated["context"]["sections"][0]
questions = generated["context"]["answers"]["crossDomainOverview"]["questions"]
if plan["sectionId"] != metadata["sectionId"] or len({q["occurrenceId"] for q in questions}) != 2:
    raise SystemExit("Section or question identities differ from the expected plan")
for obj, key in [(generated, "runId"), (plan, "sectionId"), (metadata, "sectionId"), (questions[0], "occurrenceId")]:
    original = obj[key]
    for bad in (None, 42, "short", "Z" * 64):
        obj[key] = bad
        if validator.is_valid(generated):
            raise SystemExit(f"Accepted an invalid {key}")
    obj[key] = original

first = saved["context"]["answers"]["crossDomainOverview"]["questions"][0]["terms"][0]
iri = {"type": "iri", "value": "urn:test:predicate"}
blank = {"type": "bnode", "value": "1"}
text = {"type": "literal", "value": "é", "language": "fr", "direction": "ltr",
        "datatype": "http://www.w3.org/1999/02/22-rdf-syntax-ns#dirLangString"}


def triple(subject, predicate, obj):
    return {"type": "triple", "value": [subject, predicate, obj]}


for cell in (None, iri, blank, text, triple(blank, iri, triple(iri, iri, text))):
    first[0] = cell
    validator.validate(saved)
for cell in (iri | {"value": "relative"}, blank | {"value": ""}, text | {"direction": "up"},
             text | {"datatype": "http://www.w3.org/2001/XMLSchema#string"}, triple(text, iri, blank),
             triple(iri, blank, iri), triple(iri, iri, None)):
    first[0] = cell
    if validator.is_valid(saved):
        raise SystemExit(f"Accepted an invalid RDF cell {cell}")
print("Verified CLI diagnostics, declared exclusions, backward-compatible optional fields, rendered receipts, "
      "the version 1 excerpt and RDF cell constraints.")
