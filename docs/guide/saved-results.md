# Keep the result and write it again

`generate --format json` writes the structured result: every answer with its typed values, the plan
of the document and what it was made from. `render` writes that result as Markdown or HTML later,
without the model. Every format of one review then says the same and carries one request.

The examples run in the unpacked distribution.

## Save the result

```bash
mkdir -p out
base=https://example.org/retail
la-generate generate --model examples/reviews/architecture.trig \
  --scope-file examples/reviews/scopes.json \
  --project "$base/returns" --cycle "$base/r1" --section 5 \
  --template ArchitectureDefinitionDocument --format json \
  --output out/returns-section5.json --json > out/receipt.json
```

`--format json` chooses what is written to `--output`. `--json` is separate: it prints a receipt of
the run on the standard output, here kept in `out/receipt.json`.

```json
{
  "version": 1,
  "runId": "…",
  "state": "complete",
  "format": "json",
  "policy": "review-v1",
  "sha256": "…",
  "bytes": 15054,
  "questions": 2,
  "unavailable": 0,
  "gaps": [],
  "diagnostics": []
}
```

`sha256` is the digest of the file that was written and `runId` identifies the request.

## Write it as a document

```bash
digest="$(python3 -c 'import json, sys; print(json.load(open(sys.argv[1]))["sha256"])' out/receipt.json)"
la-generate render --result out/returns-section5.json --sha256 "$digest" \
  --format html --output out/returns-section5.html
la-generate render --result out/returns-section5.json --sha256 "$digest" \
  --format markdown --output out/returns-section5.md
```

The model is not read and no question is asked again. The document is the one that `generate`
writes for the same selection and format, except for its `Request` line: a rendered document carries
the request of its result.

| Option | Meaning |
| --- | --- |
| `--result FILE` | The JSON that `generate --format json` wrote. |
| `--format` | `markdown`, the default, or `html` where the template declares it. |
| `--output FILE`, `-o` | The document. Never the result itself. |
| `--sha256 DIGEST` | The digest of the result, from its receipt. Any other file is refused. |
| `--assets DIR` | The stage the result was generated with, if it was generated with one. |
| `--allow-partial` | Write a partial result as a marked draft. Exit 3, as for `generate`. |
| `--json` | The receipt, with the `runId` of the result and `result`, the SHA-256 of the file that was read. |

The model, the selection, the template, the section and the metadata are those of the result and
cannot be given again.

## What `render` checks

`render` checks that the result agrees with itself: its state, counts and identifiers, a status line
that fits the state, and one displayed row for each typed row. A result that fails is refused as
`invalid-result`. That is a check of consistency, not of origin: give `--sha256` where the origin
matters.

The result names the verified definitions it was made from. `render` takes the template, its
formats and its layout from the same definitions, and refuses a result made from others as
`changed-assets`. Use the release, and the `--assets` stage, that generated it. A result written
before results named their generator can be rendered: the document then says which build rendered
it.

A result that is a partial draft is written with `--allow-partial` only, and stays a draft.

## Find an answer in the result

Verify the file against the `sha256` of its receipt before using it as evidence. Then read the
question occurrences in the order of `inspection.templates[0].sections` and each section's
`questions`. The same question can occur in several sections. An excerpt keeps the original order
and key of its section.

Three identifiers find the same thing again. Each is a lowercase SHA-256 digest.

| Field | Identifies |
| --- | --- |
| `runId` | The request: the model and asset digests, the review, the inputs, the format, the section, the ordered plan and the metadata. |
| `sectionId` | The template and the section. The same section keeps its identifier across reviews and excerpts. |
| `occurrenceId` | One question at one position of one section. A question asked twice, and one that was not asked, each have their own. |

The Returns excerpt and a full Checkout draft have different `runId` values. Their section 5 has the
same `sectionId` and the same question identifiers. Use the pair of `runId` and `occurrenceId` to
find one answer of one request.

To repeat a request, give the same `--meta` values, the date included.

[The JSON result](../reference/result.md) describes the file and names its schema.
