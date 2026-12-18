# Your first document

The distribution has a small example in `examples/reviews/`: one retail architecture model in which
two projects, Checkout and Returns, both use a Payment API. Run the commands of this page in the
unpacked distribution, with `la-generate` on `PATH` as [Install](install.md) describes.

## See what the model supports

```bash
la-generate list --model examples/reviews/architecture.trig
```

`list` reads the model and names the metamodel it conforms to, here ArchiMate 4.0. It then lists
each deliverable template of that metamodel with its readiness, its formats, its inputs and, for
each viewpoint the template presents, the views of the model that follow it. It ends with:

```text
Static inspection only. No document queries were run.
```

The model has seven templates. Five are `incomplete`: the example's three views follow one
viewpoint, and each template presents more. The two Change Impact Assessments are `blocked` until
they are told which element to assess, with `--param focus=IRI`.

## Write one section

A document can be issued for one section. Section 5 of the Architecture Definition Document asks
two questions about the ArchiMate domains. Here it is issued for the review `r1` of the Returns
project, which is one of three reviews the example describes in `scopes.json`.

```bash
base=https://example.org/retail
la-generate generate --model examples/reviews/architecture.trig \
  --scope-file examples/reviews/scopes.json --project "$base/returns" \
  --cycle "$base/r1" --template ArchitectureDefinitionDocument \
  --section 5 --format html --output returns-section5.html
```

It prints one line and exits 0.

```text
complete [html] returns-section5.html · 0 questions not asked
```

Open `returns-section5.html` in a browser. It starts with a block that says what the document is:
complete, section 5 only, the model and the digest of its file, the template, the project and
its review with their changes, read-only context and approved views, and the identifier of this
request. [Read an issued document](guide/issued-document.md) explains each line.

Below the block, the section lists the review's view and answers its two questions. The second has
no rows and says so: "None in this review."

## Write the whole document

The whole Architecture Definition Document presents seven viewpoints. The example model has views
for one of them, so the document is refused.

```bash
code=0
la-generate generate --model examples/reviews/architecture.trig \
  --template ArchitectureDefinitionDocument --format html \
  --output architecture.html || code=$?
test "$code" -eq 1
test ! -e architecture.html
```

The message names each viewpoint without a view and ends "Use --allow-partial for a marked draft."
No file is written. `landscape-views.trig` holds views for the other six viewpoints. With them the
document is complete.

```bash
cat examples/reviews/architecture.trig examples/reviews/landscape-views.trig > landscape.trig
la-generate generate --model landscape.trig \
  --template ArchitectureDefinitionDocument --format html \
  --output architecture.html
```

```text
complete [html] architecture.html · 0 questions not asked
```

A complete document can still hold findings: a question such as "Which elements appear in no
view?" lists what it found, and the table at the top counts the sections with findings.

## With your own model

Give `--model` your own RDF file: Turtle, TriG, N-Quads or N-Triples.

- The file holds one `arch:Model`. If it holds several, add `--param model=IRI`.
- The model names its metamodel with `arch:modelConformsToMetamodel`. ArchiMate 3.2 and 4.0 are
  in the distribution, and so is the Architecture Decisions extension. For a model without that
  statement add `--manifest IRI`. For another metamodel see
  [Use another metamodel](guide/other-metamodels.md).
- Elements and relationships state their model with `arch:inModel`, and a view names its viewpoint.
  Models written by la-gram and the Linked.Archi converters do.

Start with `list`, then follow [Find a template](guide/templates.md) and
[Generate a document](guide/generate.md).
