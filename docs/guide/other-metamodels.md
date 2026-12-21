# Use another metamodel

The distribution holds the definitions of Linked.Archi Core, of ArchiMate 3.2 and 4.0, and of the
Architecture Decisions extension. Core is read for every model. A model names the others it
follows with `arch:modelConformsToMetamodel`:

| Definitions | A model names |
| --- | --- |
| ArchiMate 4.0 | `https://meta.linked.archi/archimate4/metamodel#ArchiMate4` |
| ArchiMate 3.2 | `https://meta.linked.archi/archimate3/metamodel#ArchiMate3.2` |
| [Architecture Decisions](#the-architecture-decisions-extension), an extension | `https://meta.linked.archi/arch-decision/metamodel#ArchitectureDecisions` |

Templates, questions and layouts of your own are given as a **module**, a folder named with
`--module`: see [Release your own module](../authoring/modules.md). A model of another published
metamodel is read with a **stage**: a directory of definitions that was assembled and verified
beforehand, given with `--assets`.

```sh
la-generate list --assets stage --model model.ttl
la-generate generate --assets stage --model model.ttl \
  --template ServiceCatalog --format markdown --output service-catalog.md
```

## What a stage is

A stage is a directory with two entries:

| Entry | Holds |
| --- | --- |
| `inventory.json` | The digest of every file in the stage and the revisions they were taken from |
| `tree/` | The definitions: metamodels, viewpoints, templates, questions and layouts |

The tool checks every file it reads against the inventory and names the digest of the inventory in
each document, on the `Assets` line. Definitions never come from the model file.

## Assemble one from the published metamodels

The source of la-generate has the script that assembles the stage its own checks use, from the
published Linked.Archi metamodels at the revisions in `gradle/meta.properties`. It needs Git and
Python 3.12 or later.

```sh
git clone https://github.com/linked-archi/la-generate.git
cd la-generate
python3 -m venv venv
venv/bin/python -m pip install pyoxigraph==0.5.13
venv/bin/python ci/prepare_meta.py ../stage
```

To use Git objects you already have, add `--local /path/to/parent`. That directory holds the
`meta-index` and `meta-*` checkouts at the pinned revisions.

That stage has every published module and its examples. With the Cloud Platform example of a
custom metamodel:

```sh
la-generate list --assets ../stage \
  --model ../stage/tree/examples/custom-metamodel/example-model.ttl
la-generate generate --assets ../stage \
  --model ../stage/tree/examples/custom-metamodel/example-model.ttl \
  --template ServiceCatalog --format markdown --output service-catalog.md
```

`list` shows two templates of the custom metamodel and three of Core.

## What is different with a stage

- A project review asks only questions of Core and ArchiMate that are approved for a review, and
  those a module given approves of its own. A template of another metamodel runs on the whole
  model.
- A [saved result](saved-results.md) names the definitions it was made from. Give `render` the same
  stage.
- Each file of the stage may be 64 MiB at most. See the [limits](../reference/limits.md).

To try a template or a layout while you write it, without a stage, use
[explicit files](../authoring/explicit-files.md).

## The Architecture Decisions extension

An extension adds concepts to a model of a language. With the Architecture Decisions extension a
model keeps decision records beside its elements: decisions, the issues they answer, the options
that were weighed, and links from a record to the elements it concerns. The extension is in the
distribution, so such a model needs no stage. It names the extension beside its language. In the
example, `decisions.trig` adds that statement and one record to the model:

```turtle
ex:model arch:modelConformsToMetamodel admm:ArchitectureDecisions .
```

The extension defines concepts and relationships. It has no templates and no questions of its
own: `list` shows the templates of ArchiMate and Core, and the questions of Core about
relationships follow the links of a decision as they follow any other. The record says that
Refunds is paid through the Payment API. The impact assessment of Refunds is a draft here, because
the example has no view for its viewpoints:

```bash
mkdir -p out
cat examples/reviews/architecture.trig examples/reviews/decisions.trig > out/decisions.trig
code=0
la-generate generate --model out/decisions.trig \
  --template https://meta.linked.archi/core-deliverable-templates#ChangeImpactAssessment \
  --param focus=https://example.org/retail/refunds \
  --allow-partial --output out/refunds-impact.md || code=$?
test "$code" -eq 3
```

Among what Refunds is directly related to, the document lists the decision and the issue:

```text
| Direction | Relationship type | Other |
| --- | --- | --- |
| incoming | Related Concept | ADR 7: Refunds are paid through the Payment API |
| incoming | Serving | Payment API |
| outgoing | Associated Issue | Refunds wait for the nightly batch |
```

A project review reads its changes, its read-only context and its approved views. None of them
lists the record in the example, so the three reviews select what they did before.

Linked.Archi publishes the extension as a draft. Its terms can change with a later release of
la-generate.
