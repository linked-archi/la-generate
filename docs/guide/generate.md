# Generate a document

`generate` asks the questions of one template on one model and writes one document. The examples
run in the unpacked distribution.

## From the whole model

The example model has views for one viewpoint. `landscape-views.trig` adds a view for each of the
other six that the Architecture Definition Document presents.

```bash
mkdir -p out
cat examples/reviews/architecture.trig examples/reviews/landscape-views.trig > out/landscape.trig
la-generate generate --model out/landscape.trig \
  --template ArchitectureDefinitionDocument --format html \
  --output out/architecture.html
```

The command prints the state, the format, the file and how many questions were not asked, and
exits 0.

```text
complete [html] out/architecture.html · 0 questions not asked
```

A complete document can still hold findings. Read it.

## What the questions may read

| Selection | What the questions read |
| --- | --- |
| `--model FILE` | The single model in the file. A file with several models needs `--param model=IRI`. |
| Add `--scope-file INDEX --project IRI --cycle IRI` | Only that review's changes, its read-only context and its approved views. Both identifiers are needed. See [Review one project](reviews.md). |
| Add `--scope-file INDEX --whole-model` | All facts of the model. For a landscape review that is authorised separately. |

## One section

`--section N` writes one numbered section. The document says that it is an excerpt, and it is
complete when that section has what it needs.

```bash
la-generate generate --model examples/reviews/architecture.trig \
  --template ArchitectureDefinitionDocument --section 5 \
  --output out/section5.md
```

## Inputs

A template that is produced for something takes it as an input: the element whose change is
assessed, or two plateaus to compare. Give `--param name=IRI` once for each. `list` prints the
inputs of each template, and the definitions decide which are valid.

```sh
la-generate generate --model model.ttl \
  --template https://meta.linked.archi/core-deliverable-templates#ChangeImpactAssessment \
  --param focus=https://example.org/retail/payment --output impact.md
```

## Date, author and version

A document carries a date, and by default it is the day of the run. Fix it, and name an author and
a version, with `--meta`. The same request then gives the same bytes on any day.

```bash
la-generate generate --model out/landscape.trig \
  --template ArchitectureDefinitionDocument --format markdown \
  --meta '{"date":"2026-12-16","author":"Review team","version":"1"}' \
  --output out/architecture.md
```

## Formats

| `--format` | Writes |
| --- | --- |
| `markdown` | The document as Markdown. The default. |
| `html` | The document as one HTML page, where the template declares HTML. |
| `json` | The [structured result](saved-results.md): every answer with its typed values, and what the document was made from. |

`list` shows the formats of each template, and the [reference](../reference/templates.md) has the
table for the bundled ones. A format that a template does not declare exits 4 and leaves an
existing file as it was.

## Drafts

When a view is missing for a viewpoint the template presents, the document is refused: exit 1, a
message that names each gap, and no file. Ask for a marked draft with `--allow-partial`. It is
written, says "Partial draft" in its first line, lists its gaps, and the command exits 3.

```bash
code=0
la-generate generate --model examples/reviews/architecture.trig \
  --template ArchitectureDefinitionDocument --format html \
  --allow-partial --output out/draft.html || code=$?
test "$code" -eq 3
```

Check for exit 3 where a draft is expected, so that a failure is not taken for one.
`--allow-partial` covers missing evidence only. A missing input, a failed query or a broken layout
stops the run whatever is allowed.

## What happens to the file

Only a complete document, or a draft you asked for, replaces the file at `--output`. A refused or
failed run leaves an existing file as it was. The document is written beside the destination
first, checked against its digest and then moved into place in one step.

On a POSIX system a document that replaces a file keeps that file's permissions. A new document
gets the permissions of any file you create in that directory, so your `umask` decides who may
read it. A review document is often not for everyone: to keep a new one to yourself, set the mask
for that command.

```bash
(umask 077 && la-generate generate --model out/landscape.trig \
  --template ArchitectureDefinitionDocument --output out/private.md)
ls -l out/private.md
```

While it is written, the document is readable by you alone.

## Next

- [Review one project](reviews.md) of a shared model.
- [Keep the result](saved-results.md) and write it as Markdown or HTML later.
- [Run it in a pipeline](automation.md): receipts, exit codes and diagnostics.
