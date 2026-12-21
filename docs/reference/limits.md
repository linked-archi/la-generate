# Limits

`generate` and `render` do their work in a separate Java process, started by the launcher or by the
single JAR. Each request has its own counters.

| Resource | Limit |
| --- | --- |
| Model file | 64 MiB |
| Review index | 8 MiB |
| Each file of an `--assets` stage | 64 MiB |
| A module's `module.json` | 1 MiB |
| Each other file of a module | 64 MiB |
| Saved result given to `render` | 64 MiB |
| Each `SELECT` or `ASK` | 30 seconds. A `SELECT` also has limits of 10,000 rows and 16 MiB of RDF values. |
| All `SELECT`s of a run together | 100,000 rows, 1,000,000 cells and 64 MiB of RDF values, with those of inspection, of definition lookups and of labels |
| Worker | Five minutes and a Java heap of at most 512 MiB. A smaller heap for the launcher lowers the worker's too. |
| Document | 64 MiB of UTF-8 output, with the block at its top |

Cells without a value count towards the cell limit. RDF values are measured in UTF-8, before they
are formatted for display. The heap cap does not include the overhead of the Java process or the
launcher: count both processes when you decide how many runs to start at once.

`list` and `inspect` run in the calling process, with the same checks of local input and queries.

## When a limit is passed

A limit that is passed stops the run and nothing is published, also with `--allow-partial`. The
diagnostic says which:

| Code | Cause |
| --- | --- |
| `run-limit` | The limits of the run together, the heap or the five minutes |
| `query-failed` | One query |
| `output-limit` | A document larger than 64 MiB |
| `worker-failed` | The worker ended abnormally or gave an invalid answer |

Try a smaller selection or an excerpt of one section.

## How a document is written

The worker writes into a private directory beside the destination. The launcher checks the exit
status, the consent to a draft, the byte count and the SHA-256 before it replaces the destination
in one step. Use Ctrl+C to cancel: a normal shutdown stops a blocked worker and removes its staging
files. A launcher that is killed can leave them behind.

## What is read

The generator builds a fresh graph for a review before it runs a query or looks up a label.

- For a question that reads `arch:ModelDataset`, the default graph holds the selected model data
  only. A published question can also look up `skos:prefLabel` and `arch:isAbstractClass` in named
  graphs built from the verified metamodel. That keeps inferred abstract types out of counts.
- A question that reads `arch:ModelAndMetamodelDataset` gets the selected data and the verified
  facts together.
- The names of the graphs of the input file are never exposed.

Remote services, external query datasets and automatic loading of images are off. Original
diagrams and PDF are not supported.
