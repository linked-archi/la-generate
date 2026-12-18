# Use another metamodel

The distribution holds the definitions of Linked.Archi Core and ArchiMate 3.2 and 4.0. A model of
another metamodel, or one that uses templates and layouts of your own, is read with a **stage**: a
directory of definitions that was assembled and verified beforehand, given with `--assets`.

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

- A project review asks only questions of Core and ArchiMate that are approved for a review. A
  template of another metamodel runs on the whole model.
- A [saved result](saved-results.md) names the definitions it was made from. Give `render` the same
  stage.
- Each file of the stage may be 64 MiB at most. See the [limits](../reference/limits.md).

To try a template or a layout while you write it, without a stage, use
[explicit files](../authoring/explicit-files.md).
