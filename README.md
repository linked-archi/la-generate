# la-generate — Linked.Archi Deliverable Generator

Generate Markdown and HTML architecture documents from RDF. A template describes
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

With JDK 25 on PATH and `JAVA_HOME` set, run the following from the checkout.
The example uses bundled ArchiMate 4.0 test data and writes
`ArchitectureDefinitionDocument.md` and `ArchitectureDefinitionDocument.html`
in `build/example/`.

```bash
./gradlew shadowJar
meta=src/test/resources/meta
am="$meta/modelingLanguages/archimate/4.0"
java -jar build/libs/la-generate-0.2.0-all.jar \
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

## CLI

| Option | Description |
|--------|-------------|
| `--template-file` | RDF file containing `arch:DeliverableTemplate` definitions |
| `--template-id` | Local name of the template (without namespace) |
| `--template` | Full template IRI (alternative to `--template-id`) |
| `--data` | An RDF file: the model, its metamodel, the question sets. Turtle, TriG, N-Quads or N-Triples. Repeatable |
| `--data-files` | Comma-separated RDF files, as `--data` |
| `--endpoint` | SPARQL endpoint holding the data (the files then only supply definitions) |
| `--param` | A value the deliverable is produced for, `name=IRI`. Repeatable |
| `--params` | JSON values for `$name` placeholders in section queries |
| `--hbs` | Explicit Handlebars layout for one format |
| `--templates-dir` | Local root for layouts referenced by the template |
| `--format` | `markdown` (default), `html`, `all`, or `d3` for the interactive HTML demo |
| `--output`, `-o` | Output file path |
| `--output-dir` | Output directory (for `--format all`) |
| `--meta` | JSON metadata: `{"author":"...","date":"...","status":"..."}` |
| `--section` | Generate only this section number |
| `--debug` | Verbose output, including every query as sent |

### Formats and results

`--format all` writes the declared subset of Markdown and HTML to `--output-dir`.
It reports skipped formats and fails if there is no supported declaration. Older
templates without format declarations accept a single format with a warning.
An explicit `--hbs` filename ending in `.html.hbs` or `-html.hbs` selects HTML when
`--format` is omitted. The D3 demo requires only inline query sections and an
HTML-capable template. Standalone Mermaid, PlantUML, D2 and PDF exports are unsupported.

| Exit code | Meaning |
|---|---|
| 0 | Documents written. Check any questions reported as “not asked” and their reasons. |
| 1 | Invalid input, missing parameter, failed query, invalid layout or output error |
| 2 | Invalid CLI usage |
| 4 | Unsupported format or template without sections |

Queries and rendering must succeed for all selected formats before output is written.
Each file is replaced atomically. Separate replacements can still fail independently
if the filesystem becomes unavailable.

## Deliverables That Ask Questions

### What is read

Local files are read as **one graph**: every triple goes into the default graph,
whatever named graph a TriG or N-Quads file puts it in, so a triple written into
several graphs is there once. That is the reading the questions are written for —
the model and its metamodel together, as meta's question check runs them. The
template file is read on its own, so its triples never reach a section query.

### Parameters

Each `arch:templateParameter` binds the variable named by its `sh:path`'s local name
(`arch:focus` binds `?focus`). A value is given with `--param name=IRI` and must
occur in the data. A required parameter without a value stops the run, except
`?model`: when the data holds exactly one `arch:Model`, that is the model. When no
element is `arch:inModel` the model, the questions restricted to it are reported as
not asked rather than answered "none found" — a model that states its members with
`dcterms:isPartOf` needs converting again.

### Asking

For each question a section asks, in list order:

1. its parameters are bound — `?viewpoint` with the section's `arch:sectionViewpoint`,
   the rest with the template's values — as `VALUES ?var { <iri> }` at the start of
   the outermost WHERE group, exactly as la-gram, linked-archi-query and meta's
   question check send it;
2. a question that declares `arch:ModelAndMetamodelDataset` is probed for the
   ontologies it names (`arch:requiresMetamodel`), the viewpoint catalogue and the
   relationship classes it reads, as linked-archi-query probes. Without them it would
   answer wrongly rather than fail, so it is reported as not asked, naming the Turtle
   to load;
3. it runs with `LIMIT` one more than its `arch:defaultLimit`, so a cut-off answer
   says so.

A required parameter left without a value, or a question in none of the loaded
question sets, is likewise reported as not asked.

### Layouts

The bundled Markdown and HTML layouts (`questions.hbs` and `questions-html.hbs`)
show the question, its answer or the reason it could not be asked, and the limits of
the evidence. Later occurrences of the same question omit the repeated description.
See [layout lookup](#layout-lookup) for per-template layouts.

A layout of your own reads the context described in meta's Deliverable Generator
Spec. In short, each entry of `sections` carries `viewpoint`, `concerns`, `views`
and `questions`; each question carries `label`, `description`, `answers`,
`doesNotProve`, `isFinding`, `severity`, `status` (`answered`, `none-found`, `empty`,
`not-asked`), `reason`, the raw `columns` and `rows`, and `displayColumns` and
`displayRows` — the rows as a reader sees them: an IRI by its label, a label column
folded into its IRI's, a relationship without a name by its type. A section is also
under its `arch:sectionResultKey`, and each question under its own `arch:resultKey`.

## Section Queries

A section with `arch:sectionQuery` puts its rows under `arch:sectionResultKey`.
The ordered `sections` list also exposes `queryColumns` and `queryRows`. Without an
explicit key, the loader uses the section IRI's local name or `section` followed by
its order for an anonymous section. Section orders and keys must be unique.

### Layout lookup

1. An explicit `--hbs` takes precedence. Its suffix must agree with the selected format.
2. For a matching `arch:templateResource` such as `templates/my-document.md.hbs`,
   the generator resolves that exact path under `--templates-dir` or beside the template
   RDF file. The supplied directory may itself be `templates/`. A missing declared
   file or a path outside the root fails the run.
3. For the other format, `--templates-dir` can supply a companion layout such as
   `my-document-html.hbs`. Otherwise the generator uses the bundled ordered layout.
   A single-section excerpt uses the ordered layout unless `--hbs` is explicit.

Custom layouts must access `sections` or every selected result key. This catches
missing datasets but cannot establish that each cell appeared in the output.
HTML documents must start with an HTML doctype or an `<html>` tag.

### Context Structure

```json
{
  "meta": { "title": "...", "date": "...", "author": "...", "status": "...", "version": "..." },
  "sections": [ { "order": 1, "title": "...", "description": "...", "resultKey": "..." } ],
  "businessOrganization": [ { "label": "...", "type": "...", "assignedTo": "..." } ],
  "crossLayerOverview": [ { "sourceLabel": "...", "relType": "...", "targetLabel": "..." } ]
}
```

### Available Helpers

| Helper | Usage | Output |
|--------|-------|--------|
| `short-type` | `{{short-type this.type}}` | `BusinessActor` (strips namespace) |
| `mermaid-id` | `{{mermaid-id this.label}}` | `Customer_Relations` (safe ID) |
| `json` | `{{json this}}` | JSON serialization |
| `md-row` / `md-rule` | `{{{md-row displayColumns}}}` | A Markdown table row, cells escaped / its rule |
| `md-text` | `{{{md-text description}}}` | Text on one line |
| `plural` | `{{plural elementCount "element"}}` | `3 elements` |

### Example: Section as Relationship Matrix

```handlebars
{{#if crossLayerOverview}}
<table>
<thead><tr><th>Source</th><th>Relationship</th><th>Target</th></tr></thead>
<tbody>
{{#each crossLayerOverview}}
<tr><td>{{this.sourceLabel}}</td><td>{{this.relType}}</td><td>{{this.targetLabel}}</td></tr>
{{/each}}
</tbody></table>
{{/if}}
```

### Example: Section as Mermaid Diagram

```handlebars
<pre class="mermaid">
graph TD
{{#each crossLayerOverview}}
    {{mermaid-id this.sourceLabel}} -->|{{this.relType}}| {{mermaid-id this.targetLabel}}
{{/each}}
</pre>
<script src="https://cdn.jsdelivr.net/npm/mermaid@11/dist/mermaid.min.js"></script>
<script>mermaid.initialize({startOnLoad:true})</script>
```

### Parameterized Queries

Any `$key` in a section query is substituted from `--params` (or `--param`): values
starting with `http://` or `https://` as IRIs (`<value>`), others as string literals.
`$viewpoint` is injected from the section's `arch:sectionViewpoint`.

```bash
la-generate \
  --template-file templates.ttl \
  --template-id ProjectArchitectureDocument \
  --data model.ttl \
  --hbs templates/project-doc.html.hbs \
  --params '{"project":"https://example.org/project/migration-2026"}' \
  --output out/migration-2026-architecture.html
```

```sparql
SELECT ?viewLabel WHERE {
  ?view a arch:View ;
        dcterms:isPartOf $project ;
        arch:viewConformsToViewpoint $viewpoint ;
        skos:prefLabel ?viewLabel .
}
```

The `project` example filters only queries that use `$project`. Tags, views and
named graphs do not isolate projects or review cycles. When one model contains
multiple projects, check each query and its results before issuing a document.

## Project Structure

```
src/main/kotlin/archi/linked/generate/
  Main.kt              — CLI (Picocli)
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

src/test/resources/
  meta/                — pinned Meta inputs for local tests
  golden/              — each ArchiMate and core template, generated from meta's questions examples
```

## Build and Test

Install JDK 25 for RDF4J 6.1 and set `JAVA_HOME` and PATH to use it. The Gradle
wrapper uses an installed JDK. `checkJar` also needs Python 3 on PATH.

```bash
./gradlew test shadowJar checkJar
java -jar build/libs/la-generate-0.2.0-all.jar --help
```

`test` checks the bundled fixture hashes and compares generated Core and ArchiMate
documents to the Markdown in `src/test/resources/golden/`. `checkJar` exercises
Turtle, TriG, N-Triples and N-Quads through the distribution JAR, and verifies that
an unsupported PDF request preserves existing output.

### Check the full catalogue

Use Git and Python 3.12 or later. These commands fetch the revisions in
`gradle/meta.properties` and assemble the inputs outside the checkout.

```bash
work="$(mktemp -d)"
python3 -m venv "$work/venv"
py="$work/venv/bin/python"
"$py" -m pip install pyoxigraph==0.5.13
"$py" ci/prepare_meta.py "$work/stage"
./gradlew qualifyMeta -Pmeta="$work/stage/tree"
```

To use existing local Git objects, append `--local /path/to/parent` to the
`prepare_meta.py` command. That directory must contain `meta-index` and the
`meta-*` module checkouts at the pinned revisions.

Compare `build/reports/catalogue.tsv` with `src/test/resources/catalogue.tsv`.
The report records section keys, question counts (`Q`), view counts (`V`), inline
row counts and narrative sections. It checks both document formats and records
known missing layouts, omitted datasets and sectionless templates. A passing run
means the results match the reviewed catalogue. Some templates still have gaps.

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

The test fixtures preserve the [Core](https://github.com/linked-archi/meta-core/blob/main/LICENSE.md)
and [ArchiMate](https://github.com/linked-archi/meta-archimate/blob/main/LICENSE.md)
licence declarations, credits and rights notices in the Turtle files. The two
question models come from [Meta's examples](https://github.com/linked-archi/meta-index/tree/main/site/examples).
The exact revisions and checksums are in [the lock](gradle/meta.properties).
The optional D3 demo fetches D3 v7 from `d3js.org` in the browser.

## Licence

The generator is available under the [Apache License 2.0](LICENSE).
See [NOTICE](NOTICE) for attribution and the terms specific to the test assets.
ArchiMate is a registered trademark of The Open Group in the United States and other countries.
