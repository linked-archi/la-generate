# Section queries and layouts

A layout is a Handlebars file that turns the results of a template's sections into a document. A
template declares its layout, and the bundled layouts serve a template that declares none.

## Section queries

A section with `arch:sectionQuery` runs one inline `SELECT` and puts its rows under its
`arch:sectionResultKey`. The ordered `sections` list also gives `queryColumns` and `queryRows`.
Without an explicit key the loader uses the local name of the section's IRI, or `section` followed
by its order for a section without an IRI. Section orders and keys have to be unique.

The query decides what the layout receives, so write it to return the columns the layout needs:

- an element catalogue: `SELECT ?label ?type ?description`, one row for each element;
- a relationship matrix: `SELECT ?sourceLabel ?relType ?targetLabel`, one row for each link;
- both: `SELECT ?label ?type ?assignedTo ?flowsTo`.

In the model commands an inline `SELECT` runs on a whole model, one model at a time, and cannot
read named graphs. No inline `SELECT` runs in a project review.

## Layout lookup

1. An explicit `--hbs` comes first. Its suffix has to agree with the selected format.
2. For a matching `arch:templateResource` such as `templates/my-document.md.hbs`, the generator
   resolves that exact path under `--templates-dir`, or beside the template's RDF file. The
   directory given may itself be `templates/`. A declared file that is missing, or a path outside
   the root, fails the run.
3. For the other format, `--templates-dir` can supply a companion layout such as
   `my-document-html.hbs`. Otherwise the generator uses the bundled ordered layout. An excerpt of
   one section uses the ordered layout unless `--hbs` is explicit.

A layout of your own has to read `sections` or every selected result key. That catches a dataset
left out, though it cannot show that every cell reached the output. An HTML document has to start
with an HTML doctype or an `<html>` tag.

In the model commands the layout comes from the verified definitions: the one the template declares
there, or the bundled one. Give your own with a [stage](../guide/other-metamodels.md).

## The context of a section query

```json
{
  "meta": { "title": "...", "date": "...", "author": "...", "status": "...", "version": "..." },
  "sections": [ { "order": 1, "title": "...", "description": "...", "resultKey": "..." } ],
  "businessOrganization": [ { "label": "...", "type": "...", "assignedTo": "..." } ],
  "crossLayerOverview": [ { "sourceLabel": "...", "relType": "...", "targetLabel": "..." } ]
}
```

## The context of a section that asks questions

Each entry of `sections` carries `viewpoint`, `concerns`, `views` and `questions`. Each question
carries:

| Key | Holds |
| --- | --- |
| `iri`, `label`, `description` | The question |
| `answers`, `doesNotProve` | What one row means, and what the answer does not establish |
| `isFinding`, `severity` | Whether rows are findings, and how serious |
| `status` | `answered`, `none-found`, `empty` or `not-asked` |
| `reason` | Why a question was not asked |
| `columns`, `rows` | The rows as returned |
| `displayColumns`, `displayRows` | The rows as a reader sees them: an IRI by its label, a label column folded into its IRI's, a relationship without a name by its ends, "Source → Target" |

A section is also under its `arch:sectionResultKey`, and each question under its own
`arch:resultKey`. In a model command a question has its `occurrenceId`, and a question asked before
has `firstAsked` with the `title` of that section and the `anchor` of the question there.

The model commands add the [issue block](../guide/issued-document.md) to any layout: after `<body>`
in HTML, and at the start of a Markdown document or after its front matter.

## Helpers

| Helper | Usage | Output |
| --- | --- | --- |
| `short-type` | `{{short-type this.type}}` | `BusinessActor`, without the namespace |
| `mermaid-id` | `{{mermaid-id this.label}}` | `Customer_Relations`, a safe identifier |
| `json` | `{{json this}}` | The value as JSON |
| `plural` | `{{plural elementCount "element"}}` | `3 elements` |
| `md-row`, `md-rule` | `{{{md-row displayColumns}}}` | A Markdown table row with its cells escaped, and its rule |
| `md-text` | `{{{md-text description}}}` | Text on one line |
| `md-field` | `### {{{md-field label}}}` | A name after other text on a line |
| `md-lead` | `- {{{md-lead label}}}` | A name that starts a line or a list item |
| `md-code` | `{{{md-code iri}}}` | An identifier as a code span |

Write every value of a Markdown layout through one of the `md-` helpers, with three braces. In a
model command they keep a name as text: no markup, no emphasis, no new block. With explicit files
only the cell separator is escaped.

## Example: a section as a relationship matrix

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

## Example: a section as a Mermaid diagram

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

## Parameters in a section query

With explicit files, give `$key` variables through `--params` or `--param`. An absolute IRI is bound
as an IRI and any other value as a string literal. Comments and quoted strings are left as they
are. `$viewpoint` comes from `arch:sectionViewpoint`. A missing input and a value given twice fail
the run.

```sh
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

The `project` example filters only the queries that use `$project`. To keep projects and their
reviews apart, use a [review](../guide/reviews.md).

## Adding a template

1. Define an `arch:DeliverableTemplate` with its sections in a Turtle file.
2. Name the questions each section asks, or write the query of a section so that it returns the
   columns your layout needs.
3. Write the layout files, reading `sections` or each result key.
4. Try it with [explicit files](explicit-files.md):

```sh
la-generate --template-file your.ttl --template-id YourTemplate \
  --data model.ttl --hbs your-document.html.hbs --output out.html
```

No change to the generator is needed.
