# Readiness, diagnostics and exit codes

## Readiness

`list` and `inspect` give each template a readiness for the selection and the format.

| Readiness | Meaning | What to do |
| --- | --- | --- |
| `ready` | The static checks passed. A review is ready although no project review asks some of its questions: those are listed and do not count. | Generate, and read the answers. |
| `incomplete` | A view is missing for a viewpoint the template presents. | Provide the view, or ask for a marked draft with `--allow-partial`. |
| `blocked` | An input, the selection or the definitions have a problem. | Resolve what the diagnostics name. Nothing can be written. |
| `unsupported` | The format or the shape of the template is not available. | Choose another format or template. |

## Diagnostics

Add `--json` to `list`, `inspect`, `generate` or `render`.

| Where | Holds |
| --- | --- |
| A report of `list` or `inspect` | `templates[i].readiness` and `templates[i].diagnostics` |
| A receipt of `generate` or `render` | A top-level `diagnostics` array |
| A refusal, on the error stream | `state`, `message` and `diagnostics` |
| A generated JSON result | The same checks under `inspection.templates[0]` |

A report or receipt is written to the standard output. A request that failed or is not supported
writes one JSON object to the error stream, and has no document and no `runId`. A mistake on the
command line prints the usage text.

Each diagnostic has a `state`, a `severity`, a `code` and a `message`. One that belongs to a section
or a question also has `section`, `sectionId`, `occurrenceId` and `question`.

| State | Severity | Meaning | What to do |
| --- | --- | --- | --- |
| `incomplete` | `warning` | Evidence is missing. | Review what is missing. Only a marked draft can be written, with `--allow-partial`. |
| `blocked` | `error` | An input, a dependency or the execution has a problem. | Fix it and run again. |
| `unsupported` | `error` | The format, the query or the dataset is not supported. | Choose a supported one. |
| `excluded` | `info` | A declared exclusion: no project review asks this question. | Nothing to fix. The template stays ready and the document complete. Ask the question in a run on the whole model. |

`draftEligible` says for that one entry whether a document can still be written. One error prevents
a draft, even when every other entry is a warning.

**Read the readiness or the state, not whether the list is empty.** A complete document has no
diagnostics, or declared exclusions only.

Use the `code` to route and the `message` to tell a person what to do. Treat a code you do not know
as blocking: later versions can add codes.

| Code | Raised when |
| --- | --- |
| `missing-view` | No view of the selection follows a viewpoint the template presents |
| `query-policy` | No project review asks this question: neither the distribution nor a module given approves it |
| `dataset` | A question reads an ontology that the model's metamodels, and the manifests they import, do not load |
| `selection-required` | A review index was given without a project and cycle, or `--whole-model` |
| `missing-parameter`, `invalid-parameter`, `unknown-parameter` | An input is missing, has a wrong value or is not one the template declares |
| `format` | The template does not declare the format |
| `invalid-model`, `invalid-scope` | The model file or the review index cannot be read or does not hold what it should |
| `derived-relationship` | A relationship in the review's catalogues was derived by a rule: it needs a [separate review](../guide/reviews.md#what-a-review-can-establish) |
| `query-failed` | A query failed or passed its own limits |
| `run-limit`, `output-limit`, `worker-failed` | A [limit](limits.md) of the run or of the document was passed, or the worker failed |
| `invalid-module`, `module-namespace`, `module-changed`, `module-digest` | A module's folder or `module.json` cannot be used, it describes an IRI outside its namespaces, a file changed while it was read, or it has another digest than `--module-sha256` gives |
| `invalid-result`, `changed-assets` | `render` was given a result that disagrees with itself, or one made from other definitions or modules |

### An example

The Returns review of the example has six `missing-view` warnings and ten `query-policy` notes.

- The six warnings are its `gaps`. They alone make the review a draft.
- The ten notes name the questions that need a review of the whole model. They explain the ten
  answers counted in `unavailable`. Match `sectionId` and `occurrenceId` to the saved answers: one
  question can occur in several sections.
- With a view for each viewpoint the same review is complete, and the ten notes remain.

### Results of earlier builds

A version 1 file of an earlier build may have `gaps` and `unavailableQuestions` only. A result
written before a review could be complete records the excluded questions in the state `incomplete`.
It stays the draft it was written as, and `render` writes it with `--allow-partial` only.

## Exit codes

| Exit | `generate` and `render` |
| --- | --- |
| 0 | A complete document for the requested selection or section. A review is complete with a view for each viewpoint the template presents, whatever no project review asks. |
| 1 | A failed check before the run, missing consent to a draft, a failed query, a broken layout or an output error. For `render`, also a result that disagrees with itself, with `--sha256` or with the definitions. |
| 2 | A wrong command line. |
| 3 | A partial draft, written with `--allow-partial`. Review the missing evidence and the answers that are not available before approving it. |
| 4 | An unsupported format, template or query policy. |

`list` and `inspect` exit 0 when the report was written, 1 for input that cannot be read and 2 for
a wrong command line.

A failure leaves an existing file as it was. Only a complete document or a draft that was asked for
replaces the destination.

A run with [explicit files](../authoring/explicit-files.md#formats-and-results) has its own table.
