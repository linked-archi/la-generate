# The JSON result

`generate --format json` writes the structured result of a run, version 1. It holds what the
document says and what it was made from, with every value as a typed RDF term. `render` reads it,
and so can another tool.

Its JSON Schema is `src/main/resources/document-run.schema.json` in the distribution and in
[the source](https://github.com/linked-archi/la-generate/blob/main/src/main/resources/document-run.schema.json).
The same schema describes the reports of `list` and `inspect`, the receipts and the refusals.

## The file

The file is UTF-8, indented, with a line feed at the end of each line on every platform. The same
request gives the same bytes, and so the same SHA-256, on Linux, macOS and Windows.

| Field | Holds |
| --- | --- |
| `version` | `1` |
| `state` | `complete` or `partial` |
| `runId` | The request |
| `generator` | The build that asked the questions. Optional, and no part of `runId`: another build can repeat the request. |
| `format`, `policy`, `section` | The format, the review policy if a review was selected, and the section of an excerpt |
| `questions`, `unavailable` | How many questions the document asks, and how many were not asked |
| `inspection` | The resolved scope, the digests of the model and the index, the revisions and digests of the definitions, the template with its sections, evidence and diagnostics, and `modules`: each [module](../authoring/modules.md) the run read, with its `id`, `version` and `sha256`, where there is one |
| `context` | The document: `context.sections` in order, and `context.answers` by section key |

## Answers

`context.answers[key].questions` holds one entry for each question of the section with that key, in
order. Each has its `occurrenceId`, its `status` (`answered`, `none-found`, `empty` or `not-asked`),
a `reason` if it was not asked, and for an answer its `columns` and `terms`.

`terms` holds the rows as RDF terms, in the order of `columns`. A cell without a value is `null`.
An empty string is a literal whose `value` is `""`. Language tags, text direction and datatypes are
kept. A blank node label names one node within one answer or one inline result, also inside a
triple term: equal labels in two tables say nothing about a shared node.

For the table of an inline `SELECT`, pair `context.queryColumns` with `context.queryTerms` by the
section key.

Beside the typed terms the file holds the same cells as text, for the layouts: `rows`,
`displayColumns` and `displayRows` of an answer, and `context.data`. That text is not normative and
can change within version 1. Another tool reads `columns` and `terms`, and names resources itself.

## Identifiers

Version 1 has three optional identifiers. Each is a lowercase SHA-256 digest.

| Field | Where | Meaning |
| --- | --- | --- |
| `runId` | The top level of the result, and the receipt of any complete or partial run | The recorded request. Its inputs are the model and asset digests, the review, the bindings, the format, the selected section, the ordered plan, the metadata and the digest of each module read. |
| `sectionId` | Each planned section and its entry in `context.sections` | The template IRI and the section's result key. The same section keeps its identifier across reviews and excerpts. |
| `occurrenceId` | Each entry of `context.answers[key].questions` | The section, the position counted from one and the question IRI. A repeated question and one that was not asked each have one. |
| `occurrenceId` | The planned section and the `context.sections` entry of an inline `SELECT` | The section and the digest of the query. Use the section's `resultKey` to find its columns and rows. |

Read the question occurrences in the order of `inspection.templates[0].sections` and each section's
`questions`. Use the pair of `runId` and `occurrenceId` to find one answer of one request. Keep job
history and permissions apart from these identifiers. The `sha256` of the receipt identifies the
exact bytes that were written.

The reader in the generator derives missing identifiers for earlier version 1 files, and refuses
identifiers that disagree with the recorded plan or request.

## The review index

The index of reviews that `--scope-file` takes is described by `examples/reviews/scopes.schema.json`
in the distribution and in
[the source](https://github.com/linked-archi/la-generate/blob/main/examples/reviews/scopes.schema.json).
The tool also checks its entries against the model. See [Review one project](../guide/reviews.md).
