# Find a template

`list` and `inspect` tell you which documents a model supports and what each still needs. Both run
offline and read the declared dependencies and the available evidence. Neither asks a document
question or runs an inline query: use `generate` with the same selection for that.

The examples run in the unpacked distribution.

## List the templates

```bash
la-generate list --model examples/reviews/architecture.trig
```

For each template of the model's metamodel, `list` prints its name and readiness, its IRI, the
formats it declares, the inputs it takes and, for each viewpoint it presents, the views of the
model that follow it. A dash stands for a viewpoint without a view. The lines after that say what
is missing.

```text
Architecture Definition Document [incomplete]  https://meta.linked.archi/archimate4/deliverable-templates#ArchitectureDefinitionDocument
  Formats  markdown, html  Source  https://meta.linked.archi/archimate4/metamodel#ArchiMate4
  Inputs  model
  https://meta.linked.archi/archimate4/viewpoints#LayeredViewpoint  https://example.org/retail/c1-view, …
  https://meta.linked.archi/archimate4/viewpoints#OrganizationViewpoint  —
  missing-view  Provide a matching view for https://meta.linked.archi/archimate4/viewpoints#OrganizationViewpoint.
```

With a [review index](reviews.md), `list` also shows each review with its changes, context and
approved views, and the changes that another review has to look at.

```bash
la-generate list --model examples/reviews/architecture.trig \
  --scope-file examples/reviews/scopes.json
```

## Inspect one template

`inspect` checks one template for one selection and one format. It adds the sections in order with
the questions each asks, and the layout that would be used.

```bash
base=https://example.org/retail
la-generate inspect --model examples/reviews/architecture.trig \
  --scope-file examples/reviews/scopes.json \
  --project "$base/checkout" --cycle "$base/c1" \
  --template ArchitectureDefinitionDocument --format html
```

Expect one approved Layered view and six `missing-view` lines.

- `--template` takes a full IRI or a local name that is unique among the templates. Two templates
  are called `ChangeImpactAssessment`: choose one of the two IRIs that `list` prints.
- `--section N` checks one section.
- `--format markdown` or `--format html` checks that output.
- `--param name=IRI` gives an input, once for each name.

## What readiness means

| Readiness | What to do |
| --- | --- |
| `ready` | Generate. The static checks passed. The answers still need reading. |
| `incomplete` | A view is missing for a viewpoint the template presents. Draw it, or ask for a marked draft. |
| `blocked` | Resolve what the lines name: an input, a selection or a problem with the definitions. |
| `unsupported` | Choose another format or template. |

A review is `ready` although no project review asks some of its questions. Those are listed as
"Not asked in a project review" and do not count. See
[what a review can establish](reviews.md#what-a-review-can-establish). The
[reference](../reference/diagnostics.md) lists every state and code.

## How the model and its inputs are read

- `--model` takes one local RDF file. If it holds several `arch:Model` individuals, add
  `--param model=IRI`. The model's `arch:modelConformsToMetamodel` names its metamodel. Use
  `--manifest IRI` only for a model without that statement.
- The definitions come from the verified assets, never from the model file: the metamodel, the
  viewpoints, the templates and the questions. The model supplies its own elements, relationships
  and views. The distribution holds Core, ArchiMate 3.2 and 4.0 and the Architecture Decisions
  extension. For others, see [Use another metamodel](other-metamodels.md).
- A template declares its inputs as parameters. Give one IRI for each, under the local name of the
  parameter's `sh:path`: `--param focus=IRI` for `arch:focus`. Inspection checks for a missing or
  repeated input, a required input, the counts, the node kind and the class. Only the verified
  definitions supply superclass links. A review checks that the value is one of its members before
  it looks up a type.
- An input that is a literal, and a SHACL constraint the tool does not recognise, cannot be checked
  here. Correct the declaration or choose another template.

## The report as JSON

Add `--json` to either command for a version 1 report with the model and asset digests, the
revisions of the definitions, the bindings, the scope, and each template with its evidence, gaps
and diagnostics.

```bash
la-generate inspect --model examples/reviews/architecture.trig \
  --scope-file examples/reviews/scopes.json \
  --project "$base/checkout" --cycle "$base/c1" \
  --template ArchitectureDefinitionDocument --format html --json > inspection.json
```

Exit 0 means that the report was written, not that the template is ready: read each template's
`readiness`. Input that cannot be read exits 1, and a mistake on the command line exits 2. Errors
go to the error stream.
