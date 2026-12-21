# Explicit files or an endpoint

Called without a command, la-generate reads the files you name: a template file, and each data file
of the model, its metamodel and its question sets. This is the way to try a template or a layout
while you write it, and to read from a SPARQL endpoint.

```sh
la-generate \
  --template-file templates.ttl --template-id ArchitectureDefinitionDocument \
  --data model.ttl --data core-onto.ttl --data core-questions.ttl \
  --data core-viewpoints.ttl --data archimate4-onto.ttl \
  --data archimate4-viewpoints.ttl --data archimate4-questions.ttl \
  --format all --output-dir out
```

A run with explicit files is not checked against a review, does not verify its definitions and
writes no [issue block](../guide/issued-document.md). To issue documents, use
[the model commands](../guide/generate.md).

## Options

| Option | Description |
| --- | --- |
| `--template-file` | RDF file with the `arch:DeliverableTemplate` definitions |
| `--template-id` | Local name of the template, without its namespace |
| `--template` | Full IRI of the template, instead of `--template-id` |
| `--data` | An RDF file: the model, its metamodel, the question sets. Turtle, TriG, N-Quads or N-Triples. Repeatable |
| `--data-files` | Comma-separated RDF files, as `--data` |
| `--endpoint` | SPARQL endpoint that holds the data. The files then supply the definitions only |
| `--param` | A value the deliverable is produced for, `name=IRI`. Repeatable |
| `--params` | JSON values for `$name` placeholders in section queries |
| `--hbs` | A Handlebars layout for one format |
| `--templates-dir` | Local root for the layouts the template names |
| `--format` | `markdown` (default), `html`, `all`, or `d3` for the interactive HTML demo |
| `--output`, `-o` | Output file |
| `--output-dir` | Output directory, for `--format all` |
| `--meta` | JSON metadata: `{"author":"...","date":"...","status":"..."}` |
| `--section` | Only this section number |
| `--debug` | Verbose output, with every query as it is sent |

## What is read

Local files are read as **one graph**. Every triple goes into the default graph, whatever named
graph a TriG or N-Quads file puts it in, so a triple written into several graphs is there once.
That is the reading the questions are written for: the model and its metamodel together. The
template file is read on its own, so its triples never reach a section query.

## Formats and results

`--format all` writes the declared subset of Markdown and HTML to `--output-dir`. It reports the
formats it skipped and fails if none is declared. An older template without format declarations
takes a single format, with a warning. An `--hbs` file name that ends in `.html.hbs` or `-html.hbs`
selects HTML when `--format` is left out. The D3 demo needs a template with inline query sections
only that declares HTML, and loads D3 v7 from `d3js.org` in the browser. Standalone Mermaid,
PlantUML, D2 and PDF exports are not supported.

| Exit | Meaning |
| --- | --- |
| 0 | Documents written. Check any question reported as "not asked" and its reason. |
| 1 | Wrong input, missing parameter, failed query, broken layout or output error |
| 2 | Wrong command line |
| 4 | Unsupported format, or a template without sections |

The queries and the rendering have to succeed for every selected format before anything is written.
Each file is replaced in one step. Separate replacements can still fail one by one if the file
system becomes unavailable.

## Moving to the model commands

Call the tool either with the options above or with `list`, `inspect`, `generate` and `render`. The
two cannot be mixed. An option written for the other one exits 2 with a line that says where it
belongs.

| With explicit files | With a model command |
| --- | --- |
| `--data`, `--data-files` | `--model FILE` for the model. The metamodel, viewpoints and questions come from the verified definitions, and your own from a [module](modules.md) given with `--module`. |
| `--template-file`, `--template-id` | `--template NAME`. The template is found through the metamodel the model conforms to, or `--manifest IRI`. |
| `--hbs`, `--templates-dir` | The layout the template declares in the verified definitions, or the bundled one. Put your own in your [module](modules.md). |
| `--param name=IRI` | The same. The template's declaration is checked before any query runs. |
| `--params JSON` | `--param name=IRI`, once for each input. |
| `--format all`, `--output-dir` | One format for each run, with `--format` and `--output`. |
| `--format d3` | Not available. |
| `--endpoint` | Not available. The commands read local files only. |
| `--meta` | The same, limited to `date`, `author` and `version`. |
| `--section N` | The same. The document says that it is an excerpt. |
| No selection | `--scope-file`, `--project` and `--cycle` for a review, or the whole model. |
