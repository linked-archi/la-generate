# Release your own module

A module is how an organization gives la-generate templates, questions and layouts of its own,
beside the ones the distribution holds. It is a folder: no stage to assemble, nothing to build, and
la-generate writes nothing into it. Every document made with it names the module and its digest,
so a reader can tell which version of your definitions asked the questions.

The examples below use the synthetic module in `examples/modules/acme-services` of the
distribution. Run them from the distribution directory, with its `bin` on PATH.

## The folder

```text
acme-services/
├── module.json
├── acme-services-metamodel.ttl
├── acme-services-onto.ttl
├── acme-services-questions.ttl
├── acme-services-deliverable-templates.ttl
└── layouts/
    └── service-brief.md.hbs
```

The module's files are `module.json`, the Turtle files it names and every layout (`.hbs`) under the
folder. A README or a hidden file is not one of them, and is never read.

`module.json` is the manifest of Linked.Archi's modules:

```json
{
  "id": "acme-services",
  "version": "1.0.0",
  "requires": ["meta-core"],
  "assets": [
    {"file": "acme-services-metamodel.ttl", "namespace": "https://example.org/acme-services/metamodel#"},
    {"file": "acme-services-onto.ttl", "namespace": "https://example.org/acme-services/onto#"},
    {"file": "acme-services-questions.ttl", "namespace": "https://example.org/acme-services/questions#"},
    {"file": "acme-services-deliverable-templates.ttl", "namespace": "https://example.org/acme-services/deliverable-templates#"}
  ],
  "review": {"questions": ["https://example.org/acme-services/questions#services"], "selects": ["f86942cef416957b2298d053b2413e30dfe68d2b7c4045bfd80dfe401410fd90"]}
}
```

The [command reference](../reference/commands.md#module-check) describes each field. The file
ending in `-metamodel.ttl` is the module's manifest: the `arch:Metamodel` a model names with
`arch:modelConformsToMetamodel` to use the module, with its templates and question sets. Templates
and questions are written as on [the questions page](questions.md); a layout as on
[the layouts page](layouts.md), with its path relative to the template file.

## Check it

`module check` reads the folder as a run would, checks its templates, questions and layouts without
a model, and prints the module's files and its digest:

```bash
la-generate module check examples/modules/acme-services
```

```text
668a1553e7e5196f3004cb1f0a9435875273d04b7989c0e83d297d86f99697e0  acme-services-deliverable-templates.ttl
e9da9e78a85a2d5f83a120cf9cef6d41543ab34a2b0613bc7050b525b34fcfc3  acme-services-metamodel.ttl
04ff3dca0ec1b0631e8ea662da272868d2d2335b6fabd807c82a6da4362f62fc  acme-services-onto.ttl
4380d12496ec0a4ac0525350d9229b5786dec4bee00c114c157222335fe22864  acme-services-questions.ttl
84c098a55c67c84fb0b580b1f075813193413147271b6bd07fbedd8e81346173  layouts/service-brief.md.hbs
9266d3eff6e1e6a30eb4dd1edd339dadd0acd787524ee76dca82fd83145e501e  module.json

Module acme-services 1.0.0  SHA-256 8fb672065949de5266c75122f26f42a5368d31df49895396cd62fd185d150120
Metamodels  https://example.org/acme-services/metamodel#AcmeServicesMetamodel
Requires  meta-core
Service Brief  https://example.org/acme-services/deliverable-templates#ServiceBrief
  Formats  markdown, html  Layout  layouts/service-brief.md.hbs
Approved for a review  1 question, 1 inline SELECT
Checked without a model. A run checks what depends on one.
```

Run it before each release of the module, and in the module's own pipeline. What depends on a
model, its members, views and the values of parameters, is left to the run.

## Publish the digest

The digest is the SHA-256 of the listing above: one line for each file, sorted by path. It changes
with any byte of any file, `module.json` and its version included. Publish it with each version,
where those who issue documents find it, for example in the release notes of the module.

Anyone can compute it again without la-generate (with `shasum -a 256` in place of `sha256sum` on
macOS):

```sh
cd examples/modules/acme-services
sha256sum module.json *.ttl layouts/*.hbs | LC_ALL=C sort -k 2 | sha256sum
```

## Give it to a run

Give the folder with `--module`, to `list`, `inspect`, `generate` and `render`. A model that conforms
to the module's metamodel is offered its templates beside the distribution's:

```bash
la-generate list --model examples/modules/services.ttl --module examples/modules/acme-services \
  | grep 'Service Brief \[ready\]'
mkdir -p out
la-generate generate --model examples/modules/services.ttl --module examples/modules/acme-services \
  --template ServiceBrief --whole-model --meta '{"date":"2026-12-21"}' --output out/service-brief.md
```

Without `--module`, the run is refused: the model names a metamodel that no definitions given
define. A module given to a model that does not conform to it changes nothing, not even the
document's request.

## Pin it

Who issues documents can refuse any module but the one released, with `--module-sha256 id=SHA256`.
A pinned run is refused when a file has changed since the digest was published:

```bash
digest=8fb672065949de5266c75122f26f42a5368d31df49895396cd62fd185d150120
la-generate generate --model examples/modules/services.ttl \
  --module examples/modules/acme-services --module-sha256 "acme-services=$digest" \
  --template ServiceBrief --whole-model --meta '{"date":"2026-12-21"}' --output out/pinned.md
```

## What the document shows

The issue block names each module the run read, after the Assets line, with its version and digest:

```text
- Assets `fe62b2ca19ec0445fb75e195497e29c75853c2d852895450b17b71a065207ab3`
- Module acme-services 1.0.0 `8fb672065949de5266c75122f26f42a5368d31df49895396cd62fd185d150120`
- Request `adf2d87113774e4d9c80ced2661bf59e9f0d7b5dfeda5f9e3006b3542c4509f0`
```

The digest is part of the request: another version of the module, or the same version with one
file changed, gives another request ID. A [saved result](../guide/saved-results.md) names the
modules it read, and `render` writes it only with each of them given, at the same digest.

## Approve questions for a project review

A [project review](../guide/reviews.md) asks only the questions that are approved for a review.
Without an approval a question of your module is counted as not asked, as one that needs a
whole-model review, and an inline SELECT of your template stops the review. `review` in
`module.json` approves your module's own questions by IRI, and the inline SELECTs of its own
templates by the SHA-256 of their text, which `inspect --json` gives as a section's `queryDigest`.

Approve a question only when its answer within a review's selection is true of the selection: a
question that counts or lists the selected members is; one whose answer needs the whole model, an
absence or a total, is not.

```bash
la-generate generate --model examples/modules/services.ttl --module examples/modules/acme-services \
  --scope-file examples/modules/scopes.json \
  --project https://example.org/acme/booking-rework --cycle https://example.org/acme/b1 \
  --template ServiceBrief --meta '{"date":"2026-12-21"}' --output out/booking-review.md --json \
  > out/booking-review.json
grep -F -- '- Review approvals: acme-services 1.0.0' out/booking-review.md
```

The review lists only the service under review, and names whose approvals let it ask:

```text
- Approved views (0) None
- Review approvals: acme-services 1.0.0
```

The receipt lists them too, as `reviewApprovals`. A review that the distribution's approvals alone
let ask names none.

## Build on Linked.Archi's metamodels

`requires` names the Linked.Archi modules yours builds on, by id, such as `meta-core` or
`meta-archimate`. A question that reads another metamodel's ontology names it with
`arch:requiresMetamodel`. Then import that metamodel in your manifest, so that a check without a
model, and a run on a model that does not name it, load it. A module whose questions read decision
records would import the Architecture Decisions metamodel:

```turtle
<https://example.org/acme-services/metamodel#>
    a owl:Ontology ;
    owl:imports <https://meta.linked.archi/core#>,
        <https://meta.linked.archi/arch-decision/metamodel#> .
```

## Start from a metamodel made in Metamodel Studio

[Metamodel Studio](https://linked-archi.github.io/metamodel-studio/) generates a metamodel as a
folder of Turtle documents, and [la-gram](https://app.linked.archi/la-gram/) loads that folder to
model with it. la-generate needs the same documents for a model that conforms to the metamodel.
Without them it refuses the model, with "Unknown metamodel" and the metamodel's IRI.

The folder becomes a module when it holds a `module.json`, which the studio does not write. List
each Turtle document under `assets`, with the namespace it declares as
`vann:preferredNamespaceUri`, and name under `requires` the Linked.Archi modules the metamodel
builds on. This is the `module.json` for the studio's Cloud Platform starting point, which extends
ArchiMate 4.0:

```json
{
  "id": "cloudplatform",
  "version": "0.1.0",
  "requires": ["meta-core", "meta-archimate"],
  "assets": [
    {"file": "cloudplatform-metamodel.ttl", "namespace": "https://meta.example.org/cloudplatform/metamodel#"},
    {"file": "cloudplatform-onto.ttl", "namespace": "https://meta.example.org/cloudplatform/onto#"},
    {"file": "cloudplatform-shapes.ttl", "namespace": "https://meta.example.org/cloudplatform/shapes#"},
    {"file": "cloudplatform-tax.ttl", "namespace": "https://meta.example.org/cloudplatform/tax#"},
    {"file": "cloudplatform-viewpoints.ttl", "namespace": "https://meta.example.org/cloudplatform/viewpoints#"},
    {"file": "cloudplatform-notation.ttl", "namespace": "https://meta.example.org/cloudplatform/notation#"}
  ]
}
```

`module check` then lists the six documents and `module.json`. With the folder given as
`--module`, la-generate accepts the model, and `list` shows the distribution's templates for it,
here those of the core and of ArchiMate 4.0. The README and the project file that the studio
writes into the folder are not the module's files.

`la-studio generate` writes its documents again, so a line added to one of them by hand is lost.
It leaves `module.json` as it is. Keep templates and questions of your own in a second module,
whose manifest the model also names, and give both folders with `--module`.

la-gram's [upload of a folder](https://app.linked.archi/la-gram/docs/guide/metamodels/#upload)
loads the metamodel and leaves `module.json` out, so one folder serves both tools.

## What a module may not do

- Describe an IRI outside the namespaces `module.json` declares, or any IRI of
  `https://meta.linked.archi/`. Two modules given together may not share a namespace.
- Take an `id` starting with `meta-`: that is how Linked.Archi names its modules.
- Approve a question or an inline SELECT that is not its own.
- Hold a link, a file outside its folder, or a file that is missing. `module.json` may be 1 MiB,
  each other file 64 MiB: see [the limits](../reference/limits.md).

What the module defines is read from its folder at each run. To try a template before it has a
`module.json`, use [explicit files](explicit-files.md).
