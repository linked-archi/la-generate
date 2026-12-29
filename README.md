# la-generate — Linked.Archi Deliverable Generator

Generate Markdown, HTML and structured JSON from an RDF architecture model. A template describes
the sections in reading order. Each section can ask model questions, run an inline
SPARQL query, list the views for a viewpoint or present a narrative. Handlebars
layouts turn the results into a document.

## How It Works

```
  deliverable template            question sets            model + metamodel
  (sections, concerns,            (arch:ModelQuestion)     (Turtle, TriG, N-Quads)
   sectionAsks, parameters)               │                        │
           │                              ▼                        ▼
           └──────────────►  pre-bind ?model, ?viewpoint, parameters with VALUES
                             probe for the metamodel each question reads
                             ask in order · report what cannot be asked
                                          │
                                          ▼
                             JSON context ──► Handlebars layout ──► .md / .html
```

A section that asks questions answers the concerns it names. A finding question
with no answers reads "None found"; a question that cannot be asked — a parameter
not given, a metamodel not loaded, a question set not loaded — is reported with
the reason, never left out. The views that follow the section's viewpoint are
listed with the elements each shows, also in a section that asks no question.

## Quick Start

With an extracted distribution ZIP and Java 25 on PATH, run the following
in the distribution directory. It contains the offline assets, the review
example, the documentation and the JSON schema. The example produces one complete section.

```bash
base=https://example.org/retail
bin/la-generate generate --model examples/reviews/architecture.trig \
  --scope-file examples/reviews/scopes.json --project "$base/returns" \
  --cycle "$base/r1" --template ArchitectureDefinitionDocument \
  --section 5 --format html --output returns-section5.html
```

Each [release](https://github.com/linked-archi/la-generate/releases) has the ZIP, the single JAR
and their SHA-256.
To build it from source, run `./gradlew distZip`. It appears in `build/distributions/`.

## Documentation

The documentation of the latest release is published at
<https://linked-archi.github.io/la-generate/>. Its pages are in [`docs/`](docs/index.md), and in the
distribution ZIP.

| To | Read |
|---|---|
| Install the tool | [Install](docs/install.md) |
| Produce a document from the bundled example | [Your first document](docs/first-document.md) |
| See which documents a model supports | [Find a template](docs/guide/templates.md) |
| Generate from a model: sections, inputs, formats, drafts | [Generate a document](docs/guide/generate.md) |
| Issue a document for one project of a shared model | [Review one project](docs/guide/reviews.md) |
| Understand the block at the top of a document | [Read an issued document](docs/guide/issued-document.md) |
| Save the answers and write them as Markdown or HTML later | [Keep the result and write it again](docs/guide/saved-results.md) |
| Call it from a script or a CI job, also on Windows | [Run it in a pipeline](docs/guide/automation.md) |
| Read a model of another metamodel | [Use another metamodel](docs/guide/other-metamodels.md) |
| Write a template or a layout | [Deliverables that ask questions](docs/authoring/questions.md), [Section queries and layouts](docs/authoring/layouts.md) |
| Give documents of your organization's own templates, questions and layouts | [Release your own module](docs/authoring/modules.md) |
| Call it with explicit files or an endpoint, and move to the model commands | [Explicit files or an endpoint](docs/authoring/explicit-files.md) |
| Look up an option | [Commands and options](docs/reference/commands.md) |
| Look up a template, a diagnostic, an exit code or a limit | [Templates and formats](docs/reference/templates.md), [Readiness, diagnostics and exit codes](docs/reference/diagnostics.md), [Limits](docs/reference/limits.md) |
| Read the structured result from another tool | [The JSON result](docs/reference/result.md) |

## Build and Test

Install JDK 25 for RDF4J 6.1 and set `JAVA_HOME` and PATH to use it. The Gradle
wrapper uses an installed JDK. `checkJar`, `checkDistribution` and `checkDocs` also need
Python 3 on PATH.

```bash
./gradlew test shadowJar checkJar checkDistribution checkDocs
java -jar build/libs/la-generate-0.4.1-all.jar --help
```

`test` checks the bundled fixture hashes and compares generated Core and ArchiMate
documents to the Markdown in `src/test/resources/golden/`. `checkJar` exercises
Turtle, TriG, N-Triples and N-Quads through the distribution JAR, inspects all three
reviews offline and checks complete, partial, failed and unsupported runs and
the complete Returns review against
`src/test/resources/golden/run-status.json`. It then writes the saved excerpt as
Markdown and HTML with `render`.

`checkDistribution` unpacks the ZIP under a long path with a space in it and runs 21
requests through its launcher with Java alone: documents of the whole model and of a
review in each format, a draft, an excerpt and its rendering, refusals, names outside
ASCII and a request in an argument file. It records each exit status and digest in
`build/reports/distribution.json`. The workflow runs the same check on Linux, macOS and
Windows and holds every document to the bytes written where the ZIP was built:

```bash
python3 ci/check_distribution.py la-generate-0.4.1.zip --expect distribution.json
```

### From a checkout, with explicit files

With JDK 25 on PATH and `JAVA_HOME` set, run the following from the checkout.
The example uses bundled ArchiMate 4.0 test data and writes
`ArchitectureDefinitionDocument.md` and `ArchitectureDefinitionDocument.html`
in `build/example/`.

```bash
./gradlew shadowJar
meta=src/test/resources/meta
am="$meta/modelingLanguages/archimate/4.0"
java -jar build/libs/la-generate-0.4.1-all.jar \
  --template-file "$am/archimate4-deliverable-templates.ttl" \
  --template-id ArchitectureDefinitionDocument \
  --data "$meta/examples/archimate4-questions-example.ttl" \
  --data "$meta/core/core-onto.ttl" --data "$meta/core/core-questions.ttl" \
  --data "$meta/core/core-viewpoints.ttl" --data "$am/archimate4-onto.ttl" \
  --data "$am/archimate4-viewpoints.ttl" --data "$am/archimate4-questions.ttl" \
  --format all --output-dir build/example
```

To use a converted model, replace the example Turtle file with your model file.
Use the corresponding metamodel, viewpoints and question sets for its language and
version. To run `ChangeImpactAssessment`, choose `--format markdown` and supply
`--param focus=IRI`. Add `--param from=IRI --param to=IRI` for a plateau comparison.

### Build the documentation

The pages in `docs/` are built with MkDocs Material into `build/docs-site/`. The versions are
pinned in `requirements-docs.txt`.

```bash
python3 -m venv build/docs-venv
build/docs-venv/bin/python -m pip install -r requirements-docs.txt
build/docs-venv/bin/mkdocs build --strict
build/docs-venv/bin/mkdocs serve
```

`./gradlew checkDocs` holds the pages to the installed distribution. The help text in
`docs/reference/commands.md` has to be what each command prints. Every `bash` block of the pages
listed in `ci/check_docs.py` is run, in order, in a copy of the distribution's examples: write an
example there so that it runs from the distribution directory, and fence one that is only an
illustration as `sh`. Links between pages have to name a file.

The Documentation workflow builds the site for every change. It publishes the pages of the latest
release, so that the files they name are on the releases page: when the verification of a release
tag passes, which is when the release has its files, and when the workflow is run by hand on
`main`. Both build the tree of the latest release's tag, so a change to the pages reaches the site
with the next release. MkDocs and its theme are installed in the versions `requirements-docs.txt`
has on `main`. To publish a security fix in one of them, change its version on `main` and run the
workflow by hand. Publishing needs GitHub Pages enabled for the repository, with GitHub Actions as
its source. The site loads nothing from another host: no web fonts, no `repo_url`.

### Check the full catalogue

Use Git and Python 3.12 or later. These commands fetch the revisions in
`gradle/meta.properties` and assemble the inputs outside the checkout.

```bash
work="$(mktemp -d)"
python3 -m venv "$work/venv"
py="$work/venv/bin/python"
"$py" -m pip install pyoxigraph==0.5.13 jsonschema==4.25.1
./gradlew checkJar
"$py" ci/check_schema.py
"$py" ci/prepare_meta.py "$work/stage"
./gradlew qualifyMeta -Pmeta="$work/stage/tree"
./gradlew installDist
build/install/la-generate/bin/la-generate list --assets "$work/stage" \
  --model "$work/stage/tree/examples/custom-metamodel/example-model.ttl"
build/install/la-generate/bin/la-generate generate --assets "$work/stage" \
  --model "$work/stage/tree/examples/custom-metamodel/example-model.ttl" \
  --template ServiceCatalog --format markdown --output "$work/service-catalog.md"
```

To use existing local Git objects, append `--local /path/to/parent` to the
`prepare_meta.py` command. That directory must contain `meta-index` and the
`meta-*` module checkouts at the pinned revisions.

Compare `build/reports/catalogue.tsv` with `src/test/resources/catalogue.tsv`.
The report records section keys, question counts (`Q`), view counts (`V`), inline
row counts and narrative sections. It checks both document formats and records
known missing layouts, omitted datasets and sectionless templates. A passing run
means the results match the reviewed catalogue. Some templates still have gaps.
`build/reports/catalogue-cells.tsv` records projected columns, columns used by each
layout and a digest of inline results. Compare it to `src/test/resources/catalogue-cells.tsv`.
The Cloud Platform example lists two custom templates and three from Core.
The Service Catalog has 5 services, 6 event dependencies and 5 deployment rows.
The suite also compares Core and ArchiMate questions to the two pinned
`*.expected.tsv` files. It checks 97 expected column sets.

### Compare the published kernel

After `qualifyMeta`, run the following with Node.js 24 and npm. These dependencies
are only for verification. The CLI runs on Java alone.

```bash
npm --prefix ci/kernel ci --ignore-scripts --no-audit --no-fund
npm --prefix ci/kernel test
```

The check uses the published `@linked.archi/kernel` 0.1.12 loader, question builder
and store. It verifies shared asset hashes and the seven template identities for
each ArchiMate version. The editor loader skips the template document, so the check
reads all four individual references from the manifest graph and resolves them
alongside the three Core templates in a separate store.

`build/reports/question-cases.json` contains the JVM results for 134 distinct
question and binding combinations. `build/reports/kernel-parity.tsv` records 536
comparisons using named and merged graphs, with and without extra inferred types.
The checks preserve duplicate rows and ignore row order and the order of outgoing
links. The kernel returns lexical literal values. A second query against its quads
in Oxigraph checks datatypes and language tags.

The `emptyOutgoing` column counts one specific difference in the Core and ArchiMate 4
`viewpoint-scope` questions. When no outgoing link exists, RDF4J returns an empty
string and Oxigraph leaves the aggregate unbound. The comparison accepts this
difference only for that column. Generated documents retain the original JVM values.

### Refresh the test inputs

In a disposable checkout, propose a new lock from the committed local revisions
using a fresh output directory.

```bash
"$py" ci/prepare_meta.py "$work/new-stage" --local /path/to/parent --update-lock
```

Review the lock and the upstream changes before running
`./gradlew syncMeta -Pmeta="$work/new-stage/tree"`. This verifies all
selected fixture hashes before copying any file. Review the fixture diff and
run the tests. Only after approving changes to generated text, use
`./gradlew test -Pgolden.update=true` and inspect the new goldens. Review catalogue
changes separately and rerun the normal tests and catalogue check without update mode.

### Input provenance

The bundled assets and test fixtures preserve the [Core](https://github.com/linked-archi/meta-core/blob/main/LICENSE.md),
[ArchiMate](https://github.com/linked-archi/meta-archimate/blob/main/LICENSE.md) and
[Architecture Decisions](https://github.com/linked-archi/meta-extensions/blob/main/LICENSE.md)
licence declarations, credits and rights notices in the Turtle files. The two
question models come from [Meta's examples](https://github.com/linked-archi/meta-index/tree/main/site/examples).
The exact revisions and checksums are in [the lock](gradle/meta.properties).
The optional D3 demo fetches D3 v7 from `d3js.org` in the browser.

### Publish a release

The version is set in `build.gradle.kts`. `Main.kt` repeats it, and a test holds the two together.
`ci/check_release.py` holds the first section of `CHANGELOG.md` to that version, and the file names
of the distribution in this README and in `docs/`. The workflow runs it for every change.

To release, give the version its date in the changelog, `## <version> — 2026-01-31` in place of
`## <version> — unreleased`, and push the tag `v<version>` of that commit.
`python3 ci/check_release.py v<version>` says beforehand whether the checkout is ready for the tag.

The workflow refuses a tag that names another version, or a version without a date. It then
verifies the commit as it does every change, runs the ZIP on Linux, macOS and Windows, and
publishes a GitHub release with that ZIP, the single JAR and `SHA256SUMS`. A release that exists
is not replaced: a correction gets a new version.

## Project Structure

```
src/main/kotlin/archi/linked/generate/
  Main.kt              — CLI (Picocli)
  CatalogueCommand.kt  — list, inspect and generate
  RenderCommand.kt     — render: a saved result written as a document
  ModuleCommand.kt     — module check: an organization's module checked without a model
  Modules.kt           — an organization's module: module.json, its files, listing and digest
  DocumentEngine.kt    — model-driven execution and document results
  DocumentIds.kt       — shared version 1 request, section and occurrence hashes
  DocumentReader.kt    — typed results, identities and displayed text from saved version 1 JSON
  ResultTable.kt       — RDF terms and blank node scopes for a single result
  ReviewDataset.kt     — restricted graph and question policy
  ModelInput.kt        — model selection and conformance
  MetaAssets.kt        — offline manifest and asset resolution
  ReviewScopes.kt      — review membership, evidence and overlaps
  Inspection.kt        — static checks and machine-readable report
  Model.kt             — Templates, sections, answers, the rendering context
  TemplateLoader.kt    — Loads arch:DeliverableTemplate: sections, sectionAsks in order, parameters
  Questions.kt         — Reads model questions; builds the query sent; metamodel probes
  ContextAssembler.kt  — Resolves parameters, asks questions, runs section queries
  Labels.kt            — Names resources: labels, compact IRIs
  GraphSource.kt       — RDF4J: local files read as one graph, or a SPARQL endpoint
  RendererPipeline.kt  — Format checks, layout resolution and rendering

src/main/resources/
  templates/questions.hbs, questions-html.hbs — ordered section layouts
  templates/*.hbs      — bundled layouts for section-query templates
  d3-interactive.html  — Built-in D3 force graph template

docs/                  — the documentation, built with MkDocs (mkdocs.yml)
ci/                    — checks of the packaged JAR, the distribution, the schema, the documentation and the version

src/test/resources/
  meta/                — pinned Meta inputs for local tests
  golden/              — each ArchiMate and core template, generated from meta's questions examples
```

## Licence

The generator is available under the [Apache License 2.0](LICENSE).
See [NOTICE](NOTICE) for attribution and the terms specific to the semantic assets.
ArchiMate is a registered trademark of The Open Group in the United States and other countries.
